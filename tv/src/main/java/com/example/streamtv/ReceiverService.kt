package com.example.streamtv

import android.app.*
import android.widget.Toast
import android.content.*
import android.media.AudioManager
import android.view.KeyEvent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.Uri
import android.os.*
import androidx.core.app.NotificationCompat
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.io.File

class ReceiverService:Service(){
 var http:Server?=null;var nsd:NsdManager?=null;var reg:NsdManager.RegistrationListener?=null
 companion object {
  // The service and activity share the main thread and process.
  // Requests arrive on NanoHTTPD workers, while the activity runs on the main thread.
  @Volatile var screenVisible = false
  @Volatile var running = false
   private set
  var onRunningChanged: ((Boolean) -> Unit)? = null

  private fun updateRunning(value: Boolean) {
   running = value
   PointerService.instance?.receiverChanged(value)
   onRunningChanged?.invoke(value)
  }
 }

 private val timeline by lazy { VlcTimeline(this) }
 private val sampler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
 private fun progress(force: Boolean = false): Progress? =
  if (VlcAccess.granted(this)) timeline.sample(force) else null

 override fun onCreate() {
  super.onCreate()
  startForeground(5, notification())
  sampler.execute {
   try {
   val server = Server(this)
   server.makeSecure(ControllerAccess.get(this).tls(), arrayOf("TLSv1.2"))
   server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
   Handler(mainLooper).post {
    if (sampler.isShutdown) server.stop() else {
     http = server
     runCatching { advertise() }
     updateRunning(true)
     Toast.makeText(this, "Receiver is up and running", Toast.LENGTH_SHORT).show()
    }
   }
   if (sampler.isShutdown) return@execute
   sampler.scheduleWithFixedDelay({
    try {
     synchronized(this) { progress() }
    } catch (e: Exception) {
     android.util.Log.w("VlcTimeline", e.javaClass.simpleName)
    }
   }, 0, 1, java.util.concurrent.TimeUnit.SECONDS)
  } catch (e: Exception) {
   android.util.Log.e("ReceiverService", "Receiver startup failed", e)
   Handler(mainLooper).post {
   Toast.makeText(this, "Could not start receiver", Toast.LENGTH_LONG).show()
   stopSelf()
   }
  }
  }
 }

 override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
  if (running && intent != null) {
   Toast.makeText(this, "Receiver is up and running", Toast.LENGTH_SHORT).show()
  }
  return START_STICKY
 }
 fun notification():Notification{val id="streamreceiver";if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id,"Stream receiver",NotificationManager.IMPORTANCE_LOW))
 return NotificationCompat.Builder(this,id).setContentTitle("Stream Controller receiver active").setContentText("Ready on local Wi-Fi").setSmallIcon(R.mipmap.ic_stream_mono).setOngoing(true).build()}
 internal val receiverId by lazy {
  val prefs = getSharedPreferences("receiver", MODE_PRIVATE)
  prefs.getString("id", null) ?: java.util.UUID.randomUUID().toString().also {
   prefs.edit().putString("id", it).apply()
  }
 }

 internal val deviceName: String
  get() = android.provider.Settings.Global.getString(contentResolver, "device_name")
   ?.takeIf { it.isNotBlank() } ?: Build.MODEL

 @Synchronized
 fun status(): JSONObject {
  val p = progress()
  val uri = currentUrl?.let { Uri.parse(it) }
  val active = getSystemService(AudioManager::class.java).isMusicActive
  // Only expose a display label, never the playback URL or its query credentials.
  return JSONObject()
   .put("id", receiverId)
   .put("name", deviceName)
   .put("progressAccess", VlcAccess.granted(this))
   .put("media", p?.token.orEmpty())
   .put("positionMs", p?.position ?: 0L)
   .put("durationMs", p?.duration ?: 0L)
   .put("seekable", p?.seekable == true)
   .put("title", p?.title ?: uri?.lastPathSegment?.takeIf { it.isNotBlank() } ?: uri?.host.orEmpty())
   .put("state", when {
    p != null -> p.state
    uri == null -> "idle"
    active -> "playing"
    paused -> "paused"
    else -> "inactive"
   })
 }

 fun advertise(){nsd=getSystemService(NSD_SERVICE) as NsdManager;val info=NsdServiceInfo().apply{serviceName="StreamController-${receiverId.take(8)}"
  serviceType="_streamctl._tcp."
  port=8765
  setAttribute("id", receiverId)
  setAttribute("name", deviceName.take(48))
 }
 val l=object:NsdManager.RegistrationListener{override fun onServiceRegistered(i:NsdServiceInfo){};override fun onRegistrationFailed(i:NsdServiceInfo,e:Int){};override fun onServiceUnregistered(i:NsdServiceInfo){};override fun onUnregistrationFailed(i:NsdServiceInfo,e:Int){}};reg=l;nsd?.registerService(info,NsdManager.PROTOCOL_DNS_SD,l)}
 private var paused = false
 private var currentUrl: String? = null

 private var subtitleFile: File? = null

 // VLC interprets subtitles_location as a filesystem path, even for HTTP video.
 @Suppress("DEPRECATION")
 private fun saveSubtitle(bytes: ByteArray): File {
  val root = checkNotNull(externalMediaDirs.firstOrNull()) { "TV media storage unavailable." }
  val directory = File(root, "StreamSubtitles")
  check(directory.isDirectory || directory.mkdirs()) { "Cannot create subtitle directory." }
  File(directory, ".nomedia").createNewFile()
  directory.listFiles()?.filter {
   it.name.startsWith("track-") && it.extension == "srt" && it != subtitleFile
  }?.forEach { it.delete() }
  return File.createTempFile("track-", ".srt", directory).apply { writeBytes(bytes) }
 }

 @Synchronized
 fun addSubtitle(track: ByteArray) {
  val url = checkNotNull(currentUrl) { "Play a stream on this TV first." }
  play(url, track, resume = true)
 }

 @Synchronized
 fun play(url: String, srt: ByteArray?, resume: Boolean = false) {
  val uri = Uri.parse(url)
  require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()) {
   "Valid HTTP(S) URL required"
  }

  // Android may silently discard a background activity launch. Check before stopping VLC.
  check(Build.VERSION.SDK_INT < 29 || screenVisible || android.provider.Settings.canDrawOverlays(this)) {
   "Open Stream Controller Receiver on the TV and select Enable Play from Home, then allow Display over other apps."
  }
  val track = srt?.let(::saveSubtitle)
  val previous = progress(force = true)
  val offset = if (previous != null && previous.seekable && currentUrl == url && resume)
   previous.position else timeline.saved(uri)
  val playback = Intent(Intent.ACTION_VIEW).apply {
   setPackage("org.videolan.vlc")
   setDataAndType(uri, "video/*")
   addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
   putExtra("from_start", !resume && offset == 0L)
   if (offset > 0) putExtra("position", offset)
   track?.let { putExtra("subtitles_location", it.absolutePath) }
  }
  val audio = getSystemService(AUDIO_SERVICE) as AudioManager
  if (currentUrl != null || audio.isMusicActive || previous != null) {
   control("stop")
   // Media keys are asynchronous. Wait on the HTTP worker for playback to drain.
   val deadline = SystemClock.elapsedRealtime() + 2000L
   while (audio.isMusicActive && SystemClock.elapsedRealtime() < deadline) {
    Thread.sleep(100)
   }
   // Allow VLC to close its player, including when playback was paused.
   Thread.sleep(750)
  }
  subtitleFile = track
  startActivity(playback)
  paused = false
  currentUrl = url
  timeline.launch(uri, offset)
 }
 @Synchronized
 fun control(action: String) {
  if (action == "stop" || action == "pause") progress(force = true)
  val key = when (action) {
   "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
   "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
   "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
   else -> return
  }
  val audio = getSystemService(AudioManager::class.java)
  audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
  audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
  paused = action == "pause"
  if (action == "stop") {
   timeline.stop()
   currentUrl = null
   subtitleFile?.delete()
   subtitleFile = null
  }
 }
 @Synchronized
 fun seek(id: String, media: String, position: Long) {
  require(id == receiverId && media.isNotEmpty()) { "TV or playback changed." }
  check(VlcAccess.granted(this)) { "Enable VLC progress on the TV." }
  timeline.seek(media, position)
 }
 override fun onDestroy(){ControllerAccess.get(this).cancel();sampler.shutdown();http?.stop();updateRunning(false);reg?.let{runCatching{nsd?.unregisterService(it)}};super.onDestroy()}
 override fun onBind(i:Intent?):IBinder?=null
}
class Server(val svc:ReceiverService):NanoHTTPD(8765){
 private fun readSubtitle(file: File): ByteArray {
  require(file.length() in 1L..2_097_152L) { "Choose an SRT file up to 2 MB." }
  val bytes = file.readBytes()
  require("-->" in bytes.toString(Charsets.UTF_8)) { "Invalid SRT file. Choose a subtitle with timestamps." }
  return bytes
 }

 override fun serve(s:IHTTPSession):Response {
  return try {
  val access = ControllerAccess.get(svc)
  if (s.uri == "/pair/start" || s.uri == "/pair/finish") {
   require(s.method == Method.POST && (s.headers["content-length"]?.toIntOrNull() ?: 0) in 1..2048)
   require(s.headers["content-type"]?.startsWith("application/json") == true)
   val body = HashMap<String,String>()
   s.parseBody(body)
   val input = JSONObject(requireNotNull(body["postData"]))
   check(input.optString("id") == svc.receiverId) { "TV changed. Find TVs again." }
   return response(if (s.uri == "/pair/start") access.begin(input) else access.finish(input))
  }
  if (!access.accepts(s.headers["authorization"])) {
   if (s.uri == "/status" && s.method == Method.GET)
    return response(JSONObject().put("id",svc.receiverId).put("name",svc.deviceName).put("state","locked"))
   return newFixedLengthResponse(Response.Status.UNAUTHORIZED,"application/json",
    JSONObject().put("ok",false).put("error","Pair this device on the TV.").toString())
  }
  if (s.uri == "/status" && s.method == Method.GET) return newFixedLengthResponse(Response.Status.OK, "application/json", svc.status().toString())
  if(s.uri=="/health")return response(JSONObject().put("ok",true))
  if (s.uri == "/seek" && s.method == Method.POST) {
   val body = HashMap<String, String>()
   s.parseBody(body)
   val request = JSONObject(requireNotNull(body["postData"]))
   svc.seek(request.getString("id"), request.getString("media"), request.getLong("positionMs"))
   return response(JSONObject().put("ok", true))
  }
  if(s.uri=="/control"&&s.method==Method.POST){val m=HashMap<String,String>();s.parseBody(m);val j=JSONObject(requireNotNull(m["postData"]));svc.control(j.optString("action"));return response(JSONObject().put("ok",true))}
  if (s.uri == "/subtitle" && s.method == Method.POST) {
   val files = HashMap<String, String>()
   s.parseBody(files)
   val path = requireNotNull(files["subtitle"]) { "Choose an SRT file first." }
   svc.addSubtitle(readSubtitle(File(path)))
   return response(JSONObject().put("ok", true).put("message", "Subtitle sent. VLC will reopen the stream."))
  }
  if(s.uri=="/play"&&s.method==Method.POST){
   val m=HashMap<String,String>();s.parseBody(m)
   val request = m["postData"]?.let { JSONObject(it) }
   val url = s.parms["url"] ?: request?.optString("url")
   val resume = request?.optBoolean("resume", false) == true
   if(url.isNullOrBlank()||(!url.startsWith("http://")&&!url.startsWith("https://")))return response(JSONObject().put("ok",false).put("error","Valid HTTP(S) URL required"))
   val temp=m["subtitle"]?.let{File(it)}
   val saved = temp?.let(::readSubtitle)
   svc.play(url, saved, resume = resume)
   return response(JSONObject().put("ok",true).put("message","VLC launch requested"))
  }
  response(JSONObject().put("ok",false).put("error","Not found"))
 }catch(e:Exception){response(JSONObject().put("ok",false).put("error",e.message?: "Request failed"))}
 }
 fun response(j:JSONObject):Response=newFixedLengthResponse(Response.Status.OK,"application/json",j.toString())
}
