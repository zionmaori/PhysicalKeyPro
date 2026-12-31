package com.zion.physicalkeypro

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Toast

/**
 * PhysicalKeyPro: a Hebrew/English keyboard for phones with real keys (Unihertz Titan 2 Elite).
 *
 * Keys
 *  • Hold Space: Hebrew ⇄ English (badge + buzz).  Shift/Alt: hold, tap = one-shot, double tap = lock.
 *  • Hold a letter: Hebrew → ת ף ץ ״ or the Alt symbol; English → capital.
 *  • Sym: Hebrew tap = ת, hold = bar + symbol sheets; English tap = symbol sheets. Sym again = next page.
 *  • Alt+Space = emoji.  Alt+Enter = voice typing.  Side button = voice key (VoiceKey.kt).
 *  • Flick up on the keys: finish the word, or add the predicted next one (FlickUp.kt).
 * Screen
 *  • Nothing on screen while typing. The bar ([emoji] [mic] [suggestions] [#?]) shows while a panel
 *    or voice typing is open, or always if "Always show bar" is on (never on the home screen).
 * Safety
 *  • Every entry point is wrapped: an error never crashes the keyboard (a crash makes Android
 *    switch to Kika). When the system closes the keyboard, a check runs a few seconds later.
 */
class KeyboardService : InputMethodService(), VoiceInput.Listener {

    private enum class Mod { OFF, ONE_SHOT, LOCK }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var voice: VoiceInput

    // Editor state
    private var hebrew = true
    private var textField = false
    private var suggestionsOn = false
    private var capsAllowed = false   // also: autocorrect allowed (not email, URL or password)
    private var typedHere = false     // started typing in this text box (shows the bar in "while typing" mode)
    private var onHomeScreen = false

    /** A text box is selected right now (Type anywhere checks this before stepping in). */
    @Volatile var inTextBox = false
        private set(v) {
            if (field && !v) leftTextBoxAt = SystemClock.uptimeMillis()
            field = v
        }
    // For the voice key: opening it can briefly take the text box away, so remember when things changed.
    private var leftTextBoxAt = 0L
    private var inputStartedAt = 0L
    private var voiceStoppedAt = 0L
    /** App the text box belongs to (for language per app). */
    private var fieldPackage: String? = null

    // Long-press
    private var pressedKey = -1
    private var longFired = false
    private var pendingLong: Runnable? = null

    // Sticky modifiers
    private var shift = Mod.OFF
    private var alt = Mod.OFF
    private var shiftHeld = false
    private var altHeld = false
    private var modUsedWhileHeld = false
    private val swallowedUps = HashSet<Int>()

    // Suggestions
    private var currentWord = ""
    private var shownSuggestions: List<String> = emptyList()
    private var autoPickArmed = false
    private var lastAuto: Pair<String, String>? = null // (typed, inserted) for Delete-to-undo
    @Volatile private var heWords: WordList? = null
    @Volatile private var enWords: WordList? = null
    @Volatile private var heNext: NextWords? = null
    @Volatile private var enNext: NextWords? = null
    @Volatile private var emojiIndex: EmojiIndex? = null
    private lateinit var myWords: PersonalWords
    private lateinit var myPairs: PersonalPairs
    private lateinit var clipStore: ClipboardStore
    private var lastFlick = false // the last automatic change was a flick up (Delete undoes it, without learning)
    private var lastRescue = false // the last automatic change was a language rescue (Delete switches back)
    private var predicting = false // the bar shows next-word predictions
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { safely { onClipChanged() } }

    // Flick up on the keys
    private val flick = FlickUp()

    // Views
    private var root: View? = null
    private var bar: KeyBar? = null
    private var panel: PickerPanel? = null
    private var panelOpen = false
    private var openOnSymbols = -1 // page to open on; -1 = emoji
    private var builtStyleVersion = -1

    // Voice
    private var voiceOn = false
    private var voiceBase = "" // text committed before this utterance, to add a space between utterances

    // ================================================================ lifecycle

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        hebrew = prefs.hebrew
        voice = VoiceInput(this, this)
        myWords = PersonalWords(this)
        myPairs = PersonalPairs(this)
        clipStore = ClipboardStore(this)
        Thread {
            fun lines(name: String) = assets.open(name).bufferedReader().readLines()
            try {
                heWords = WordList(lines("words_he.txt"), WordList.HEBREW_LETTERS)
                enWords = WordList(lines("words_en.txt"), WordList.ENGLISH_LETTERS)
                // Words you kept in older versions move into My words.
                prefs.legacyUserWords().forEach { myWords.keep(it) }
                prefs.clearLegacyUserWords()
                handler.post { safely { applyPersonal() } }
                heNext = NextWords(lines("next_he.txt"), lines("next_he_everyday.txt"))
                enNext = NextWords(lines("next_en.txt"), lines("next_en_everyday.txt"))
                emojiIndex = EmojiIndex(lines("emoji_keywords.txt"))
            } catch (t: Throwable) { log(t) }
        }.start()
        safely { getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener) }
        safely { window?.window?.let { w -> w.callback?.let { w.callback = KeysTouchCallback(it, ::onKeysTouch) } } }
    }

    /** Push My words into the dictionaries so they're suggested and never "corrected". */
    private fun applyPersonal() {
        val learned = myWords.learned()
        heWords?.setPersonal(learned.filterKeys { w -> w.any { KeyMaps.isHebrew(it) } })
        enWords?.setPersonal(learned.filterKeys { w -> w.none { KeyMaps.isHebrew(it) } })
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        // The system is closing the keyboard: maybe the phone is switching to another one.
        // Look again in a few seconds, log what took over, and switch back if allowed.
        safely { voice.destroy() }
        safely { myPairs.flush() }
        safely { getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener) }
        safely { KeepSelected.checkSoon(this, "While in use") }
        super.onDestroy()
    }

    override fun onCreateInputView(): View = try { buildViews() } catch (t: Throwable) {
        log(t); View(this) // never crash here: an empty view is better than losing the keyboard
    }

    private fun buildViews(): View {
        Style.load(prefs.sp, Style.isNight(this))
        builtStyleVersion = prefs.sp.getInt(Style.K_VERSION, 0)
        val p = PickerPanel(this, prefs::recents,
            recentSymbols = prefs::recentSymbols,
            clipEnabled = { prefs.clipboardHistory },
            clips = { if (prefs.clipboardHistory) clipStore.all() else emptyList() },
            searchEmoji = { q -> emojiIndex?.search(q) ?: emptyList() },
            onEmoji = ::commitEmoji,
            onSymbol = { commitSymbol(it) },
            onPaste = { commit(it); safely { refreshPreview() } },
            onPinClip = { clipStore.togglePin(it) },
            onDeleteClip = { clipStore.remove(it) },
            onBackspace = { sendDownUpKeyEvents(KEYCODE_DEL) }, // the editor deletes a whole emoji
            onClose = { closePanel() },
            onSend = { safely { sendFromPanel() } })
        val b = KeyBar(this, onEmoji = ::toggleEmoji, onMic = ::toggleVoice, onPick = ::pickSuggestion, onSymbols = ::toggleSymbols)
        panel = p
        bar = b
        b.setLanguage(hebrew)
        b.showVoice(voiceOn, voiceLabel())
        applyPanelMode(p)
        showPanelView(panelOpen)
        return LinearLayout(this).apply {
            root = this
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Style.bg)
            visibility = if (barVisible()) View.VISIBLE else View.GONE
            addView(p)
            addView(b)
            // Android draws Back / switch-keyboard buttons over the bottom edge: sit above them.
            setOnApplyWindowInsetsListener { v, insets ->
                val bottom = maxOf(insets.getInsets(WindowInsets.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsets.Type.tappableElement()).bottom)
                v.setPadding(0, 0, 0, bottom)
                insets
            }
        }
    }

    override fun onEvaluateFullscreenMode() = false

    /**
     * Tell the app exactly how much of the screen the keyboard covers, so it moves its text box
     * above the bar instead of hiding it underneath. Computed from where the bar really is now.
     */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val r = root ?: return
        val windowHeight = window?.window?.decorView?.height ?: return
        if (r.visibility == View.VISIBLE && r.height > 0) {
            val loc = IntArray(2)
            r.getLocationInWindow(loc)
            outInsets.contentTopInsets = loc[1]
            outInsets.visibleTopInsets = loc[1]
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT
        } else {
            // Nothing on screen: the app keeps the whole screen and gets every touch.
            outInsets.contentTopInsets = windowHeight
            outInsets.visibleTopInsets = windowHeight
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT
        }
    }

    /** Re-measure after the bar or a panel shows, hides or changes size, so the app re-flows. */
    private fun relayout() {
        root?.let { v -> v.requestLayout(); v.post { v.requestLayout() } }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return barVisible()
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean) = barVisible()

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        safely {
            onHomeScreen = attribute?.packageName != null && attribute.packageName == homePackage()
            val type = attribute?.inputType ?: InputType.TYPE_NULL
            textField = (type and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
            val variation = type and InputType.TYPE_MASK_VARIATION
            val password = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            val technical = password || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || variation == InputType.TYPE_TEXT_VARIATION_URI
            suggestionsOn = textField && !password
            capsAllowed = textField && !technical
            if (!restarting) { shift = Mod.OFF; alt = Mod.OFF; typedHere = false; fieldHadText = false }
            if (!restarting) applyPersonal() // picks up changes made in Settings ▸ My words
            fieldPackage = attribute?.packageName
            inTextBox = textField
            flick.reset()
            inputStartedAt = SystemClock.uptimeMillis()
            if (!restarting && textField) pickLanguageForApp(technical)
            currentWord = ""
            handler.post {
                safely {
                    // Colors/font changed in settings since the views were built? Rebuild them.
                    if (bar != null && prefs.sp.getInt(Style.K_VERSION, 0) != builtStyleVersion) setInputView(buildViews())
                    bar?.setSuggestions(emptyList())
                    updateInputViewShown()
                    if (barVisible()) requestShowSelf(0) else requestHideSelf(0)
                    if (textField) typePendingLetter()
                }
            }
        }
    }

    /**
     * Type anywhere: the letter you pressed before any text box was selected selected this one.
     * Type it now, exactly as if it had been pressed here (right language, Shift and all).
     */
    private fun typePendingLetter() {
        val p = TypeAnywhere.takePending() ?: return
        val now = android.os.SystemClock.uptimeMillis()
        handleKeyDown(p.keyCode, KeyEvent(now, now, KeyEvent.ACTION_DOWN, p.keyCode, 0, p.meta))
        handleKeyUp(p.keyCode, KeyEvent(now, now, KeyEvent.ACTION_UP, p.keyCode, 0, p.meta))
    }

    // Some launchers force the keyboard window open; hide it again when the bar isn't wanted.
    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        safely { enforceVisibility() }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        safely { enforceVisibility() }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        inTextBox = false
        safely {
            cancelLong()
            if (voiceOn) stopVoice()
            currentWord = ""
            if (panelOpen) closePanel()
        }
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (!voiceOn) safely { refreshWord(newSelStart == newSelEnd) }
        if (panelOpen) safely { refreshPreview() }
        safely { closeBarAfterSend() }
    }

    private var fieldHadText = false

    /** The text box just emptied (message sent, e.g. with the app's own send button): hide the bar. */
    private fun closeBarAfterSend() {
        val ic = currentInputConnection ?: return
        val empty = ic.getTextBeforeCursor(1, 0).isNullOrEmpty() && ic.getTextAfterCursor(1, 0).isNullOrEmpty()
        if (empty && fieldHadText && typedHere && !panelOpen && !voiceOn) {
            typedHere = false
            clearTypingLine()
            hideBarIfUnneeded()
        }
        fieldHadText = !empty
    }

    /** Message sent: wipe the panel's preview so it starts empty next time. */
    private fun clearTypingLine() {
        panel?.setPreview("", "")
    }

    private var panelSawText = false

    /** Mirror the text around the cursor into the panel's preview line. */
    private fun refreshPreview() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(60, 0) ?: ""
        val after = ic.getTextAfterCursor(20, 0) ?: ""
        // The text box just went from something to empty: the message was sent (maybe with the
        // app's own send button), so close the panel.
        val empty = before.isEmpty() && after.isEmpty()
        if (empty && panelSawText) { panelSawText = false; closePanel(); return }
        panelSawText = !empty
        // Keep it on one line: show only what follows the last line break before the cursor.
        val b = before.toString().substringAfterLast('\n')
        val a = after.toString().substringBefore('\n')
        panel?.setPreview(b, a)
    }

    // ================================================================ visibility

    /** The bar shows while a panel or voice is open, or always if set (never on the home screen). */
    private fun barVisible(): Boolean {
        if (!textField) return false
        if (panelOpen || voiceOn) return true
        if (onHomeScreen) return false
        return when (prefs.barMode) {
            Prefs.BAR_ALWAYS -> true
            Prefs.BAR_WHILE_TYPING -> typedHere
            else -> false
        }
    }

    private fun enforceVisibility() {
        if (barVisible()) { root?.visibility = View.VISIBLE; relayout(); return }
        root?.visibility = View.GONE
        handler.post { if (!barVisible()) requestHideSelf(0) }
    }

    private fun showBar() {
        root?.visibility = View.VISIBLE
        updateInputViewShown()
        requestShowSelf(0)
        relayout()
    }

    private fun hideBarIfUnneeded() {
        if (barVisible()) return
        root?.visibility = View.GONE
        updateInputViewShown()
        relayout()
        requestHideSelf(0) // keys keep working while the window is hidden
        // Some apps keep the keyboard window open anyway: if it's still up shortly after, force it down.
        handler.postDelayed({ safely { if (!barVisible() && isInputViewShown) hideWindow() } }, 150)
    }

    private fun homePackage(): String? = try {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    } catch (t: Throwable) { null }

    // ================================================================ keys

    // Keyboard swipe test: log what reaches the keyboard while the test screen is open.
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        return onKeysTouch(event) || super.onGenericMotionEvent(event)
    }

    /** A touch on the keys (not a press). Returns true if it was handled here, false to pass it on. */
    private fun onKeysTouch(event: MotionEvent): Boolean {
        try {
            if (!KeysTouchpad.sent(event)) return false
            if (TouchLog.running) TouchLog.add("keyboard", TouchLog.motion(event))
            if (!prefs.flickUp || !textField || panelOpen || voiceOn) { flick.reject(); return false }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> flick.down(event.rawX, event.rawY, event.eventTime)
                MotionEvent.ACTION_POINTER_DOWN -> flick.reject()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val cut = event.actionMasked == MotionEvent.ACTION_CANCEL
                    if (flick.up(event.rawX, event.rawY, event.eventTime, cut)) {
                        val (left, right) = KeysTouchpad.edges(event)
                        onFlickUp(flick.x, left, right)
                    }
                }
            }
            return true // so a swipe on the keys never presses a button on the bar
        } catch (t: Throwable) { log(t); return false }
    }

    /**
     * Flick up: finish the word being typed, or add a predicted next word: the left, middle or right one on the bar,
     * by where on the keys the flick started. Delete right after undoes it.
     */
    private fun onFlickUp(startX: Float, left: Float, right: Float) {
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) return
        refreshWord(true) // the last key may not have been read back yet
        val typed = currentWord
        if (typed.isNotEmpty() && !prefs.suggestions(typed.any { KeyMaps.isHebrew(it) })) return // nothing was shown
        val slot = FlickUp.slot(startX, left, right, shownSuggestions.size)
        val word = shownSuggestions.getOrNull(slot)
        if (TouchLog.running) TouchLog.add("keyboard", "FLICK UP: " + if (word == null) "no suggestion" else "took suggestion ${slot + 1} (started at x=%.0f of %.0f-%.0f)".format(startX, left, right))
        if (word == null) return
        pickSuggestion(word)
        lastAuto = typed to "$word "
        lastRescue = false
        lastFlick = true
        buzz()
    }

    override fun onTrackballEvent(event: MotionEvent): Boolean {
        if (TouchLog.running) TouchLog.add("keyboard", "trackball " + TouchLog.motion(event))
        return super.onTrackballEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        try {
            if (TouchLog.running) TouchLog.add("keyboard", TouchLog.key(event))
            if (keyCode != KEY_SWIPE) flick.keyDown(keyCode, event.eventTime)
            handleKeyDown(keyCode, event) } catch (t: Throwable) { log(t); super.onKeyDown(keyCode, event) }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        try {
            if (TouchLog.running) TouchLog.add("keyboard", TouchLog.key(event))
            flick.keyUp(keyCode)
            handleKeyUp(keyCode, event) } catch (t: Throwable) { log(t); cancelLong(); super.onKeyUp(keyCode, event) }

    private fun handleKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KEYCODE_BACK && (panelOpen || voiceOn)) return true
        if (keyCode == KEY_SWIPE && textField && onSwipe(event)) { swallowedUps.add(keyCode); return true }
        if (!textField || event.isCtrlPressed || event.isMetaPressed) return super.onKeyDown(keyCode, event)

        // Alt+Enter: voice typing on/off
        if (keyCode == KEYCODE_ENTER && altActive(event)) {
            if (event.repeatCount == 0) { modUsedWhileHeld = true; consumeOneShots(); toggleVoice() }
            swallowedUps.add(keyCode)
            return true
        }
        // Emoji tab open: typing searches emoji (Hebrew or English). Enter picks the top match.
        val search = panel?.takeIf { panelOpen && it.isEmojiMode }
        if (search != null && !event.isAltPressed && alt == Mod.OFF) {
            when {
                keyCode == KEYCODE_ENTER && search.hasQuery -> {
                    if (event.repeatCount == 0) search.firstResult()?.let { commitEmoji(it); search.notePicked() }
                    search.clearSearch(); swallowedUps.add(keyCode); return true
                }
                keyCode == KEYCODE_DEL && search.hasQuery -> {
                    search.backspaceSearch(); swallowedUps.add(keyCode); return true
                }
                keyCode == KEYCODE_SPACE && search.hasQuery -> {
                    if (event.repeatCount == 0) search.typeSearch(' ')
                    swallowedUps.add(keyCode); return true
                }
                else -> {
                    val c = if (keyCode in KEYCODE_A..KEYCODE_Z) primaryChar(keyCode, event) else null
                    if (c != null && c.isLetter()) {
                        if (!search.lettersSearch) {
                            // You picked an emoji and went on typing: the letter is for your message.
                            closePanel() // then fall through and type it normally
                        } else {
                            if (event.repeatCount == 0) { search.typeSearch(c.lowercaseChar()); consumeOneShots(); modUsedWhileHeld = true }
                            swallowedUps.add(keyCode); return true
                        }
                    }
                }
            }
        }

        // Enter: close the panel and the bar, then let Enter reach the app (send / new line).
        // The bar comes back with the next letter you type.
        if (keyCode == KEYCODE_ENTER || keyCode == KEYCODE_NUMPAD_ENTER) {
            if (panelOpen) closePanel()
            typedHere = false
            clearTypingLine()
            handler.post { safely { hideBarIfUnneeded() } }
        }

        // Any other key while listening: stop and keep what was heard, then handle the key normally.
        if (voiceOn && !isModifier(keyCode)) stopVoice()

        // Delete right after an auto-complete puts back what you typed.
        val undo = lastAuto
        if (keyCode != KEYCODE_SPACE) lastAuto = null
        if (keyCode == KEYCODE_DEL && undo != null && event.repeatCount == 0) {
            currentInputConnection?.apply {
                beginBatchEdit(); deleteSurroundingText(undo.second.length, 0); commitText(undo.first, 1); endBatchEdit()
            }
            if (lastFlick) lastFlick = false
            else if (lastRescue) { setLanguage(!hebrew, announce = true); lastRescue = false }
            else { myWords.keep(undo.first.lowercase()); applyPersonal() } // you meant it: don't correct it again
            swallowedUps.add(keyCode)
            return true
        }

        when (keyCode) {
            KEYCODE_SHIFT_LEFT, KEYCODE_SHIFT_RIGHT -> {
                if (event.repeatCount == 0) { shiftHeld = true; modUsedWhileHeld = false }
                return true
            }
            KEYCODE_ALT_LEFT, KEYCODE_ALT_RIGHT -> {
                if (event.repeatCount == 0) { altHeld = true; modUsedWhileHeld = false }
                return true
            }
            KEYCODE_SYM -> {
                if (event.repeatCount > 0) return true
                val sheetOpen = panelOpen && (panel?.symbolPage ?: -1) >= 0
                if (hebrew && !sheetOpen) startLong(keyCode) { buzz(); openPanel(0) } // tap = ת (like Kika)
                else cycleSymbols()
                return true
            }
            KEYCODE_SPACE -> {
                if (event.repeatCount > 0) return true
                if (altActive(event)) { modUsedWhileHeld = true; consumeOneShots(); toggleEmoji(); swallowedUps.add(keyCode); return true }
                if ((event.isShiftPressed || shiftHeld) && predicting && shownSuggestions.isNotEmpty()) {
                    modUsedWhileHeld = true; consumeOneShots()
                    pickSuggestion(shownSuggestions[0]) // Shift+Space: take the next-word prediction
                    swallowedUps.add(keyCode); return true
                }
                startLong(keyCode) { toggleLanguage() }
                return true
            }
        }

        // Symbol sheet open: a letter key types the symbol shown on it, then the sheet closes.
        val page = if (panelOpen) panel?.symbolPage ?: -1 else -1
        if (page >= 0 && keyCode in KEYCODE_A..KEYCODE_Z) {
            if (event.repeatCount == 0) {
                Symbols.forKey(page, 'a' + (keyCode - KEYCODE_A))?.let { commit(it); prefs.addRecentSymbol(it) }
                swallowedUps.add(keyCode)
                closePanel()
            }
            return true
        }

        val primary = primaryChar(keyCode, event) ?: run {
            if (keyCode == KEYCODE_ENTER) { revertGershayim(); fixFinalLetter() } // ם at the end of a line too
            return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount > 0) return true // no auto-repeat on letters; long-press handles it
        modUsedWhileHeld = true

        val mark = hebrewMark(primary)
        if (mark == null && !primary.isLetter() && primary != '\'') { revertGershayim(); fixFinalLetter() }
        commit((mark ?: primary).toString())
        val usedAlt = altActive(event)
        consumeOneShots()

        val alternate = if (usedAlt) null else longChar(keyCode, primary)
        if (alternate != null) {
            startLong(keyCode) {
                buzz()
                currentInputConnection?.apply { deleteSurroundingText(1, 0); commitText(alternate.toString(), 1) }
            }
        }
        return true
    }

    private fun handleKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KEYCODE_BACK && (panelOpen || voiceOn)) {
            if (voiceOn) stopVoice() else closePanel()
            return true
        }
        if (swallowedUps.remove(keyCode)) return true
        if (!textField) return super.onKeyUp(keyCode, event)

        when (keyCode) {
            KEYCODE_SHIFT_LEFT, KEYCODE_SHIFT_RIGHT -> {
                shiftHeld = false
                if (!modUsedWhileHeld) shift = next(shift)
                return true
            }
            KEYCODE_ALT_LEFT, KEYCODE_ALT_RIGHT -> {
                altHeld = false
                if (!modUsedWhileHeld) alt = next(alt)
                return true
            }
            KEYCODE_SYM -> {
                val wasOurs = pressedKey == KEYCODE_SYM
                val wasLong = wasOurs && longFired
                cancelLong()
                if (wasOurs && !wasLong) commit(KeyMaps.SYM_TAP_HEBREW.toString())
                return true
            }
            KEYCODE_SPACE -> {
                val wasOurs = pressedKey == KEYCODE_SPACE
                val wasLong = wasOurs && longFired
                cancelLong()
                if (wasOurs && !wasLong) typeSpace()
                return true
            }
        }
        if (keyCode == pressedKey) { cancelLong(); return true }
        return super.onKeyUp(keyCode, event)
    }

    private fun typeSpace() {
        val typed = currentWord
        val prev = previousWord(typed.length)

        // 1. Typed in the wrong language? ("akuo" → שלום) Swap the word and switch language.
        val rescued = if (typed.isNotEmpty()) rescue(typed) else null
        if (rescued != null) {
            currentInputConnection?.apply {
                beginBatchEdit(); deleteSurroundingText(typed.length, 0); commitText("$rescued ", 1); endBatchEdit()
            }
            lastAuto = typed to "$rescued "
            lastRescue = true
            lastFlick = false
            setLanguage(rescued.any { KeyMaps.isHebrew(it) }, announce = true)
            wordFinished(prev, rescued)
            return
        }

        // 2. Autocorrect / complete.
        revertGershayim()
        if (autoPickArmed && shownSuggestions.isNotEmpty()) {
            val chosen = shownSuggestions[0]
            pickSuggestion(chosen) // replaces the word, adds the space, learns
            lastAuto = typed to "$chosen "
            lastRescue = false
            lastFlick = false
            return
        }

        // 3. Plain space.
        fixFinalLetter()
        val word = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString()?.takeLastWhile(::isWordChar) ?: ""
        commit(" ")
        if (word.isNotEmpty()) wordFinished(prev, word)
    }

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '״' || c == '׳'

    /** The word before the current one, if only spaces separate them (not across . ! ? or new lines). */
    private fun previousWord(skip: Int): String? {
        val before = currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() ?: return null
        if (before.length < skip) return null
        val rest = before.substring(0, before.length - skip)
        if (rest.isEmpty() || rest.last() != ' ') return null
        val t = rest.trimEnd(' ')
        if (t.isEmpty() || !isWordChar(t.last())) return null
        return t.takeLastWhile(::isWordChar)
    }

    /** A word was finished: remember it (My words) and the pair it makes with the word before. */
    private fun wordFinished(prev: String?, word: String) {
        val w = word.lowercase()
        if (w.isEmpty() || !capsAllowed || !suggestionsOn) return // never learn from passwords, emails or links
        val isHe = w.any { KeyMaps.isHebrew(it) }
        if (!onHomeScreen && w.any { it.isLetter() }) fieldPackage?.let { prefs.noteAppWord(it, isHe) } // language per app
        val dict = if (isHe) heWords else enWords
        dict?.learn(w)
        if (!prefs.learnWords) return
        if (dict != null && w.length >= 2 && !isKnown(w, dict, isHe) && w.all(::isWordChar)) {
            if (myWords.noteUse(w)) applyPersonal()
        }
        if (!prev.isNullOrEmpty()) myPairs.note(prev.lowercase(), w)
    }

    /** The same keys in the other language make a real word, and what you typed isn't one: that word. */
    private fun rescue(typed: String): String? {
        if (!prefs.wrongKeyboardRescue || !capsAllowed || typed.length < 2) return null
        val he = heWords ?: return null
        val en = enWords ?: return null
        val lower = typed.lowercase()
        return if (lower.any { KeyMaps.isHebrew(it) }) {
            if (isKnown(lower, he, true)) return null
            val e = KeyMaps.hebrewToEnglish(lower) ?: return null
            if (e.length >= 3 && en.contains(e)) e else null
        } else {
            if (lower.any { it !in 'a'..'z' } || isKnown(lower, en, false)) return null
            val h = KeyMaps.englishToHebrew(lower) ?: return null
            if (isKnown(h, he, true)) h else null
        }
    }

    /** Hebrew ׳ and ״: an apostrophe or quote right after a Hebrew letter (צ'יפס, צה"ל). */
    private fun hebrewMark(c: Char): Char? {
        if (!prefs.hebrewMarks || (c != '\'' && c != '"')) return null
        val last = currentInputConnection?.getTextBeforeCursor(1, 0)?.lastOrNull() ?: return null
        if (last !in '\u05d0'..'\u05ea') return null
        return if (c == '\'') '׳' else '״'
    }

    /** "שלום״ " was a closing quote after all, not צה״ל: turn ״ back into " (and fix the final letter). */
    private fun revertGershayim() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: return
        if (before.length < 2 || before[1] != '״' || before[0] !in '\u05d0'..'\u05ea') return
        val letter = if (prefs.smart(true)) KeyMaps.FINALS[before[0]] ?: before[0] else before[0]
        ic.beginBatchEdit(); ic.deleteSurroundingText(2, 0); ic.commitText("$letter\"", 1); ic.endBatchEdit()
    }

    private fun isModifier(k: Int) = k == KEYCODE_SHIFT_LEFT || k == KEYCODE_SHIFT_RIGHT || k == KEYCODE_ALT_LEFT || k == KEYCODE_ALT_RIGHT

    // ================================================================ characters

    private fun shiftActive(e: KeyEvent) = e.isShiftPressed || shiftHeld || shift != Mod.OFF
    private fun altActive(e: KeyEvent) = e.isAltPressed || altHeld || alt != Mod.OFF

    private fun primaryChar(keyCode: Int, e: KeyEvent): Char? {
        if (altActive(e)) return altChar(keyCode, e)
        val shifted = shiftActive(e)
        if (hebrew && !shifted) KeyMaps.HEBREW[keyCode]?.let { return it }
        // English, or Shift in Hebrew mode (Latin capitals, like a PC Hebrew layout)
        val c = e.keyCharacterMap.get(keyCode, if (shifted) META_SHIFT_ON else 0)
        if (c <= 0 || Character.isISOControl(c)) return null
        val ch = c.toChar()
        return if (!shifted && !hebrew && ch.isLetter() && shouldCapitalize()) ch.uppercaseChar() else ch
    }

    private fun altChar(keyCode: Int, e: KeyEvent): Char? {
        val c = e.keyCharacterMap.get(keyCode, META_ALT_ON)
        if (c > 0 && !Character.isISOControl(c) && !Character.isLetter(c)) return c.toChar()
        return KeyMaps.ALT_FALLBACK[keyCode]
    }

    private fun longChar(keyCode: Int, primary: Char): Char? {
        if (hebrew && KeyMaps.HEBREW[keyCode] == primary) return KeyMaps.HEBREW_LONG[keyCode] ?: KeyMaps.ALT_FALLBACK[keyCode]
        if (primary.isLetter()) return if (primary.isUpperCase()) primary.lowercaseChar() else primary.uppercaseChar()
        return null
    }

    /** English auto-capitalise: start of the field, or after . ! ? or a new line. */
    private fun shouldCapitalize(): Boolean {
        if (!capsAllowed || !prefs.smart(false)) return false
        val before = currentInputConnection?.getTextBeforeCursor(3, 0)?.toString() ?: return false
        if (before.isEmpty()) return true
        if (before.last() == '\n') return true
        return before.last() == ' ' && before.trimEnd().lastOrNull()?.let { it == '.' || it == '!' || it == '?' } == true
    }

    /** Hebrew smart finals: כ מ נ פ צ at the end of a word become ך ם ן ף ץ. */
    private fun fixFinalLetter() {
        if (!hebrew || !prefs.smart(true)) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: return
        if (before.length < 2 || !KeyMaps.isHebrew(before[0])) return
        val final = KeyMaps.FINALS[before[1]] ?: return
        ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText(final.toString(), 1); ic.endBatchEdit()
    }

    private fun next(m: Mod) = when (m) { Mod.OFF -> Mod.ONE_SHOT; Mod.ONE_SHOT -> Mod.LOCK; Mod.LOCK -> Mod.OFF }

    private fun consumeOneShots() {
        if (shift == Mod.ONE_SHOT) shift = Mod.OFF
        if (alt == Mod.ONE_SHOT) alt = Mod.OFF
    }

    // ================================================================ long-press + feedback

    private fun startLong(keyCode: Int, action: () -> Unit) {
        cancelLong()
        pressedKey = keyCode
        longFired = false
        val r = Runnable { longFired = true; safely(action) }
        pendingLong = r
        handler.postDelayed(r, prefs.longPressMs.toLong())
    }

    private fun cancelLong() {
        pendingLong?.let { handler.removeCallbacks(it) }
        pendingLong = null
        pressedKey = -1
    }

    private fun buzz() {
        if (!prefs.haptics) return
        safely { getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) }
    }

    private fun toggleLanguage() = setLanguage(!hebrew, announce = true)

    /**
     * Entering a text box: the home launcher (e.g. Niagara search) gets English; any other app
     * gets the language you type most in it. Emails, links and passwords always get English.
     * Switches quietly (just the badge), and only when the language actually changes.
     */
    private fun pickLanguageForApp(technical: Boolean) {
        val pkg = fieldPackage ?: return
        val want: Boolean? = when {
            technical -> false
            onHomeScreen && prefs.launcherEnglish -> false
            prefs.perAppLanguage -> prefs.appLanguage(pkg)
            else -> null
        }
        if (want != null && want != hebrew) setLanguage(want, announce = true, vibrate = false)
    }

    private fun setLanguage(toHebrew: Boolean, announce: Boolean, vibrate: Boolean = true) {
        if (hebrew == toHebrew) return
        hebrew = toHebrew
        prefs.hebrew = hebrew
        bar?.setLanguage(hebrew)
        if (!announce) return
        if (vibrate) buzz()
        if (prefs.languageBadge) Toast.makeText(this, if (hebrew) "עברית" else "English", Toast.LENGTH_SHORT).show()
    }

    // ================================================================ suggestions

    private fun commit(text: String) { currentInputConnection?.commitText(text, 1) }

    private var lastSwipe = 0L

    /**
     * Long sideways swipe across the keys. The Titan's touchpad sends key 404 for it (same code
     * for left and right). With a panel open it flips to the next page; otherwise it runs the
     * action chosen in Settings. Returns false to let the key through (action off).
     */
    private fun onSwipe(event: KeyEvent): Boolean {
        if (event.repeatCount > 0) return true
        if (event.eventTime - lastSwipe < 350) return true // one swipe, one action
        lastSwipe = event.eventTime
        if (panelOpen) { panel?.nextTab(); return true }
        when (prefs.swipeAction) {
            Prefs.SWIPE_LANGUAGE -> { toggleLanguage(); return true } // already buzzes and shows the badge
            Prefs.SWIPE_SUGGESTION -> {
                if (shownSuggestions.isEmpty()) return true
                pickSuggestion(shownSuggestions[0])
            }
            Prefs.SWIPE_DELETE_WORD -> deleteLastWord()
            else -> return false
        }
        buzz()
        return true
    }

    /** Deletes the word left of the cursor, with the spaces after it. */
    private fun deleteLastWord() {
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        val trimmed = before.trimEnd()
        val word = trimmed.takeLastWhile { !it.isWhitespace() }
        val n = before.length - trimmed.length + word.length
        if (n > 0) ic.deleteSurroundingText(n, 0)
        safely { refreshWord(true) }
    }

    private fun wordsFor(word: String): WordList? = if (word.any { KeyMaps.isHebrew(it) }) heWords else enWords

    /** Reads the word left of the cursor from the editor, so cursor moves and deletes just work. */
    private fun refreshWord(collapsed: Boolean) {
        shownSuggestions = emptyList()
        autoPickArmed = false
        predicting = false
        if (!suggestionsOn || !collapsed) { currentWord = ""; bar?.setSuggestions(emptyList()); return }
        val before = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString() ?: ""
        currentWord = before.takeLastWhile(::isWordChar)
        val isHe = currentWord.any { KeyMaps.isHebrew(it) }
        predicting = false
        if (currentWord.isEmpty()) { showPredictions(); return }
        val showList = prefs.suggestions(isHe)
        // First word typed in this box: bring up the bar (in "while typing" mode).
        if (!typedHere && showList) { typedHere = true; if (barVisible()) showBar() }
        val dict = wordsFor(currentWord) ?: run { bar?.setSuggestions(emptyList()); return }
        val lower = currentWord.lowercase()
        val capital = currentWord.first().isUpperCase()

        // What Space will do: fix a typo or finish the word. Never for real words, words you kept,
        // Hebrew words with a prefix (ובבית), capitalised names, or emails/links/passwords.
        val pick = if (prefs.autocorrect(isHe) && capsAllowed && !capital && !isKnown(lower, dict, isHe)) dict.autoPick(lower) else null
        val list = (listOfNotNull(pick) + dict.suggest(lower)).distinct().take(3)
        val shaped = if (capital) list.map { w -> w.replaceFirstChar { it.uppercaseChar() } } else list
        shownSuggestions = shaped
        autoPickArmed = pick != null
        bar?.setSuggestions(if (showList) shaped else emptyList(), autoPickArmed)
    }

    /** Nothing typed yet after a space: suggest the next word from the word before it. */
    private fun showPredictions() {
        val prev = previousWord(0)
        if (prev == null || !prefs.nextWord) { bar?.setSuggestions(emptyList()); return }
        val isHe = prev.any { KeyMaps.isHebrew(it) }
        val p = prev.lowercase()
        val preds = if (prefs.suggestions(isHe)) (if (isHe) heNext else enNext)?.predict(p, myPairs.after(p)) ?: emptyList() else emptyList()
        predicting = preds.isNotEmpty()
        shownSuggestions = preds
        bar?.setSuggestions(preds, false)
    }

    /** Real word, a word you kept, or (Hebrew) a real word behind prefixes like ו ה ב כ ל מ ש. */
    private fun isKnown(word: String, dict: WordList, isHe: Boolean): Boolean {
        fun ok(w: String): Boolean {
            if (dict.contains(w)) return true // includes My words
            // Last letter typed in its regular form; smart finals will fix it (שלומ → שלום).
            val f = KeyMaps.FINALS[w.lastOrNull() ?: return false] ?: return false
            return dict.contains(w.dropLast(1) + f)
        }
        if (ok(word)) return true
        if (!isHe) return false
        var w = word
        repeat(3) {
            if (w.length > 2 && w[0] in WordList.HEBREW_PREFIXES) { w = w.substring(1); if (ok(w)) return true }
        }
        return false
    }

    private fun pickSuggestion(word: String) {
        val ic = currentInputConnection ?: return
        val typedLen = currentWord.length
        val prev = previousWord(typedLen)
        ic.beginBatchEdit()
        ic.deleteSurroundingText(typedLen, 0)
        ic.commitText("$word ", 1)
        ic.endBatchEdit()
        wordFinished(prev, word)
    }

    // ================================================================ clipboard

    /** Something was copied anywhere on the phone: add it to the history (never sensitive copies). */
    private fun onClipChanged() {
        if (!prefs.clipboardHistory) return
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip ?: return
        if (clip.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        val text = clip.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        if (text.isBlank() || text.length > 5000) return
        clipStore.add(text)
        panel?.refreshClipboard()
    }

    // ================================================================ panels

    private fun toggleEmoji() { if (panelOpen && (panel?.symbolPage ?: -1) < 0) closePanel() else openPanel(-1) }

    private fun toggleSymbols() { if (panelOpen && (panel?.symbolPage ?: -1) >= 0) closePanel() else openPanel(0) }

    /** Sym key: symbols page 1 → page 2 → close. */
    private fun cycleSymbols() {
        val page = if (panelOpen) panel?.symbolPage ?: -1 else -1
        when {
            page < 0 -> openPanel(0)
            page + 1 < Symbols.PAGES.size -> openPanel(page + 1)
            else -> closePanel()
        }
    }

    private fun openPanel(symbolPage: Int) {
        if (voiceOn) stopVoice()
        openOnSymbols = symbolPage
        panel?.let { applyPanelMode(it) } // built lazily on first show
        panelOpen = true
        panelSawText = false
        showPanelView(true)
        showBar()
        safely { refreshPreview() }
    }

    private fun closePanel() {
        panelOpen = false
        showPanelView(false)
        relayout()
        hideBarIfUnneeded()
    }

    private fun applyPanelMode(p: PickerPanel) { if (openOnSymbols >= 0) p.showSymbols(openOnSymbols) else p.showEmoji() }

    /**
     * Send button on the panel: close the panel, then send. Uses the app's own send action when
     * its text box declares one (most chat apps); otherwise presses Enter.
     */
    private fun sendFromPanel() {
        typedHere = false
        clearTypingLine()
        closePanel()
        val ic = currentInputConnection ?: return
        val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        when (action) {
            EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_SEARCH -> ic.performEditorAction(action)
            else -> sendDownUpKeyEvents(KEYCODE_ENTER)
        }
    }

    /**
     * The panel replaces the suggestion bar while it's open: one set of controls, no stale
     * suggestions, and more of the app stays visible.
     */
    private fun showPanelView(open: Boolean) {
        panel?.visibility = if (open) View.VISIBLE else View.GONE
        bar?.visibility = if (open) View.GONE else View.VISIBLE
    }

    private fun commitSymbol(sym: String) { commit(sym); prefs.addRecentSymbol(sym); safely { refreshPreview() } }

    private fun commitEmoji(e: String) { commit(e); prefs.addRecent(e); safely { refreshPreview() } }

    // ================================================================ voice

    private fun voiceTag(): String = when (prefs.voiceLanguage) { 1 -> "he-IL"; 2 -> "en-US"; else -> if (hebrew) "he-IL" else "en-US" }
    private fun voiceLabel(): String = if (voiceTag() == "he-IL") "עברית" else "English"

    private fun toggleVoice() { if (voiceOn) stopVoice() else startVoice() }

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow the microphone to use voice typing", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_VOICE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (!voice.isAvailable()) { switchToVoiceKeyboard(); return }
        if (panelOpen) { panelOpen = false; showPanelView(false) }
        voiceOn = true
        voiceBase = currentInputConnection?.getTextBeforeCursor(1, 0)?.toString() ?: ""
        bar?.showVoice(true, voiceLabel())
        showBar()
        buzz()
        voice.start(voiceTag(), continuous = !prefs.stopAfterPause)
    }

    /**
     * The voice key was pressed (see [VoiceKeyActivity]). Returns true if it was for the keyboard:
     * voice typing stops if it was on, or starts if a text box is selected. False = take a note.
     */
    fun onVoiceKey(): Boolean {
        val now = SystemClock.uptimeMillis()
        return when (VoiceKey.decide(voiceOn, now - voiceStoppedAt, inTextBox, now - leftTextBoxAt)) {
            VoiceKey.Action.STOP_TYPING -> { safely { if (voiceOn) stopVoice() }; true }
            VoiceKey.Action.START_TYPING -> { startVoiceWhenSettled(now); true }
            VoiceKey.Action.TAKE_NOTE -> false
        }
    }

    /** Start once the app has its text box back: leaving a box stops voice typing, so don't start too early. */
    private fun startVoiceWhenSettled(pressedAt: Long) {
        handler.postDelayed({
            safely {
                val now = SystemClock.uptimeMillis()
                when {
                    voiceOn -> {}
                    inTextBox && now - maxOf(pressedAt, inputStartedAt) >= VoiceKey.SETTLE_MS -> startVoice()
                    now - pressedAt < 2000 -> startVoiceWhenSettled(pressedAt)
                    else -> Toast.makeText(this, "Tap the text box, then press the voice key again", Toast.LENGTH_LONG).show()
                }
            }
        }, 100)
    }

    private fun stopVoice() {
        voiceOn = false
        voiceStoppedAt = SystemClock.uptimeMillis()
        voice.cancel()
        currentInputConnection?.finishComposingText() // keep whatever was heard
        bar?.showVoice(false)
        hideBarIfUnneeded()
    }

    private fun shapeSpeech(text: String): String {
        var t = if (prefs.spokenPunctuation) VoiceInput.punctuate(text) else text
        if (voiceBase.isNotEmpty() && !voiceBase.last().isWhitespace() && !t.startsWith(" ")) t = " $t"
        return t
    }

    override fun onPartial(text: String) {
        safely { if (voiceOn) currentInputConnection?.setComposingText(shapeSpeech(text), 1) }
    }

    override fun onFinal(text: String) {
        safely {
            if (!voiceOn) return@safely
            val t = shapeSpeech(text)
            currentInputConnection?.commitText(t, 1)
            voiceBase = t.takeLast(1)
        }
    }

    override fun onLevel(level: Float) { safely { bar?.setLevel(level) } }

    override fun onListening(listening: Boolean) {
        safely { if (!listening && voiceOn) stopVoice() }
    }

    override fun onProblem(message: String) {
        safely { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }

    /** No speech service in this process: hand over to Google voice typing, which returns by itself. */
    private fun switchToVoiceKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        val id = imm?.enabledInputMethodList?.firstOrNull { KeepSelected.isVoiceKeyboard(it.id) }?.id
        if (id != null) switchInputMethod(id)
        else Toast.makeText(this, "Install or turn on Google voice typing to use the mic", Toast.LENGTH_LONG).show()
    }

    // ================================================================ helpers

    private inline fun safely(block: () -> Unit) {
        try { block() } catch (t: Throwable) { log(t) }
    }

    private fun log(t: Throwable) {
        Log.e("PhysicalKeyPro", "recovered from error", t)
        // Keep the latest error so Settings can show it (no need for a computer to find it).
        try { prefs.lastError = android.util.Log.getStackTraceString(t).take(4000) } catch (_: Throwable) {}
    }

    companion object {
        /** The running keyboard, if PhysicalKeyPro is the one in use. */
        @Volatile var instance: KeyboardService? = null
            private set

        /** Key the Titan's keyboard touchpad sends for a long sideways swipe. */
        const val KEY_SWIPE = 404
    }
}
