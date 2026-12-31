package com.zion.physicalkeypro

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Shared log for the keyboard swipe test. The test screen writes what reaches an app; the
 * keyboard writes what reaches PhysicalKeyPro while the test is running. Kept in memory only.
 */
object TouchLog {
    private val lines = ArrayList<String>()
    private var start = 0L
    @Volatile var until = 0L
        private set
    var listener: (() -> Unit)? = null

    val running get() = SystemClock.uptimeMillis() < until

    fun begin() = synchronized(lines) {
        lines.clear(); start = SystemClock.uptimeMillis(); until = start + 5 * 60_000 // 5 minutes
    }
    fun end() { until = 0 }

    fun add(where: String, text: String) {
        if (!running) return
        synchronized(lines) {
            val t = (SystemClock.uptimeMillis() - start) / 1000.0
            lines.add("%6.2fs  %-8s %s".format(t, where, text))
            if (lines.size > 400) lines.removeAt(0)
        }
        listener?.invoke()
    }

    fun text(): String = synchronized(lines) { lines.joinToString("\n") }

    fun sources(s: Int): String = listOf(
        InputDevice.SOURCE_KEYBOARD to "keyboard", InputDevice.SOURCE_DPAD to "dpad",
        InputDevice.SOURCE_TOUCHSCREEN to "touchscreen", InputDevice.SOURCE_MOUSE to "mouse",
        InputDevice.SOURCE_TOUCHPAD to "touchpad", InputDevice.SOURCE_TRACKBALL to "trackball",
        InputDevice.SOURCE_MOUSE_RELATIVE to "mouse-relative", InputDevice.SOURCE_ROTARY_ENCODER to "rotary",
        InputDevice.SOURCE_JOYSTICK to "joystick", InputDevice.SOURCE_STYLUS to "stylus",
    ).filter { (bit, _) -> s and bit == bit }.joinToString("+") { it.second }.ifEmpty { "0x" + Integer.toHexString(s) }

    fun device(id: Int): String = InputDevice.getDevice(id)?.name ?: "device $id"

    fun motion(e: MotionEvent): String {
        val axes = buildList {
            add("x=%.0f y=%.0f".format(e.x, e.y))
            listOf(MotionEvent.AXIS_VSCROLL to "vscroll", MotionEvent.AXIS_HSCROLL to "hscroll",
                MotionEvent.AXIS_RELATIVE_X to "relX", MotionEvent.AXIS_RELATIVE_Y to "relY")
                .forEach { (a, n) -> val v = e.getAxisValue(a); if (v != 0f) add("$n=%.2f".format(v)) }
        }.joinToString(" ")
        return "${MotionEvent.actionToString(e.actionMasked)} [${sources(e.source)}] fingers=${e.pointerCount} $axes · ${device(e.deviceId)}"
    }

    fun key(e: KeyEvent): String =
        "${if (e.action == KeyEvent.ACTION_DOWN) "down" else "up"} ${KeyEvent.keyCodeToString(e.keyCode)} [${sources(e.source)}] · ${device(e.deviceId)}"
}

/**
 * Keyboard swipe test: swipe on the physical keys and see what the phone sends. Shows whether a
 * keyboard app can use swipes, and how (scroll events, arrow keys, touchpad, or nothing).
 */
class TouchTestActivity : Activity() {

    private lateinit var out: TextView
    private lateinit var captureBtn: Button
    private lateinit var area: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Style.load(Prefs(this).sp, Style.isNight(this))
        TouchLog.begin()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Style.bg)
            setPadding(dp(16), dp(16), dp(16), dp(12))
            fitsSystemWindows = true
        }
        fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = size; setTextColor(Style.fg)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(text("Keyboard swipe test", 20f, bold = true))
        root.addView(text("1. Swipe on the keys without pressing: left, right, up, down.\n" +
            "2. Tap \"Capture\" and swipe again.\n" +
            "3. Tap the text box, type a letter so the bar shows, then flick up.\n" +
            "Then tap \"Copy\" and paste the result to Claude.", 13f))

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            captureBtn = Button(context).apply { text = "Capture"; setOnClickListener { toggleCapture() } }
            addView(captureBtn)
            addView(Button(context).apply { text = "Copy"; setOnClickListener { copy() } })
            addView(Button(context).apply { text = "Clear"; setOnClickListener { TouchLog.begin(); logDevices(); show() } })
        })
        root.addView(EditText(this).apply {
            hint = "Tap here, then swipe on the keys"
            setTextColor(Style.fg); setHintTextColor(Style.muted)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // A focusable area that can capture the keyboard touchpad (if it is one).
        area = View(this).apply {
            isFocusable = true; isFocusableInTouchMode = true
            setOnCapturedPointerListener { _, e -> TouchLog.add("capture", TouchLog.motion(e)); true }
        }
        root.addView(area, LinearLayout.LayoutParams(1, 1))

        out = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 10f; setTextColor(Style.fg)
            setTextIsSelectable(true)
        }
        root.addView(ScrollView(this).apply { addView(out) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
        setContentView(root)

        logDevices()
        TouchLog.listener = { runOnUiThread { show() } }
        show()
    }

    override fun onDestroy() {
        TouchLog.listener = null
        TouchLog.end()
        super.onDestroy()
    }

    /** Which input devices the phone has, and what each can send. */
    private fun logDevices() {
        InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { !it.isVirtual }.forEach {
            TouchLog.add("device", "${it.name} [${TouchLog.sources(it.sources)}]")
        }
    }

    private fun toggleCapture() {
        if (area.hasPointerCapture()) {
            area.releasePointerCapture(); captureBtn.text = "Capture"
            TouchLog.add("capture", "off")
        } else {
            area.requestFocus(); area.requestPointerCapture(); captureBtn.text = "Stop capture"
            TouchLog.add("capture", "on (press Back or Stop capture to end)")
        }
    }

    private fun show() {
        out.text = TouchLog.text().ifEmpty { "Nothing yet. Swipe on the keys." }
    }

    private fun copy() {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("PhysicalKeyPro swipe test", "PhysicalKeyPro swipe test\n" + TouchLog.text()))
        Toast.makeText(this, "Copied. Paste it to Claude", Toast.LENGTH_SHORT).show()
    }

    // Everything that reaches this screen (an app), except finger touches on the screen itself.
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        TouchLog.add("app", TouchLog.motion(e)); return super.dispatchGenericMotionEvent(e)
    }
    private var moves = 0
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        // Screen taps are logged too (with the device name), so a keyboard that reports as a
        // second touch screen still shows up. Moves are thinned out to keep the log readable.
        if (e.actionMasked != MotionEvent.ACTION_MOVE || moves++ % 6 == 0) TouchLog.add("app", "touch " + TouchLog.motion(e))
        return super.dispatchTouchEvent(e)
    }
    override fun dispatchTrackballEvent(e: MotionEvent): Boolean {
        TouchLog.add("app", "trackball " + TouchLog.motion(e)); return super.dispatchTrackballEvent(e)
    }
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK && area.hasPointerCapture()) { toggleCapture(); return true }
        TouchLog.add("app", TouchLog.key(e)); return super.dispatchKeyEvent(e)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

}
