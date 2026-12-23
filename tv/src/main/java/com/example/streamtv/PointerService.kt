package com.example.streamtv

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class PointerService : AccessibilityService() {
    companion object {
        internal var instance: PointerService? = null
        internal var request: PointerServer.Request? = null
        internal var onChange: (() -> Unit)? = null
        internal var failed = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var server: PointerServer? = null
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val density get() = resources.displayMetrics.density
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(1f, 24f); lineTo(7f, 18f); lineTo(12f, 28f)
        lineTo(17f, 25f); lineTo(12f, 16f); lineTo(21f, 16f); close()
    }
    private var x = 0f
    private var y = 0f
    private var down: PointF? = null
    private var attached = false
    private val cursor by lazy {
        object : View(this) {
            override fun onDraw(canvas: Canvas) {
                canvas.translate(this@PointerService.x, this@PointerService.y)
                canvas.scale(density, density)
                pen.style = Paint.Style.STROKE
                pen.strokeJoin = Paint.Join.ROUND
                pen.strokeWidth = 3f
                pen.color = Color.BLACK
                canvas.drawPath(arrow, pen)
                pen.style = Paint.Style.FILL
                pen.color = if (down == null) Color.WHITE else Color.YELLOW
                canvas.drawPath(arrow, pen)
            }
        }
    }
    private val hide = Runnable {
        down = null
        if (attached) {
            runCatching { windows.removeViewImmediate(cursor) }
            attached = false
        }
    }

    override fun onServiceConnected() {
        // TV launchers put tab controls under layout-only containers. Android
        // otherwise prunes parts of that subtree from the accessibility view.
        serviceInfo = serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        instance = this
        receiverChanged(ReceiverService.running)
    }

    internal fun receiverChanged(running: Boolean) {
        if (!running) {
            server?.close()
            server = null
            request = null
            hide.run()
        } else if (server == null) {
            failed = false
            server = PointerServer(this).also { it.start() }
        }
        onChange?.invoke()
    }

    internal fun forget() {
        getSharedPreferences("mouse-trust", Context.MODE_PRIVATE).edit().clear().apply()
        receiverChanged(false)
        main.postDelayed({ if (instance === this) receiverChanged(ReceiverService.running) }, 500)
    }

    internal fun approve(value: PointerServer.Request) {
        if (request === value) server?.approve(value)
        request = null
        onChange?.invoke()
    }

    internal fun requestApproval(owner: PointerServer, value: PointerServer.Request) {
        main.post {
            if (owner === server && ReceiverService.screenVisible) {
                request = value
                onChange?.invoke()
            }
        }
    }

    internal fun serverFailed(owner: PointerServer, error: Exception) {
        android.util.Log.w("PCMouse", "Listener failed", error)
        main.post {
            if (owner === server) {
                failed = true
                receiverChanged(false)
            }
        }
    }

    internal fun finishSession(owner: PointerServer) {
        main.post {
            if (owner === server) {
                request = null
                hide.run()
                onChange?.invoke()
            }
        }
    }

    internal fun command(owner: PointerServer, grant: ControllerAccess.Device, op: Int, u: Int, v: Int) {
        main.post {
            if (owner !== server || !ReceiverService.running || !ControllerAccess.get(this).active(grant)) return@post
            if (!attached) {
                val params = WindowManager.LayoutParams(-1, -1,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT)
                params.gravity = Gravity.TOP or Gravity.START
                if (runCatching { windows.addView(cursor, params) }.isFailure) {
                    serverFailed(owner, IllegalStateException("Cannot show TV pointer"))
                    return@post
                }
                attached = true
            }
            val w = cursor.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val h = cursor.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            x = u / 65535f * (w - 1)
            y = v / 65535f * (h - 1)
            main.removeCallbacks(hide)
            main.postDelayed(hide, 8000)
            cursor.postInvalidateOnAnimation()
            when (op) {
                2 -> down = PointF(x, y)
                3 -> {
                    val from = down ?: return@post
                    down = null
                    val drag = PointF.length(x - from.x, y - from.y) > 10 * density
                    if (!drag) {
                        // Target the press location even if the mouse shifted slightly on release.
                        if (!performAtPointer(AccessibilityNodeInfo.ACTION_CLICK, from.x, from.y))
                            gesture(from.x, from.y, from.x, from.y, 60L)
                        return@post
                    }
                    gesture(from.x, from.y, x, y, 360L)
                }
                4, 5 -> {
                    val action = if (op == 4) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    if (performAtPointer(action)) return@post
                    val distance = h * .16f * if (op == 4) 1 else -1
                    val center = y.coerceIn(h * .2f, h * .8f)
                    gesture(x, center - distance, x, center + distance, 240L)
                }
            }
        }
    }

    // TV firmware may accept dispatchGesture but discard touch input. Prefer the
    // deepest actionable control at the pointer when the user opts into this mode.
    private fun performAtPointer(action: Int, px: Float = x, py: Float = y): Boolean {
        if (!getSharedPreferences("mouse-options", MODE_PRIVATE).getBoolean("controls", false)) return false
        // Launchers recycle views on tab changes, even when the active window stays the same.
        if (Build.VERSION.SDK_INT >= 33) clearCache()
        val root = rootInActiveWindow ?: return false
        var remaining = 400
        val bounds = Rect()
        fun visit(node: android.view.accessibility.AccessibilityNodeInfo, depth: Int): Boolean {
            if (--remaining < 0 || depth > 40) return false
            if (Build.VERSION.SDK_INT < 33 && !node.refresh()) return false
            node.getBoundsInScreen(bounds)
            if (!bounds.contains(px.toInt(), py.toInt())) return false
            for (i in node.childCount - 1 downTo 0) {
                if (remaining <= 0) break
                val child = node.getChild(i) ?: continue
                try {
                    if (visit(child, depth + 1)) return true
                } finally {
                    @Suppress("DEPRECATION")
                    child.recycle()
                }
            }
            if (!node.isVisibleToUser || !node.isEnabled) return false
            if (action == AccessibilityNodeInfo.ACTION_CLICK && node.isFocusable &&
                !node.isFocused && !node.isScrollable && node.actionList.any { it.id == action }) {
                // Some TV tabs activate on input focus and ignore an unfocused click.
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            }
            if (node.actionList.none { it.id == action }) return false
            return node.performAction(action)
        }
        return try {
            visit(root, 0)
        } catch (_: IllegalStateException) {
            false
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun gesture(a: Float, b: Float, c: Float, d: Float, duration: Long) {
        val path = Path().apply { moveTo(a, b); if (a != c || b != d) lineTo(c, d) }
        val stroke = GestureDescription.StrokeDescription(path, 0, duration)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { hide.run() }
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        receiverChanged(false)
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        if (instance === this) {
            instance = null
            receiverChanged(false)
        }
        super.onDestroy()
    }
}
