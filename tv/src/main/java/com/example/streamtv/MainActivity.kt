package com.example.streamtv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.net.Inet4Address
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private enum class Page { HOME, SETTINGS, DEVICES, MOUSE, ABOUT }
    private var page = Page.HOME
    private val access by lazy { ControllerAccess.get(this) }
    private val prefs by lazy { getSharedPreferences("receiver", MODE_PRIVATE) }
    private val mouse by lazy { getSharedPreferences("mouse-options", MODE_PRIVATE) }
    private val ink = Color.rgb(245,247,255)
    private val muted = Color.rgb(182,204,233)
    private val accent = Color.rgb(206,190,255)
    private val night = Color.rgb(6,14,35)
    private val surface = Color.rgb(26,43,73)
    private var prompt: AlertDialog? = null
    private var showing: Any? = null
    private var address: TextView? = null
    private val service get() = Intent(this, ReceiverService::class.java)
    private val running get() = ReceiverService.running
    private val deviceName get() = Settings.Global.getString(contentResolver,"device_name")
        ?.takeIf { it.isNotBlank() } ?: Build.MODEL
    private val handler = Handler(Looper.getMainLooper())
    private val updateAddress = object : Runnable {
        override fun run() {
            address?.let {
                val cm = getSystemService(ConnectivityManager::class.java)
                val ip = cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.firstOrNull {
                    a -> a.address is Inet4Address
                }?.address?.hostAddress
                it.text = ip ?: "Connect this TV to Wi-Fi or Ethernet"
            }
            handler.postDelayed(this,5000)
        }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun toast(msg: String) = Toast.makeText(this,msg,Toast.LENGTH_LONG).show()
    private fun enabled(value: Boolean) = if (value) "On" else "Off"
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(value: String, size: Int, color: Int = muted) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (size >= 22) setTypeface(Typeface.DEFAULT,Typeface.BOLD)
        setPadding(0,dp(4),0,dp(4))
    }

    private fun action(title: String, click: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        stateListAnimator = null
        elevation = 0f
        textSize = 18f
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(18),dp(8),dp(18),dp(8))
        minHeight = dp(48)
        fun paint(active: Boolean) {
            background = GradientDrawable().apply {
                cornerRadius = dp(13).toFloat()
                setColor(if (active) accent else surface)
            }
            setTextColor(if (active) night else ink)
        }
        paint(false)
        setOnFocusChangeListener { _, focused -> paint(focused) }
        setOnClickListener { click() }
    }

    private fun LinearLayout.row(title: String, detail: String = "", click: () -> Unit) {
        val item = action(title,click)
        if (detail.isNotEmpty()) {
            val line = FrameLayout(this@MainActivity)
            item.setPadding(dp(18),dp(8),dp(138),dp(8))
            line.addView(item,FrameLayout.LayoutParams(-1,-2))
            val end = label(detail,16,ink).apply { elevation = dp(2).toFloat() }
            line.addView(end,FrameLayout.LayoutParams(-2,-2,Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd=dp(18) })
            val change = item.onFocusChangeListener
            item.onFocusChangeListener = View.OnFocusChangeListener { view, focus ->
                change?.onFocusChange(view,focus)
                end.setTextColor(if (focus) night else ink)
            }
            item.contentDescription = "$title, $detail"
            addView(line,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(7) })
        } else addView(item,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(7) })
    }

    private fun home(root: LinearLayout) {
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val brand = label("Stream Controller",21,ink)
        val logo = getDrawable(R.drawable.stream_logo)?.apply { setBounds(0,0,dp(34),dp(34)) }
        brand.setCompoundDrawablesRelative(logo,null,null,null)
        brand.compoundDrawablePadding = dp(12)
        head.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        val settings = action("⚙  Settings") { show(Page.SETTINGS) }
        head.addView(settings)
        root.addView(head)
        val vlc = runCatching { packageManager.getApplicationInfo("org.videolan.vlc",0).enabled }.getOrDefault(false)
        val fresh = !prefs.getBoolean("setupComplete",false)
        if (vlc && (fresh || !Settings.canDrawOverlays(this))) {
            setup(root)
            return
        }
        val body = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val left = column()
        if (!fresh || running) left.addView(label(if (running) "●  Receiver running" else "●  Receiver stopped",
            17,if (running) Color.rgb(129,242,154) else Color.rgb(255,154,152)))
        left.addView(label(if (!vlc || fresh && !running) "Set up your TV" else deviceName,34,ink).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (running) {
            address = label("",17)
            left.addView(address)
        }
        left.addView(label(when {
            !vlc -> "Install VLC for Android to play videos on this TV."
            running -> "Choose Pair device here first, then on your phone or PC."
            else -> "Connect your phone or PC to the same trusted Wi-Fi as this TV."
        },18))
        val primary = action(when {
            !vlc -> "Install VLC"
            running -> "Stop receiver"
            else -> "Start receiver"
        }) {
            when {
                !vlc -> launch(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=org.videolan.vlc")),
                    "Open Google Play and install VLC for Android by VideoLAN.")
                running -> stopService(service)
                else -> startForegroundService(service)
            }
        }
        val buttons = LinearLayout(this)
        val pairButton = if (running && vlc) action("Pair device") {
            if (!access.invite()) toast("Please wait a moment before pairing again.")
        } else null
        if (pairButton != null) buttons.addView(pairButton)
        buttons.addView(primary,LinearLayout.LayoutParams(-2,-2).apply { if (pairButton != null) marginStart=dp(10) })
        left.addView(buttons,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(18) })
        if (!vlc && running) left.addView(action("Stop receiver") { stopService(service) })
        body.addView(left,LinearLayout.LayoutParams(0,-2,1.35f))
        body.addView(object: View(this) {
            override fun onDraw(canvas: Canvas) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                val scale = minOf(width/320f,height/240f)
                canvas.translate((width-320*scale)/2,(height-240*scale)/2)
                canvas.scale(scale,scale)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                p.strokeCap = Paint.Cap.ROUND
                p.color = accent
                canvas.drawRoundRect(22f,39f,250f,178f,10f,10f,p)
                canvas.drawLine(90f,198f,182f,198f,p)
                canvas.drawLine(136f,178f,136f,198f,p)
                p.color = Color.rgb(91,237,223)
                canvas.drawRoundRect(262f,100f,308f,198f,8f,8f,p)
                canvas.drawLine(282f,187f,288f,187f,p)
                if (running && vlc) {
                    p.color = Color.rgb(129,242,154)
                    canvas.drawCircle(136f,108f,40f,p)
                    canvas.drawLine(117f,108f,131f,121f,p)
                    canvas.drawLine(131f,121f,156f,95f,p)
                } else getDrawable(R.drawable.stream_logo)?.apply { setBounds(97,69,175,147); draw(canvas) }
            }
        },LinearLayout.LayoutParams(0,dp(240),1f))
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        (pairButton ?: primary).requestFocus()
        primary.id = View.generateViewId()
        settings.id = View.generateViewId()
        settings.nextFocusDownId = pairButton?.let { it.id = View.generateViewId(); it.id } ?: primary.id
        primary.nextFocusUpId = settings.id
    }

    private fun setup(root: LinearLayout) {
        val allowed = Settings.canDrawOverlays(this)
        val content = column()
        content.addView(label("Keep your TV ready",29,ink))
        content.addView(label("The receiver starts automatically when you turn on the TV.",16))
        content.addView(label("Play from Home",22,ink))
        content.addView(label(if (allowed) "Enabled. Paired devices can launch VLC from the Home screen."
            else "To launch VLC from Home, allow Display over other apps for Stream Controller Receiver. This permission is required to finish setup.",16))
        fun finishSetup() {
            prefs.edit().putBoolean("setupComplete",true).apply()
            if (!running) startForegroundService(service)
            show(Page.HOME)
        }
        val primary = action(if (allowed) "Continue" else "Enable Play from Home") {
            if (Settings.canDrawOverlays(this)) finishSetup()
            else {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName"))
                if (runCatching { startActivity(intent) }.isFailure)
                    launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),"Open TV Settings → Apps → Special app access → Display over other apps.")
            }
        }
        content.addView(primary,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12) })
        root.addView(ScrollView(this).apply { addView(content) },
            LinearLayout.LayoutParams(-1,0,1f).apply { topMargin=dp(16) })
        primary.requestFocus()
    }

    private fun launch(intent: Intent, help: String) {
        if (runCatching { startActivity(intent) }.isFailure) toast(help)
    }

    private fun permission(title: String, description: String, intent: Intent) {
        AlertDialog.Builder(this).setTitle(title).setMessage(description)
            .setPositiveButton("Open TV settings") { _, _ ->
                if (intent.data != null && runCatching { startActivity(intent) }.isSuccess) return@setPositiveButton
                launch(Intent(intent.action),"Open TV settings to manage $title.")
            }.setNegativeButton("Not now",null).show()
    }

    private fun LinearLayout.settingsRows() {
        row("Paired devices",access.devices().size.toString()+"   ›") { show(Page.DEVICES) }
        row("VLC progress & resume",enabled(VlcAccess.granted(this@MainActivity))+"   ›") {
            permission("VLC progress & resume","See playback time, seek and resume on paired devices. Android grants broad notification access. Stream Controller uses VLC playback data only and stores resume positions on this TV.",
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        row("PC mouse",enabled(PointerService.instance != null)+"   ›") { show(Page.MOUSE) }
        row("About","›") { show(Page.ABOUT) }
    }

    private fun LinearLayout.mouseRows() {
        if (PointerService.failed) addView(label("Mouse unavailable. Restart the receiver.",16))
        row("Mouse accessibility",enabled(PointerService.instance != null)+"   ›") {
            permission("PC mouse","Allow approved PCs to send taps and swipes across TV apps. Accessibility grants access to window controls. Optional click compatibility uses control bounds locally without storing or sending screen text.",
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val controls = mouse.getBoolean("controls",false)
        row("Click & scroll compatibility",enabled(controls)) {
            mouse.edit().putBoolean("controls",!controls).apply()
            show(page)
        }
        val trust = getSharedPreferences("mouse-trust",MODE_PRIVATE)
        row("Forget approved mouse PCs",trust.all.size.toString()) {
            AlertDialog.Builder(this@MainActivity).setTitle("Forget all mouse approvals?")
                .setMessage("PCs will need approval again to move the pointer. Streaming access is unchanged.")
                .setNegativeButton("Cancel",null).setPositiveButton("Forget") { _,_ ->
                    trust.edit().clear().apply()
                    PointerService.instance?.forget()
                    show(page)
                }.show().apply { getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
        }
        addView(label("Pair Windows with this TV first. Open Mouse on the Windows remote and compare the codes before allowing control. Enable compatibility if a click or scroll has no effect.",16))
    }

    private fun LinearLayout.deviceRows() {
        val devices = access.devices()
        addView(label(if (devices.isEmpty()) "No paired devices. Choose Pair device on the receiver home screen first."
            else "Select a device to remove streaming access, even if it’s offline.",16))
        devices.forEach { device ->
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(device.since))
            row(device.name+"    ·    "+date,"Remove") {
                AlertDialog.Builder(this@MainActivity).setTitle("Remove "+device.name+"?")
                    .setMessage("This device will need a new code to stream. Android TV remote pairing is managed separately in TV settings.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove") { _,_ ->
                        if (access.remove(device)) {
                            if (device.mouse.isNotEmpty()) getSharedPreferences("mouse-trust",MODE_PRIVATE)
                                .edit().remove(device.mouse).apply()
                            toast("Access removed")
                        } else toast("Could not remove device")
                    }.show().apply { getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
            }
        }
    }

    private fun show(next: Page) {
        val previous = page
        val focus = (currentFocus as? Button)?.text?.toString()
        page = next
        address = null
        val root = column().apply {
            setPadding(dp(46),dp(26),dp(46),dp(22))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(night,Color.rgb(14,30,62)))
        }
        setContentView(root)
        if (page == Page.HOME) home(root) else {
            val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            header.addView(action("‹  Back") { back() })
            header.addView(label("   "+when (page) {
                Page.DEVICES -> "Paired devices ("+access.devices().size+")"
                Page.MOUSE -> "PC mouse"
                Page.ABOUT -> "About"
                else -> "Settings"
            },27,ink))
            root.addView(header,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(16) })
            val list = column()
            root.addView(ScrollView(this).apply { addView(list) },LinearLayout.LayoutParams(-1,0,1f))
            when (page) {
                Page.SETTINGS -> list.settingsRows()
                Page.MOUSE -> list.mouseRows()
                Page.DEVICES -> list.deviceRows()
                Page.ABOUT -> {
                    list.addView(label("Stream Controller  "+packageManager.getPackageInfo(packageName,0).versionName,22,ink))
                    list.addView(label(deviceName,20))
                    address = label("",18)
                    list.addView(address)
                    list.addView(label("Connect to the same trusted network. Choose Pair device on the TV first, then on your phone or PC. Keep this screen open to see the code. Only pair devices you trust.",17))
                    list.addView(label("VLC for Android is required. Android TV navigation and PC mouse control have separate permissions.",16))
                }
                else -> Unit
            }
            val target = when (previous) {
                Page.HOME -> "Paired devices"
                Page.MOUSE -> "PC mouse"
                Page.DEVICES -> "Paired devices"
                Page.ABOUT -> "About"
                else -> focus
            }
            val buttons = list.getFocusables(View.FOCUS_FORWARD).filterIsInstance<Button>()
            (buttons.firstOrNull { it.text == if (previous == page) focus else target }
                ?: buttons.firstOrNull())?.requestFocus()
        }
        handler.removeCallbacks(updateAddress)
        updateAddress.run()
    }

    private fun back() {
        when (page) {
            Page.HOME -> finish()
            Page.SETTINGS -> show(Page.HOME)
            else -> show(Page.SETTINGS)
        }
    }

    @Deprecated("TV remote Back")
    override fun onBackPressed() = back()

    private fun prompts() {
        if (!ReceiverService.screenVisible || isFinishing) return
        val pair = access.challenge()
        val mouseRequest = PointerService.request
        val waiting = access.waiting()
        val item = pair ?: if (waiting) access else mouseRequest
        if (showing === item) return
        prompt?.dismiss()
        showing = item
        prompt = when {
            pair != null -> AlertDialog.Builder(this)
                .setTitle("Pair "+pair.name+"?")
                .setMessage("Check that "+pair.check+" appears on your device. If it matches, enter this code there within two minutes.\n\n"+pair.code.chunked(3).joinToString("  ")+"\n\nOnly share this code with a device you trust.")
                .setNegativeButton("Cancel") { _,_ -> access.cancel() }
                .setOnCancelListener { access.cancel() }.show().apply {
                    window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    findViewById<TextView>(android.R.id.message)?.apply {
                        textSize = 19f
                        val content = android.text.SpannableString(text)
                        val index = text.indexOf(pair.code.chunked(3).joinToString("  "))
                        if (index >= 0) content.setSpan(android.text.style.RelativeSizeSpan(1.65f),index,index+8,0)
                        text = content
                    }
                }
            waiting -> AlertDialog.Builder(this)
                .setTitle("Ready to pair")
                .setMessage("Within two minutes, select this TV and choose Pair device on your phone or PC. Cancel any request you don’t recognize.")
                .setNegativeButton("Cancel") { _,_ -> access.cancel() }
                .setOnCancelListener { access.cancel() }.show()
            mouseRequest != null -> AlertDialog.Builder(this)
                .setTitle("Allow PC mouse?")
                .setMessage("Only allow control if Windows shows "+mouseRequest.code)
                .setPositiveButton("Allow") { _,_ -> PointerService.instance?.approve(mouseRequest) }
                .setNegativeButton("Deny") { _,_ -> mouseRequest.answer.countDown() }
                .setOnCancelListener { mouseRequest.answer.countDown() }.show().apply { getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
            else -> null
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        BootReceiver.restoreManifestDefault(this)
        page = Page.entries.getOrNull(state?.getInt("page") ?: 0) ?: Page.HOME
        // Remember first launch before a boot-started service can create an ID mid-setup.
        if (!prefs.contains("setupComplete")) {
            prefs.edit().putBoolean("setupComplete",prefs.contains("id")).apply()
        }
        if (state == null && prefs.getBoolean("setupComplete",false) && Settings.canDrawOverlays(this) && !running) startForegroundService(service)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page",page.ordinal)
        super.onSaveInstanceState(outState)
    }
    override fun onStart() {
        super.onStart()
        ReceiverService.screenVisible = true
        ReceiverService.onRunningChanged = { if (page == Page.HOME) show(page) }
        access.onChange = {
            if (page == Page.DEVICES || page == Page.SETTINGS) show(page)
            prompts()
        }
        PointerService.onChange = { prompts() }
    }
    override fun onResume() {
        super.onResume()
        if (!Settings.canDrawOverlays(this)) prefs.edit().putBoolean("setupComplete",false).apply()
        show(page)
        prompts()
    }
    override fun onPause() {
        access.cancel()
        super.onPause()
    }
    override fun onStop() {
        ReceiverService.screenVisible = false
        ReceiverService.onRunningChanged = null
        PointerService.onChange = null
        access.onChange = null
        access.cancel()
        PointerService.request?.answer?.countDown()
        prompt?.dismiss()
        showing = null
        handler.removeCallbacks(updateAddress)
        super.onStop()
    }
}
