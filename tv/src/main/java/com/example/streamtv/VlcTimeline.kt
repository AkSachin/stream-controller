package com.example.streamtv

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.SystemClock
import java.security.MessageDigest
import java.util.UUID

internal data class Progress(
    val token: String, val title: String, val state: String,
    val position: Long, val duration: Long, val seekable: Boolean
)

// Each TV owns one history shared by every controller. Never persist a URL or its query.
internal class VlcTimeline(private val context: Context) {
    private val audio = context.getSystemService(android.media.AudioManager::class.java)
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, VlcAccess::class.java)
    private val history = context.getSharedPreferences("vlc-resume", Context.MODE_PRIVATE)
    private var source: String? = null
    private var active: MediaController? = null
    private var metadataId: String? = null
    private var token = ""
    private var launched = 0L
    private var lastSave = 0L
    private var pendingSeek: Long? = null
    private var seekTime = 0L
    private var attemptedResume = false
    private var requestedStart = 0L
    private var heardAudio = false
    private var stallOffset = 0L
    private var previousClock = 0L
    private var previousSample = 0L
    private var latest: Progress? = null
    private var stoppedSession: android.media.session.MediaSession.Token? = null
    private var stoppedUpdate = -1L

    private fun key(name: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(name.toByteArray())
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }

    private fun file(uri: Uri): String? = uri.lastPathSegment?.substringAfterLast('/')
        ?.trim()?.takeIf { it.isNotEmpty() && uri.path?.endsWith('/') == false }

    fun saved(uri: Uri): Long = file(uri)?.let { history.getLong(key(it), 0L) } ?: 0L

    fun launch(uri: Uri, offset: Long) {
        source = file(uri)
        launched = SystemClock.elapsedRealtime()
        requestedStart = offset
        attemptedResume = false
        pendingSeek = null
        active = null
        latest = null
        metadataId = null
        token = UUID.randomUUID().toString()
    }

    fun stop() {
        val controller = active
        stoppedSession = controller?.sessionToken
        stoppedUpdate = controller?.playbackState?.lastPositionUpdateTime ?: -1L
        source = null
        active = null
        latest = null
        pendingSeek = null
        requestedStart = 0L
        metadataId = null
        launched = 0L
    }

    private fun save(p: Progress) {
        if (!p.seekable) return
        val name = source ?: return
        val id = key(name)
        val editor = history.edit()
        if (p.position < 1000L || p.duration - p.position < 1500L) editor.remove(id)
        else editor.putLong(id, p.position)
        val recent = history.getString("recent", "").orEmpty().split(',').filter { it.isNotEmpty() && it != id }
        recent.drop(99).forEach { editor.remove(it) }
        editor.putString("recent", (listOf(id) + recent.take(99)).joinToString(",")).apply()
        lastSave = SystemClock.elapsedRealtime()
    }

    // Called under ReceiverService's playback lock on worker threads only.
    fun sample(force: Boolean = false): Progress? {
        val now = SystemClock.elapsedRealtime()
        val controller = try {
            manager.getActiveSessions(listener).firstOrNull {
                it.packageName == "org.videolan.vlc" && it.playbackState?.state in listOf(
                    PlaybackState.STATE_PLAYING, PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING)
            }
        } catch (_: SecurityException) { null }
        val playback = controller?.playbackState
        if (controller == null || playback == null) {
            latest?.let { save(it) }
            if (active != null && now - launched > 12000) stop()
            latest = null
            return null
        }
        if (controller.sessionToken == stoppedSession && playback.lastPositionUpdateTime <= stoppedUpdate) return null
        if (launched > 0 && playback.lastPositionUpdateTime in 1 until launched) return null
        val metadata = controller.metadata
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val id = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.takeIf { it.isNotBlank() }
            ?: title.takeIf { it.isNotBlank() }
        val changed = active != null && (controller.sessionToken != active?.sessionToken ||
            (metadataId != null && id != null && id != metadataId && now - launched > 6000))
        if (changed) {
            latest?.let { save(it) }
            stop()
            stoppedSession = null
        }
        if (active == null && launched == 0L) {
            token = UUID.randomUUID().toString()
            source = title.takeIf { it.contains('.') && !it.contains('/') && !it.contains('?') }
        }
        if (latest == null) heardAudio = false
        active = controller
        if (id != null) metadataId = id
        val playing = playback.state == PlaybackState.STATE_PLAYING
        val paused = playback.state == PlaybackState.STATE_PAUSED
        // Android projects a PLAYING session's position even when VLC has run out
        // of data. Only use loss of audio as a stall signal after this video has
        // actually produced audio, so silent videos still have a working timeline.
        val speed = playback.playbackSpeed.toDouble()
        val delta = if (playing && playback.lastPositionUpdateTime > 0)
            ((now - playback.lastPositionUpdateTime).coerceAtLeast(0L) * speed).toLong() else 0L
        val clock = (playback.position + delta).coerceAtLeast(0L)
        val previous = latest
        val audioActive = playing && audio.isMusicActive
        if (audioActive) heardAudio = true
        val buffering = !paused && (!playing || (heardAudio && !audioActive))
        val advance = ((now - previousSample).coerceAtLeast(0L) * speed).toLong()
        val capped = duration > 0 && clock >= duration && stallOffset > 0 &&
            previousClock + advance >= duration - 250
        val discontinuity = kotlin.math.abs(clock - (previousClock + advance)) > 1000L

        // Trust explicit VLC state changes and seeks. Otherwise subtract time
        // spent stalled, including after the platform clock reaches the end.
        stallOffset = when {
            previous == null || !playing || previous.state == "paused" || pendingSeek != null -> 0L
            discontinuity && !capped -> 0L
            buffering -> (clock - previous.position).coerceAtLeast(0L)
            capped -> (clock - previous.position - advance).coerceAtLeast(0L)
            else -> stallOffset
        }
        previousClock = clock
        previousSample = now
        var pos = (clock - stallOffset).coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        val seekable = duration > 0 && playback.position >= 0 &&
            (playback.actions and PlaybackState.ACTION_SEEK_TO) != 0L
        if (seekable && (playing || paused) && requestedStart > 0 && !attemptedResume) {
            attemptedResume = true
            if (requestedStart < duration && kotlin.math.abs(pos - requestedStart) > 2000) {
                controller.transportControls.seekTo(requestedStart)
                pendingSeek = requestedStart
                seekTime = now
            }
        }
        pendingSeek?.let {
            if (now - seekTime < 2500 && kotlin.math.abs(pos - it) > 1500) pos = it
            else pendingSeek = null
        }
        val label = source ?: title.takeIf { !it.contains("://") && !it.contains('?') } ?: "VLC"
        val result = Progress(token, label, if (paused) "paused" else if (buffering) "buffering" else "playing",
            pos, duration.coerceAtLeast(0), seekable)
        if (force || (buffering && previous?.state != "buffering") ||
            (paused && previous?.position != pos) || (!buffering && now - lastSave >= 3000))
            save(result)
        latest = result
        return result
    }

    fun seek(media: String, position: Long) {
        val current = checkNotNull(sample()) { "VLC is not playing." }
        check(current.token == media) { "Video changed. Refresh playback." }
        check(current.seekable && position in 0..current.duration) { "This video cannot seek to that time." }
        checkNotNull(active).transportControls.seekTo(position)
        attemptedResume = true
        pendingSeek = position
        seekTime = SystemClock.elapsedRealtime()
        latest = current.copy(position = position)
        save(checkNotNull(latest))
    }
}
