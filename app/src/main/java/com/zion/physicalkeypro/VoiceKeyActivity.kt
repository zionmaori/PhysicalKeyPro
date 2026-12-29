package com.zion.physicalkeypro

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * What the phone's side button opens.
 *  • Text box selected: hands over to the keyboard's voice typing and closes before anything shows.
 *  • Anywhere else: a small card that listens and writes a voice note. Press the button again,
 *    Enter or Save to keep it; leaving the card keeps it too. Only Discard throws it away.
 */
class VoiceKeyActivity : Activity(), VoiceInput.Listener {

    private val handler = Handler(Looper.getMainLooper())
    private val quiet = Runnable { end(save = true) }
    private lateinit var prefs: Prefs
    private var voice: VoiceInput? = null
    private var hebrew = true
    private var finalText = ""  // finished pieces of speech
    private var partial = ""    // the piece still being heard
    private var askingForMic = false
    private var ended = false

    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var bodyScroll: ScrollView
    private lateinit var level: ProgressBar
    private lateinit var languageChip: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (KeyboardService.instance?.onVoiceKey() == true) {
            ended = true
            finish()
            return
        }
        prefs = Prefs(this)
        hebrew = when (prefs.voiceLanguage) { 1 -> true; 2 -> false; else -> prefs.noteHebrew }
        Style.load(prefs.sp, Style.isNight(this))
        buildCard()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
        else { askingForMic = true; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
    }

    /** The button was pressed again while the card is open: keep the note. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!askingForMic) end(save = true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        askingForMic = false
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) { if (!ended) listen() }
        else {
            toast("Allow the microphone to take voice notes")
            end(save = false)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!askingForMic) end(save = true) // went elsewhere or locked the phone: keep what was said
    }

    override fun onDestroy() {
        handler.removeCallbacks(quiet)
        voice?.destroy()
        super.onDestroy()
    }

    // Handled before any view sees them, so a focused note text can't take Enter or Space.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val first = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_ENTER -> { if (first && !askingForMic) end(save = true); return true }
            KeyEvent.KEYCODE_SPACE -> { if (first) switchLanguage(); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    // ================================================================ listening

    private fun listen() {
        val v = voice ?: VoiceInput(this, this).also { voice = it }
        if (!v.isAvailable()) {
            toast("No speech service found. Install or update the Google app")
            end(save = false)
            return
        }
        waitForQuiet()
        v.start(if (hebrew) "he-IL" else "en-US", continuous = true)
    }

    private fun waitForQuiet() {
        handler.removeCallbacks(quiet)
        handler.postDelayed(quiet, QUIET_MS)
    }

    private fun switchLanguage() {
        if (ended || askingForMic) return
        keepPartial()
        hebrew = !hebrew
        prefs.noteHebrew = hebrew
        languageChip.text = languageName()
        listen()
    }

    private fun keepPartial() { finalText = VoiceKey.join(finalText, shape(partial)); partial = "" }

    private fun shape(s: String) = if (prefs.spokenPunctuation) VoiceInput.punctuate(s) else s

    override fun onPartial(text: String) { partial = text; waitForQuiet(); show() }

    override fun onFinal(text: String) { partial = text; keepPartial(); waitForQuiet(); show() }

    override fun onLevel(level: Float) { this.level.progress = (level * 100).toInt() }

    override fun onListening(listening: Boolean) {
        title.text = if (listening) "Listening…" else "Stopped"
        if (!listening) { level.progress = 0; handler.removeCallbacks(quiet) }
    }

    override fun onProblem(message: String) {
        toast(message)
        if (finalText.isEmpty() && partial.isEmpty()) end(save = false)
    }

    private fun end(save: Boolean) {
        if (ended) return
        ended = true
        voice?.cancel(notify = false)
        if (save) {
            keepPartial()
            val note = finalText.trim()
            when {
                note.isEmpty() -> toast("Nothing heard, no note saved")
                NoteStore(this).add(note) -> toast("Voice note saved")
                else -> { // don't lose the words: leave the card up so they can still be copied
                    ended = false
                    show()
                    title.text = "Couldn't save"
                    toast("Couldn't save the note. Hold the text to copy it")
                    return
                }
            }
        }
        finish()
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()

    // ================================================================ the card

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun languageName() = if (hebrew) "עברית" else "English"

    private fun show() {
        body.text = VoiceKey.join(finalText, shape(partial))
        bodyScroll.post { bodyScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply { text = s; Style.styleText(this, sp, color, bold) }

    private fun button(s: String, color: Int, fill: Int, click: () -> Unit) = text(s, 15f, color, bold = true).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(18).toFloat() }
        setPadding(dp(16), dp(9), dp(16), dp(9))
        isFocusable = false // Enter and Space belong to the card, not to a focused button
        setOnClickListener { click() }
    }

    private fun buildCard() {
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        title = text("Voice note", 16f, Style.fg, bold = true)
        languageChip = button(languageName(), Style.fg, Style.bgActive) { switchLanguage() }
        level = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Style.accent)
        }
        body = text("", 18f, Style.fg).apply {
            hint = "Say your note"
            setHintTextColor(Style.muted)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setTextIsSelectable(true)
        }
        bodyScroll = ScrollView(this).apply { isFocusable = false; addView(body) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(Style.bg); cornerRadius = dp(18).toFloat() }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true // taps on the card don't fall through
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(0, wrap, 1f))
                addView(languageChip)
            })
            addView(level, LinearLayout.LayoutParams(fill, dp(12)))
            addView(bodyScroll, LinearLayout.LayoutParams(fill, dp(130)))
            addView(LinearLayout(context).apply {
                gravity = Gravity.END
                setPadding(0, dp(10), 0, 0)
                addView(button("Discard", Style.fg, Style.bgActive) { end(save = false) })
                addView(button("Save", Color.WHITE, Style.accent) { end(save = true) },
                    LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(8) })
            })
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(card, LinearLayout.LayoutParams(fill, wrap))
        })
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.45f)
    }

    private companion object {
        /** Save and close after this long without a word, so a forgotten card doesn't keep the mic on. */
        const val QUIET_MS = 30_000L
    }
}
