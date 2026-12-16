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
 private lateinit var status: TextView
 private lateinit var backgroundAccess: Button

 override fun onResume() {
  super.onResume()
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
  ReceiverService.onRunningChanged = showStatus
  showStatus(ReceiverService.running)
 }

 override fun onStop() {
  if (ReceiverService.onRunningChanged === showStatus) {
   ReceiverService.onRunningChanged = null
  }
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