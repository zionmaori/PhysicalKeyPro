package com.zion.physicalkeypro

import android.view.InputDevice
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.Window
import kotlin.math.abs

/**
 * Recognises a flick up on the keys: quick, mostly straight up, and with no key pressed on the way.
 * Distances are in the touchpad's own pixels (about 1080 wide). On a Titan 2 Elite real flicks cover
 * roughly 150-470 px in 70-160 ms, and fingers brushing the keys while typing stay under 100 px.
 */
class FlickUp {
    companion object {
        const val MIN_DISTANCE = 140f
        const val MAX_MS = 350L
        /** The phone cuts some very quick flicks short; those count from a shorter distance, but only when really fast. */
        const val MIN_CUT_DISTANCE = 80f
        const val MIN_CUT_SPEED = 2f
        /** A held key repeats well within this. The Titan's Fn key never reports its release, so it can't count as held forever. */
        const val HELD_MS = 700L

        /**
         * Which of [count] suggestions a flick picks: the left, middle or right one, by the third of the keys it started in.
         * With fewer than three words, the places without one pick the last word. -1 when there are none.
         */
        fun slot(startX: Float, min: Float, max: Float, count: Int): Int {
            if (count <= 0) return -1
            val third = if (max > min) ((startX - min) / (max - min) * 3).toInt().coerceIn(0, 2) else 0
            return minOf(third, count - 1)
        }
    }

    /** Where the finger landed. */
    var x = 0f
        private set
    private var y = 0f
    private var time = 0L
    private var tracking = false
    private val keysHeld = HashMap<Int, Long>()

    fun down(x: Float, y: Float, time: Long) {
        this.x = x; this.y = y; this.time = time
        tracking = keysHeld.values.none { time - it < HELD_MS }
    }

    /** A second finger, or anything else that makes this touch not a flick. */
    fun reject() { tracking = false }

    fun keyDown(code: Int, time: Long) { keysHeld[code] = time; tracking = false }
    fun keyUp(code: Int) { keysHeld.remove(code) }
    /** Key-ups can get lost when the text box changes. */
    fun reset() { keysHeld.clear(); tracking = false }

    /** The finger lifted here ([cut] = the phone ended the touch itself). True if it was a flick up. */
    fun up(x: Float, y: Float, time: Long, cut: Boolean = false): Boolean {
        if (!tracking) return false
        tracking = false
        val rise = this.y - y
        val ms = (time - this.time).coerceAtLeast(1)
        if (ms > MAX_MS || abs(x - this.x) > rise / 2) return false
        return if (cut) rise >= MIN_CUT_DISTANCE && rise / ms >= MIN_CUT_SPEED else rise >= MIN_DISTANCE
    }
}

/** The touch layer over the Titan's keys. Depending on the phone's settings it reports as a touchpad or as a touch screen. */
object KeysTouchpad {
    const val DEVICE = "touchPad"
    private const val WIDTH = 1079f // the Titan 2 Elite's, if the phone doesn't say
    /** Left and right edge of the touch layer, in the same units as the event's x. */
    fun edges(e: MotionEvent): Pair<Float, Float> {
        val r = e.device?.getMotionRange(MotionEvent.AXIS_X, e.source)
        return if (r != null && r.range > 0) r.min to r.max else 0f to WIDTH
    }
    fun sent(e: MotionEvent) = e.isFromSource(InputDevice.SOURCE_TOUCHPAD) || e.device?.name == DEVICE
}

/**
 * With Scroll assistant on, the phone hands touches on the keys to the keyboard's window while the bar
 * is showing. They land on the window itself, not on a button in it, so they're picked up here.
 */
class KeysTouchCallback(
    private val window: Window.Callback,
    private val onKeysTouch: (MotionEvent) -> Boolean,
) : Window.Callback by window {
    override fun dispatchTouchEvent(e: MotionEvent) = onKeysTouch(e) || window.dispatchTouchEvent(e)
    override fun dispatchGenericMotionEvent(e: MotionEvent) = onKeysTouch(e) || window.dispatchGenericMotionEvent(e)

    // Kotlin's "by" skips methods that have a default body in Java.
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
        window.onProvideKeyboardShortcuts(data, menu, deviceId)
    override fun onPointerCaptureChanged(hasCapture: Boolean) = window.onPointerCaptureChanged(hasCapture)
}
