package com.zion.physicalkeypro

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * "Type anywhere": open any app and just start typing.
 *
 * A keyboard only gets keys once a text box is selected. This optional accessibility helper
 * watches for one thing: a letter pressed while NO text box is selected. Then it selects the
 * app's text box (or taps its search button if there's no box on screen) and hands the letter
 * to PhysicalKeyPro, which types it in the right language.
 *
 * It reads nothing else on screen, stores nothing, and the app has no internet permission.
 */
class TypeAnywhere : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val swallowed = HashSet<Int>()
    private lateinit var prefs: Prefs
    private var home: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        home = homePackage()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(event: KeyEvent): Boolean = try { handleKey(event) } catch (t: Throwable) { false }

    private fun handleKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        // Let the release of a letter we took go nowhere, so the app never sees half a key press.
        if (event.action == KeyEvent.ACTION_UP) return swallowed.remove(code)
        if (code !in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) return false
        if (event.repeatCount > 0) return code in swallowed
        if (!::prefs.isInitialized || !prefs.typeAnywhere) return false
        if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed || event.isFunctionPressed) return false // shortcuts stay shortcuts

        val ime = KeyboardService.instance ?: return false // PhysicalKeyPro isn't the keyboard in use
        if (ime.inTextBox) return false                    // already typing somewhere: nothing to do

        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString() ?: return false
        if (pkg == packageName || pkg == home || pkg == "com.android.systemui" || pkg in SKIP) return false

        // Something that takes keys itself is selected (a terminal, a game, a text box): leave it alone.
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && (focused.isEditable || TAKES_KEYS.any { focused.className?.contains(it) == true })) return false

        val box = findTextBox(root)
        when {
            box != null -> select(box)
            prefs.typeAnywhereSearch -> {
                val search = findSearchButton(root) ?: return false
                search.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                waitForTextBox(tries = 10) // most apps select their search box by themselves
            }
            else -> return false
        }
        pending = Pending(code, event.metaState, System.currentTimeMillis())
        swallowed.add(code)
        return true
    }

    /** Selects a text box: focus first; tapping it is the fallback for apps that ignore focus. */
    private fun select(box: AccessibilityNodeInfo) {
        if (!box.performAction(AccessibilityNodeInfo.ACTION_FOCUS) || !box.isFocused) {
            box.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    /** After tapping a search button: if the app didn't select its new search box, select it. */
    private fun waitForTextBox(tries: Int) {
        handler.postDelayed({
            try {
                if (pending == null || KeyboardService.instance?.inTextBox == true) return@postDelayed
                val box = rootInActiveWindow?.let(::findTextBox)
                if (box != null) select(box) else if (tries > 1) waitForTextBox(tries - 1)
            } catch (_: Throwable) {}
        }, 120)
    }

    /** The visible text box nearest the top of the screen (like the first box of a form). */
    private fun findTextBox(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        walk(root).filter { it.isEditable && it.isVisibleToUser && it.isEnabled }.minByOrNull { top(it) }

    /** A visible search button ("Search" / "חיפוש"), nearest the top. */
    private fun findSearchButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        walk(root).filter { n ->
            n.isVisibleToUser && n.isEnabled &&
                listOfNotNull(n.contentDescription, n.text, n.viewIdResourceName?.substringAfter('/'))
                    .any { label -> SEARCH_WORDS.any { label.toString().contains(it, ignoreCase = true) } }
        }.mapNotNull(::clickable).minByOrNull { top(it) }

    private fun clickable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = n
        repeat(4) { if (cur?.isClickable == true) return cur; cur = cur?.parent }
        return null
    }

    private fun top(n: AccessibilityNodeInfo): Int = Rect().also { n.getBoundsInScreen(it) }.top

    /** Every node of the window, breadth-first, capped so huge screens stay fast. */
    private fun walk(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen < 1500) {
            val n = queue.removeFirst(); seen++
            yield(n)
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
    }

    private fun homePackage(): String? = try {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    } catch (t: Throwable) { null }

    data class Pending(val keyCode: Int, val meta: Int, val at: Long)

    companion object {
        /** The letter that selected the text box, waiting for PhysicalKeyPro to type it. */
        @Volatile var pending: Pending? = null

        /** Takes the waiting letter if it's fresh (pressed in the last 2.5 seconds). */
        fun takePending(): Pending? {
            val p = pending ?: return null
            pending = null
            return if (System.currentTimeMillis() - p.at < 2500) p else null
        }

        private val SEARCH_WORDS = listOf("search", "חיפוש", "חפש")
        /** Focused views that take keys themselves. */
        private val TAKES_KEYS = listOf("Terminal", "SurfaceView", "TextureView")
        /** Apps whose letter keys are their own (terminals). */
        private val SKIP = setOf("com.termux", "jackpal.androidterm")

        fun component(c: Context) = ComponentName(c, TypeAnywhere::class.java)

        fun isOn(c: Context): Boolean = try {
            val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val me = component(c)
            list.split(':').any { ComponentName.unflattenFromString(it) == me }
        } catch (t: Throwable) { false }

        /**
         * Turns the helper on directly when the adb permission from "Stay selected" was granted
         * (no trip through Accessibility settings). Returns false if it couldn't.
         */
        fun turnOnWithAdbPermission(c: Context): Boolean = try {
            val cr = c.contentResolver
            val me = component(c).flattenToString()
            val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val updated = (list.split(':').filter { it.isNotBlank() && it != me } + me).joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            isOn(c)
        } catch (t: Throwable) { false }
    }
}
