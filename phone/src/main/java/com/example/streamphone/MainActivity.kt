package com.example.streamphone

import androidx.lifecycle.repeatOnLifecycle
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.res.painterResource
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.net.toUri
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import java.net.HttpURLConnection
import java.net.URL

internal data class Playback(
    val caption: String,
    val media: String = "",
    val position: Long = 0,
    val duration: Long = 0,
    val seekable: Boolean = false,
    val needsAccess: Boolean = false
)

private fun playTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val hours = seconds / 3600
    val minutes = (seconds / 60 % 60).toString().padStart(2, '0')
    return (if (hours > 0) "$hours:" else "") + minutes + ":" + (seconds % 60).toString().padStart(2, '0')
}

@Composable
private fun PlaybackTimeline(p: Playback, enabled: Boolean, seek: (Long) -> Unit) {
    var drag by remember(p.media) { mutableStateOf<Float?>(null) }
    val position = drag?.let { (it * p.duration).toLong() } ?: p.position
    val fraction = (position.toFloat() / p.duration).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = drag ?: fraction,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { seek((it * p.duration).toLong().coerceIn(0, p.duration)) }
                drag = null
            },
            enabled = enabled && p.seekable,
            modifier = Modifier.semantics { contentDescription = "VLC playback position" }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(playTime(position), style = MaterialTheme.typography.bodySmall)
            if (!p.seekable) Text("Seeking unavailable", style = MaterialTheme.typography.bodySmall)
            Text("−" + playTime(p.duration - position), style = MaterialTheme.typography.bodySmall)
        }
    }
}

data class Tv(val id: String, val name: String, val host: String, val port: Int, val service: String) {
    val base get() = "http://${if (':' in host) "[$host]" else host}:$port"

    fun seek(media: String, position: Long) {
        val conn = URL("$base/seek").openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 4000
            conn.readTimeout = 6000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            val data = JSONObject().put("id", id).put("media", media).put("positionMs", position)
            conn.outputStream.use { it.write(data.toString().toByteArray()) }
            val response = conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            check(response.optBoolean("ok")) { response.optString("error", "Seek failed") }
        } finally {
            conn.disconnect()
        }
    }

    internal fun status(): Playback {
        val connection = URL("$base/status").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 3000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = false
            val data = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            check(data.getString("id") == id)
            val title = data.optString("title")
            val caption = when (data.getString("state")) {
                "buffering" -> "Buffering · $title"
                "playing" -> "Now playing · $title"
                "paused" -> "Paused · $title"
                "inactive" -> "Last stream · $title"
                else -> "No stream started by this receiver"
            }
            Playback(caption, data.optString("media"), data.optLong("positionMs"),
                data.optLong("durationMs"), data.optBoolean("seekable"),
                data.has("progressAccess") && !data.optBoolean("progressAccess"))
        } finally {
            connection.disconnect()
        }
    }
}

class MainActivity : ComponentActivity() {
    private val found = mutableStateListOf<Tv>()
    private val nsd by lazy { getSystemService(NsdManager::class.java) }
    private var discovery: NsdManager.DiscoveryListener? = null
    private val services = linkedMapOf<String, NsdServiceInfo>()
    private val queue = java.util.ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PhoneScreen(this, found, ::scan) }
        scan()
    }

    // Older Android NSD implementations allow only one pending resolution.
    private fun resolveNext() {
        if (resolving || isDestroyed) return
        val service = queue.poll() ?: return
        resolving = true
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, error: Int) = finishResolve(null)
            override fun onServiceResolved(info: NsdServiceInfo) = finishResolve(info)

            private fun finishResolve(info: NsdServiceInfo?) {
                runOnUiThread {
                    if (services[service.serviceName] === service && info != null) {
                        val host = info.host?.hostAddress
                        val id = info.attributes["id"]?.decodeToString()
                        val name = info.attributes["name"]?.decodeToString() ?: info.serviceName
                        if (host != null && info.port > 0) {
                            val tv = Tv(id ?: "legacy-$host:${info.port}", name, host, info.port, service.serviceName)
                            // An update can leave the old advertisement cached at the same endpoint.
                            val existing = found.firstOrNull { it.host == host && it.port == tv.port }
                            if (existing == null || id != null || existing.id == tv.id) {
                                if (existing != null && existing.id != tv.id) found.remove(existing)
                                val index = found.indexOfFirst { it.id == tv.id }
                                if (index < 0) found.add(tv) else found[index] = tv
                            }
                        }
                    }
                    resolving = false
                    resolveNext()
                }
            }
        })
    }

    private fun stopScan() {
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
        services.clear()
        queue.clear()
    }

    private fun scan() {
        stopScan()
        found.clear()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) {
                runOnUiThread {
                    if (discovery === this) {
                        stopScan()
                        Toast.makeText(this@MainActivity, "Discovery failed. Tap Find TV to retry.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                runOnUiThread {
                    if (discovery !== this) return@runOnUiThread
                    services[info.serviceName] = info
                    queue.add(info)
                    resolveNext()
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                runOnUiThread {
                    if (discovery !== this) return@runOnUiThread
                    services.remove(info.serviceName)
                    found.removeAll { it.service == info.serviceName }
                }
            }
        }
        discovery = listener
        nsd.discoverServices("_streamctl._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
    }

    override fun onDestroy() {
        stopScan()
        super.onDestroy()
    }
}

private class TvSession(val id: String, private val prefs: android.content.SharedPreferences, legacyId: String?) {
    private val historyKey = "history.$id"
    var url by mutableStateOf("")
    var message by mutableStateOf("")
    var subtitle by mutableStateOf<Uri?>(null)
    var playback by mutableStateOf(Playback("Checking playback…"))
    var seeking by mutableStateOf(false)
    var sending by mutableStateOf(false)
    var refresh by mutableIntStateOf(0)
    var history by mutableStateOf<List<String>>(emptyList())
        private set

    init {
        if (id.isNotEmpty()) {
            val oldKey = legacyId?.let { "history.$it" }?.takeIf { it != historyKey && prefs.contains(it) } ?: "history"
            if (!prefs.contains(historyKey) && prefs.contains(oldKey)) {
                prefs.edit {
                    putString(historyKey, prefs.getString(oldKey, "[]"))
                    remove(oldKey)
                }
            }
            history = runCatching {
                val links = JSONArray(prefs.getString(historyKey, "[]") ?: "[]")
                List(links.length()) { links.getString(it) }
            }.getOrDefault(emptyList())
        }
    }

    fun saveHistory(links: List<String>) {
        history = links
        prefs.edit { putString(historyKey, JSONArray(links).toString()) }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable fun PhoneScreen(ctx:Context,tvs:List<Tv>,scan:()->Unit){
 val prefs = remember { ctx.getSharedPreferences("playback", Context.MODE_PRIVATE) }
 val sessions = remember { mutableMapOf<String, TvSession>() }
 var selectedId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
 val selected = tvs.firstOrNull { it.id == selectedId }
 val session = sessions.getOrPut(selectedId) {
  TvSession(selectedId, prefs, selected?.let { "legacy-${it.host}:${it.port}" })
 }
 var url by session::url
 var message by session::message
 var srt by session::subtitle
 val srtName = srt?.lastPathSegment ?: "No subtitle selected"
 val history = session.history
 var sending by session::sending
 val scope = rememberCoroutineScope()
 val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { srt = it }
 var confirmClear by remember(selectedId) { mutableStateOf(false) }

 LaunchedEffect(selected, session.refresh) {
  val tv = selected ?: return@LaunchedEffect
  if (tv.id.startsWith("legacy-")) {
   session.playback = Playback("Update this TV receiver to see playback.")
   return@LaunchedEffect
  }
  (ctx as ComponentActivity).lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
   if (session.playback.media.isEmpty()) session.playback = Playback("Checking playback…")
   while (isActive) {
    val snapshot = withContext(Dispatchers.IO) {
     runCatching { tv.status() }.getOrDefault(Playback("Playback status unavailable"))
    }
    if (!session.seeking) session.playback = snapshot
    delay(if (snapshot.media.isEmpty()) 3000L else 1000L)
   }
  }
 }

 fun play(link: String?, subtitle: Uri?, replay: Boolean = false) {
  val t = selected
  val validLink = link == null || link.startsWith("http://") || link.startsWith("https://")
  if (t == null || !validLink) {
   message = if (t == null) "Select a TV first." else "Enter a valid HTTP(S) URL."
   Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
   return
  }
  sending = true
  message = "Sending…"
  scope.launch {
   try {
    val result = withContext(Dispatchers.IO) {
      val bytes = subtitle?.let { uri ->
       val input = requireNotNull(ctx.contentResolver.openInputStream(uri)) { "Cannot open subtitle." }
       input.use {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
         val count = it.read(buffer)
         if (count < 0) break
         require(output.size() + count <= 2_097_152) { "Choose an SRT file up to 2 MB." }
         output.write(buffer, 0, count)
        }
        output.toByteArray()
       }
      }
      val endpoint = if (link == null) "subtitle" else "play"
      val conn = URL("${t.base}/$endpoint").openConnection() as HttpURLConnection
      try {
      conn.requestMethod="POST";conn.doOutput=true;conn.connectTimeout=15000;conn.readTimeout=30000
      if (bytes == null) {
       val request = JSONObject().put("url", link).put("resume", replay)
       conn.setRequestProperty("Content-Type", "application/json")
       conn.outputStream.use { it.write(request.toString().toByteArray()) }
      }
      else {val b="----SC${System.currentTimeMillis()}";conn.setRequestProperty("Content-Type","multipart/form-data; boundary=$b");conn.outputStream.use{o->
       if (link != null) o.write("--$b\r\nContent-Disposition: form-data; name=\"url\"\r\n\r\n$link\r\n".toByteArray())
       o.write("--$b\r\nContent-Disposition: form-data; name=\"subtitle\"; filename=\"subtitle.srt\"\r\nContent-Type: application/x-subrip\r\n\r\n".toByteArray());o.write(bytes);o.write("\r\n--$b--\r\n".toByteArray())
      }}
      JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
      } finally {
       conn.disconnect()
      }
    }
    if (link == null) {
     message = if (result.optBoolean("ok")) result.getString("message") else result.optString("error", "Subtitle failed")
    } else if (result.optBoolean("ok")) {
     session.saveHistory((listOf(link) + session.history.filterNot { it == link }).take(100))
     message = "Sent to ${t.name}"
     if (replay) {
      url = link
      srt = null

     }
    } else {
     message = result.optString("error", "Playback request failed")
    }
   } catch (e: CancellationException) {
    throw e
   } catch (e: Exception) {
    message = "Failed: ${e.message}"
   } finally {
    sending = false
    session.refresh++
   }
   if (selectedId == t.id && (replay || link == null)) Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
  }
 }

 val currentSubtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
  if (uri != null) play(link = null, subtitle = uri)
 }

 var darkTheme by remember { mutableStateOf(prefs.getBoolean("darkTheme", true)) }
 SideEffect {
  val window = (ctx as ComponentActivity).window
  WindowCompat.getInsetsController(window, window.decorView).apply {
   isAppearanceLightStatusBars = !darkTheme
   isAppearanceLightNavigationBars = !darkTheme
  }
 }
 MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
  var remoteTarget by remember { mutableStateOf<Tv?>(null) }
  val target = remoteTarget
  if (target != null) {
   RemoteScreen(ctx as ComponentActivity, selected?.takeIf { it.id == target.id } ?: target) { remoteTarget = null }
   return@MaterialTheme
  }
  if (confirmClear) {
   AlertDialog(
    onDismissRequest = { confirmClear = false },
    title = { Text("Clear history?") },
    text = { Text("Remove saved links for this TV only?") },
    confirmButton = {
     TextButton(onClick = {
      session.saveHistory(emptyList())
      confirmClear = false
     }) { Text("Clear history") }
    },
    dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
   )
  }
  Scaffold(topBar = {
   TopAppBar(
    navigationIcon = {
     androidx.compose.foundation.Image(
      painter = painterResource(R.drawable.stream_logo),
      contentDescription = null,
      modifier = Modifier.padding(start = 8.dp).size(32.dp)
     )
    },
    title = { Text("Stream Controller", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    actions = {
     Switch(
      checked = darkTheme,
      onCheckedChange = { enabled ->
       darkTheme = enabled
       prefs.edit { putBoolean("darkTheme", enabled) }
      },
      modifier = Modifier.padding(end = 8.dp).semantics { contentDescription = "Dark mode" }
     )
     if (selected != null) RemoteToggle(false) { remoteTarget = selected }
    }
   )
  }) { pad ->
  LazyColumn(Modifier.fillMaxSize().padding(pad).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
   item {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
     Text("Select TV", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
     TextButton(onClick = scan) { Text("Find TV") }
    }
    if (tvs.isEmpty()) Text("Looking for TVs on the same Wi-Fi…")
   }
   items(tvs.size, key = { "tv:" + tvs[it].id }) { index ->
    val tv = tvs[index]
    val active = tv.id == selectedId
    OutlinedCard(
     onClick = { selectedId = tv.id },
     modifier = Modifier.fillMaxWidth(),
     colors = CardDefaults.outlinedCardColors(
      containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
     )
    ) {
     Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
      RadioButton(selected = active, onClick = null)
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
       Text(tv.name, style = MaterialTheme.typography.titleSmall)
       Text(tv.host, style = MaterialTheme.typography.bodySmall)
       if (active) Text(session.playback.caption, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
      }
     }
    }
   }
   if (selectedId.isNotEmpty() && selected == null) {
    item { Text("Selected TV unavailable. Choose another TV or tap Find TV.") }
   }


   item { OutlinedTextField(url,{url=it},label={Text("Video URL")},modifier=Modifier.fillMaxWidth(),minLines=2)
    OutlinedButton(onClick={picker.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text(srtName)} }
   item {
    Row(
     modifier = Modifier.fillMaxWidth(),
     horizontalArrangement = Arrangement.spacedBy(8.dp),
     verticalAlignment = Alignment.CenterVertically
    ) {
     Button(onClick = { play(url.trim(), srt) }, enabled = !sending, modifier = Modifier.weight(1f)) {
      Text("▶ Play on TV")
     }
     FilledTonalIconButton(
      enabled = !sending,
      onClick = {
       val clipboard = ctx.getSystemService(ClipboardManager::class.java)
       val link = clipboard.primaryClip?.getItemAt(0)?.let {
        (it.text ?: it.uri)?.toString()?.trim()
       }.orEmpty()
       if (link.any { it.isWhitespace() } || link.toUri().host.isNullOrBlank() ||
        !(link.startsWith("https://") || link.startsWith("http://"))) {
        Toast.makeText(ctx, "Copy a valid HTTP(S) link first.", Toast.LENGTH_SHORT).show()
       } else {
        url = link
        play(link, srt)
       }
      }
     ) {
      Icon(painterResource(R.drawable.ic_clipboard_play), contentDescription = "Paste link and play on TV")
     }
    }
   }
   val playback = session.playback
   if (selected != null && playback.needsAccess) {
    item { Text("Enable VLC progress and resume on the TV receiver.", style = MaterialTheme.typography.bodySmall) }
   } else if (selected != null && playback.media.isNotEmpty() && playback.duration > 0) {
    item {
     key(selected.id, playback.media) {
      PlaybackTimeline(playback, !sending && !session.seeking) { target ->
       session.seeking = true
       session.playback = playback.copy(position = target)
       scope.launch {
        try {
         withContext(Dispatchers.IO) { selected.seek(playback.media, target) }
        } catch (e: CancellationException) {
         throw e
        } catch (e: Exception) {
         session.message = e.message ?: "Seek failed"
        } finally {
         session.seeking = false
         session.refresh++
        }
       }
      }
     }
    }
   }
   item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    listOf("play", "pause", "stop").forEach { a ->
     OutlinedButton(
      modifier = Modifier.weight(1f),
      contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
      onClick = {
    val t=selected;if(t==null){message="Select a TV first.";return@OutlinedButton}
    scope.launch {
     message = withContext(Dispatchers.IO) {
      runCatching {
       val connection = URL("${t.base}/control").openConnection() as HttpURLConnection
       try {
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(JSONObject().put("action", a).toString().toByteArray()) }
        val result = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        if (result.optBoolean("ok")) "" else result.optString("error", "Command failed")
       } finally {
        connection.disconnect()
       }
      }.getOrElse { "Failed: ${it.message}" }
     }
     session.refresh++
    }
      }
     ) {
      PlaybackIcon(a)
      Spacer(Modifier.width(6.dp))
      Text(a.replaceFirstChar { it.uppercase() })
     }
    }
   } }
   item {
    OutlinedButton(
     onClick = { currentSubtitlePicker.launch(arrayOf("*/*")) },
     enabled = !sending && selected != null,
     modifier = Modifier.fillMaxWidth()
    ) { Text("Add SRT to current stream") }
    Text(
     "Choose a subtitle to reopen the stream in VLC. Playback may restart if resume is unavailable.",
     style = MaterialTheme.typography.bodySmall,
     color = MaterialTheme.colorScheme.onSurfaceVariant
    )
   }
   item { Text(message,style=MaterialTheme.typography.bodySmall) }
   item {
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
     Text("Recently played", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
     TextButton(onClick = { confirmClear = true }, enabled = history.isNotEmpty() && !sending) {
      Text("Clear history")
     }
    }
    Text(
     if (selectedId.isEmpty()) "Select a TV to see its history." else if (history.isEmpty()) "No playback history yet." else "Play again resumes from the selected TV’s saved position when available.",
     style = MaterialTheme.typography.bodySmall,
     color = MaterialTheme.colorScheme.onSurfaceVariant
    )
   }
   items(history.size, key = { history[it] }) { index ->
    val link = history[index]
    RecentStream(
     link = link,
     enabled = !sending,
     onPlay = { play(link, null, replay = true) },
     onRemove = { session.saveHistory(session.history - link) }
    )
   }
  }
 }}
}

@Composable
private fun RecentStream(
    link: String,
    enabled: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    val uri = remember(link) { link.toUri() }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                uri.lastPathSegment ?: uri.host.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                link.substringBefore('?').substringBefore('#'),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(onClick = onPlay, enabled = enabled, modifier = Modifier.weight(1f)) {
                    PlaybackIcon("play")
                    Spacer(Modifier.width(6.dp))
                    Text("Play again")
                }
                TextButton(
                    onClick = onRemove,
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Remove")
                }
            }
        }
    }
}

@Composable
private fun PlaybackIcon(action: String) {
    val tint = LocalContentColor.current
    Canvas(Modifier.size(18.dp)) {
        val unit = size.minDimension / 24f
        when (action) {
            "play" -> drawPath(Path().apply {
                moveTo(7 * unit, 4 * unit)
                lineTo(20 * unit, 12 * unit)
                lineTo(7 * unit, 20 * unit)
                close()
            }, tint)
            "pause" -> {
                val bar = Size(4 * unit, 14 * unit)
                drawRect(tint, Offset(6 * unit, 5 * unit), bar)
                drawRect(tint, Offset(14 * unit, 5 * unit), bar)
            }
            "stop" -> drawRect(tint, Offset(5 * unit, 5 * unit), Size(14 * unit, 14 * unit))
        }
    }
}
