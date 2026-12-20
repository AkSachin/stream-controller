package com.example.streamtv
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.net.Uri
import android.provider.Settings
import android.widget.*
class MainActivity:Activity(){
 private lateinit var progressAccess: Button
 private lateinit var status: TextView
 private lateinit var backgroundAccess: Button

 private lateinit var mouseSettings: Button
 private lateinit var allowMouse: Button
 private lateinit var forgetMouse: Button
 private val refreshMouse: () -> Unit = {
  val active = PointerService.instance != null
  mouseSettings.text = when {
   !active -> "Enable PC mouse in Accessibility settings"
   PointerService.failed -> "Mouse unavailable · Restart receiver"
   else -> "PC mouse enabled · Manage accessibility"
  }
  forgetMouse.visibility = if (active) android.view.View.VISIBLE else android.view.View.GONE
  val request = PointerService.request
  allowMouse.visibility = if (request == null) android.view.View.GONE else android.view.View.VISIBLE
  if (request != null) {
   allowMouse.text = "Allow PC mouse only if Windows shows " + request.code
   allowMouse.setOnClickListener { PointerService.instance?.approve(request) }
  }
 }

 override fun onResume() {
  super.onResume()
  progressAccess.text = if (VlcAccess.granted(this)) "VLC progress enabled · Manage access"
   else "Enable VLC progress and resume"
  refreshMouse()
  backgroundAccess.text = if (Settings.canDrawOverlays(this)) {
   "Playback from Home enabled · Manage access"
  } else {
   "Enable playback from Home"
  }
 }

 private fun openPlaybackSettings() {
  val settings = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
  if (runCatching { startActivity(settings) }.isFailure) {
   if (runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }.isFailure) {
    Toast.makeText(this, "Open TV Settings → Apps → Special app access → Display over other apps.", Toast.LENGTH_LONG).show()
   }
  }
 }
 private val showStatus: (Boolean) -> Unit = { running ->
  val dot = GradientDrawable().apply {
   shape = GradientDrawable.OVAL
   val diameter = (12 * resources.displayMetrics.density).toInt()
   setSize(diameter, diameter)
   setColor(if (running) Color.rgb(74, 222, 128) else Color.rgb(248, 113, 113))
  }
  status.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
  status.text = if (running) "Receiver running" else "Receiver stopped"
 }

 override fun onStart() {
  super.onStart()
  ReceiverService.screenVisible = true
  PointerService.onChange = refreshMouse
  refreshMouse()
  ReceiverService.onRunningChanged = showStatus
  showStatus(ReceiverService.running)
 }

 override fun onStop() {
  if (ReceiverService.onRunningChanged === showStatus) {
   ReceiverService.onRunningChanged = null
  }
  if (PointerService.onChange === refreshMouse) PointerService.onChange = null
  ReceiverService.screenVisible = false
  super.onStop()
 }

 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
 val l=LinearLayout(this).apply{orientation=1;setPadding(30,30,30,30)}
 l.addView(TextView(this).apply {
  text = "Stream Controller Receiver"
  textSize = 22f
  val size = (36 * resources.displayMetrics.density).toInt()
  val logo = getDrawable(R.drawable.stream_logo)?.apply { setBounds(0, 0, size, size) }
  setCompoundDrawablesRelative(logo, null, null, null)
  compoundDrawablePadding = size / 3
  setPadding(0, 0, 0, size / 3)
 })
 l.addView(TextView(this).apply{text="Install VLC and connect your phone or PC to the same trusted Wi-Fi. To start videos from Home, allow Display over other apps for Stream Controller Receiver.";textSize=18f})
 status = TextView(this).apply {
  textSize = 18f
  accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
  val spacing = (12 * resources.displayMetrics.density).toInt()
  compoundDrawablePadding = spacing
  setPadding(0, spacing, 0, spacing)
 }
 l.addView(status)
 l.addView(Button(this).apply{text="Start receiver";setOnClickListener{startForegroundService(Intent(this@MainActivity,ReceiverService::class.java))}})
 l.addView(Button(this).apply{text="Stop receiver";setOnClickListener{stopService(Intent(this@MainActivity,ReceiverService::class.java))}})
 backgroundAccess = Button(this).apply { setOnClickListener { openPlaybackSettings() } }
 l.addView(backgroundAccess)
 progressAccess = Button(this).apply {
  setOnClickListener {
   android.app.AlertDialog.Builder(this@MainActivity)
    .setTitle("VLC progress and resume")
    .setMessage("Allow Stream Controller VLC progress in Notification access to show playback time and seek from your controllers. Android grants notification access for media sessions. This app only uses VLC playback data and saves resume times here on the TV. Devices on your trusted network can see playback progress and control playback.")
    .setPositiveButton("Open settings") { _, _ ->
     if (runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.isFailure)
      Toast.makeText(this@MainActivity, "Open Settings → Special app access → Notification access", Toast.LENGTH_LONG).show()
    }.setNegativeButton("Cancel", null).show()
  }
 }
 l.addView(progressAccess)
 allowMouse = Button(this)
 l.addView(allowMouse)
 mouseSettings = Button(this).apply {
  setOnClickListener {
   if (runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.isFailure) {
    Toast.makeText(this@MainActivity, "Open Settings → Accessibility → Stream Controller PC mouse", Toast.LENGTH_LONG).show()
   }
  }
 }
 l.addView(mouseSettings)
 forgetMouse = Button(this).apply {
  text = "Forget approved mouse PCs"
  setOnClickListener {
   PointerService.instance?.forget()
   Toast.makeText(this@MainActivity, "PC mouse access revoked", Toast.LENGTH_SHORT).show()
  }
 }
 l.addView(forgetMouse)
 val mouseOptions = getSharedPreferences("mouse-options", MODE_PRIVATE)
 l.addView(CheckBox(this).apply {
  text = "Use accessible controls for mouse clicks and scrolling"
  textSize = 17f
  isChecked = mouseOptions.getBoolean("controls", false)
  setOnCheckedChangeListener { _, checked ->
   mouseOptions.edit().putBoolean("controls", checked).apply()
  }
 })
 l.addView(CheckBox(this).apply {
  text = "Start receiver when TV boots"
  textSize = 18f
  isChecked = BootReceiver.isEnabled(this@MainActivity)
  setOnCheckedChangeListener { _, checked ->
   BootReceiver.setEnabled(this@MainActivity, checked)
  }
 })
 setContentView(ScrollView(this).apply { addView(l) });startForegroundService(Intent(this,ReceiverService::class.java))
 }
}