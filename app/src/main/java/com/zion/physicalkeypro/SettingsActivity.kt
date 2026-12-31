package com.zion.physicalkeypro

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Settings: a home screen with status and preview, and four short pages sized for a 4" screen. */
class SettingsActivity : Activity() {

    companion object {
        const val EXTRA_PAGE = "page"
        const val PAGE_HOME = "home"
        const val PAGE_LOOK = "look"
        const val PAGE_TYPING = "typing"
        const val PAGE_VOICE = "voice"
        const val PAGE_NOTES = "notes"
        const val PAGE_STAY = "stay"
        const val PAGE_WORDS = "words"
        private const val REQ_MIC = 7
        private const val ADB = "adb shell pm grant com.zion.physicalkeypro android.permission.WRITE_SECURE_SETTINGS"
    }

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private lateinit var screen: FrameLayout
    private var page = PAGE_HOME
    private var navigation: View? = null
    private var keyboardShowing = false
    private var night = true
    private var typingHebrew = true

    // Screen palette (follows the phone's dark/light mode; the keyboard has its own theme)
    private val bg get() = if (night) 0xFF101210.toInt() else 0xFFF2F4EE.toInt()
    private val cardBg get() = if (night) 0xFF191D19.toInt() else 0xFFFFFFFF.toInt()
    private val line get() = if (night) 0xFF343A33.toInt() else 0xFFE0E5DC.toInt()
    private val text1 get() = if (night) 0xFFF2F3EB.toInt() else 0xFF1B211A.toInt()
    private val text2 get() = if (night) 0xFFA0A69C.toInt() else 0xFF626B60.toInt()
    private val chip get() = if (night) 0xFF2C3525.toInt() else 0xFFE8EFDF.toInt()
    private val accent get() = if (night) 0xFFC7F36B.toInt() else 0xFF456F1C.toInt()
    private val accentInk get() = if (night) 0xFF1B2410.toInt() else Color.WHITE
    private val good get() = if (night) 0xFFC7F36B.toInt() else 0xFF26834A.toInt()
    private val warn get() = if (night) 0xFFFFC53D.toInt() else 0xFF8F5F00.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        prefs = Prefs(this)
        night = Style.isNight(this)
        typingHebrew = prefs.hebrew
        page = intent?.getStringExtra(EXTRA_PAGE) ?: PAGE_HOME
        screen = FrameLayout(this).apply { setBackgroundColor(bg) }
        scroll = ScrollView(this).apply { setBackgroundColor(bg); isFillViewport = true; clipToPadding = false }
        screen.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Android 15 draws apps under the status and navigation bars, so keep clear of both, and of the suggestion bar.
        screen.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            keyboardShowing = insets.isVisible(WindowInsets.Type.ime())
            showNavigation()
            WindowInsets.CONSUMED
        }
        setContentView(screen)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        // Dark clock and icons on the light background.
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PAGE)?.let { go(it) }
    }

    override fun onResume() {
        super.onResume()
        try {
            if (KeepSelected.canRestore(this)) {
                KeepSelected.check(this, "Opened settings")
                KeepSelected.schedulePeriodic(this)
            }
        } catch (t: Throwable) { App.saveError(this, t) }
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (page) {
            PAGE_HOME -> super.onBackPressed()
            PAGE_WORDS -> go(PAGE_TYPING)
            else -> go(PAGE_HOME)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private fun go(p: String) { page = p; scroll.scrollTo(0, 0); render() }

    /** Draws the page. If that fails, shows the error with a Copy button instead of closing the app. */
    private fun render() {
        try { draw() } catch (t: Throwable) { showError(App.saveError(this, t)) }
    }

    /** Kept to plain views only, so it can't fail for the same reason as the page. */
    private fun showError(error: String) {
        scroll.removeAllViews()
        scroll.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(28))
            addView(label("This page couldn't open", 20f, text1, bold = true))
            addView(label("Typing isn't affected. Copy the error and send it to Claude.", 14f, text2).apply { setPadding(0, dp(6), 0, dp(12)) })
            addView(LinearLayout(context).apply {
                addView(pill("Copy error", primary = true) {
                    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("PhysicalKeyPro error", "PhysicalKeyPro 0.11 error\n$error"))
                    Toast.makeText(this@SettingsActivity, "Copied", Toast.LENGTH_SHORT).show()
                })
                addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                addView(pill("Try again", primary = false) { go(PAGE_HOME) })
            })
            addView(label(error, 11f, text2).apply { setPadding(0, dp(14), 0, 0); setTextIsSelectable(true) })
        })
    }

    private fun draw() {
        val y = scroll.scrollY
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(if (hasBottomNavigation()) 96 else 28))
        }
        when (page) {
            PAGE_LOOK -> look(root)
            PAGE_TYPING -> typing(root)
            PAGE_VOICE -> voice(root)
            PAGE_NOTES -> notes(root)
            PAGE_STAY -> stay(root)
            PAGE_WORDS -> words(root)
            else -> home(root)
        }
        scroll.removeAllViews()
        scroll.addView(root)
        screen.removeAllViews()
        screen.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        navigation = null
        if (hasBottomNavigation()) {
            navigation = bottomNavigation()
            screen.addView(navigation, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(68), Gravity.BOTTOM
            ))
        }
        showNavigation()
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** The tabs step aside while typing: the screen is short and the suggestion bar needs the room. */
    private fun showNavigation() { navigation?.visibility = if (keyboardShowing) View.GONE else View.VISIBLE }

    private fun hasBottomNavigation() = page == PAGE_HOME || page == PAGE_TYPING || page == PAGE_LOOK

    private fun bottomNavigation(): View = FrameLayout(this).apply {
        setBackgroundColor(cardBg)
        addView(View(context).apply { setBackgroundColor(line) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1), Gravity.TOP))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(5), dp(8), dp(5))
            listOf(
                Triple(PAGE_HOME, R.drawable.ic_keyboard, "Home"),
                Triple(PAGE_TYPING, R.drawable.ic_text, "Typing"),
                Triple(PAGE_LOOK, R.drawable.ic_palette, "Appearance"),
            ).forEach { (target, icon, title) ->
                val selected = page == target
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = if (selected) rounded(chip, dp(14)) else null
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { go(target) }
                    addView(ImageView(context).apply {
                        setImageResource(icon)
                        setColorFilter(if (selected) accent else text2)
                        contentDescription = title
                    }, LinearLayout.LayoutParams(dp(20), dp(20)))
                    addView(label(title, 9f, if (selected) accent else text2, bold = selected).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(3), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(4), 0, dp(4), 0)
                })
            }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ================================================================ pages

    private fun home(root: LinearLayout) {
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(iconTile(R.drawable.ic_keyboard, chip, accent, 40).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("PhysicalKeyPro", 17f, text1, bold = true))
                addView(label("Hebrew + English for real keys", 11f, text2))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label("◐", 19f, text2).apply {
                gravity = Gravity.CENTER
                contentDescription = "Appearance"
                background = rounded(cardBg, dp(16), dp(1), line)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                setOnClickListener { go(PAGE_LOOK) }
            })
        })
        // Until setup is done, the next step takes this place, so its button shows without scrolling.
        if (KeepSelected.isEnabled(this) && KeepSelected.isSelected(this) && KeepSelected.canRestore(this)) {
            gap(root, 22)
            root.addView(label("YOUR KEYBOARD", 10f, accent, bold = true).apply { letterSpacing = 0.14f })
            gap(root, 6)
            root.addView(label("Ready when\nyou are.", 29f, text1, bold = true).apply {
                letterSpacing = -0.04f
                setLineSpacing(0f, 0.95f)
            })
            gap(root, 6)
            root.addView(label("Hebrew + English, tuned for real keys.", 12f, text2))
        }
        gap(root, 14)

        homeStatus(root)

        section(root, "Quick preview")
        root.addView(card(0) {
            addView(label("Suggestions stay close. Your hands stay on the keys.", 11f, text2).apply {
                setPadding(dp(14), dp(14), dp(14), dp(10))
            })
            Style.load(prefs.sp, night)
            addView(KeyBar(context, {}, {}, {}, {}).apply {
                setLanguage(true)
                setSuggestions(listOf("שלום", "בבקשה", "תודה"), autoPick = true)
            })
            clipToOutline = true
        })

        section(root, "Make it yours")
        root.addView(card(0) {
            val theme = Style.THEMES.getOrNull(prefs.sp.getInt(Style.K_THEME, Style.AUTO))?.name?.substringBefore(" (") ?: "Auto"
            val font = Style.FONTS.getOrNull(prefs.sp.getInt(Style.K_FONT, 0))?.label ?: ""
            navRow(R.drawable.ic_palette, 0xFFC4A6FF.toInt(), "Appearance", "$theme · $font", PAGE_LOOK)
            navRow(R.drawable.ic_mic, 0xFFFF8A9A.toInt(), "Voice typing", "Dictate in Hebrew or English", PAGE_VOICE)
            navRow(R.drawable.ic_text, 0xFFFFC53D.toInt(), "Voice notes", "Side button · saved as text", PAGE_NOTES)
            val protected = KeepSelected.canRestore(this@SettingsActivity)
            navRow(R.drawable.ic_shield, good, "Stay selected", if (protected) "Auto-restore on" else "Setup · auto-restore off", PAGE_STAY, last = true)
        })

        section(root, "Try it")
        root.addView(card {
            addView(EditText(context).apply {
                hint = "נסה כאן / try here"
                setTextColor(text1); setHintTextColor(text2)
                background = null
                textSize = 16f
            })
        })
        val err = prefs.lastError
        if (err.isNotEmpty()) {
            section(root, "Last error")
            root.addView(card {
                addView(label(err.lineSequence().take(4).joinToString("\n"), 11f, text2))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.END
                    setPadding(0, dp(8), 0, 0)
                    addView(pill("Copy", primary = true) {
                        getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                            android.content.ClipData.newPlainText("PhysicalKeyPro error", "PhysicalKeyPro 0.11 error\n$err"))
                        Toast.makeText(this@SettingsActivity, "Copied. Paste it to Claude", Toast.LENGTH_SHORT).show()
                    })
                    addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                    addView(pill("Clear", primary = false) { prefs.lastError = ""; render() })
                })
            })
        }
        root.addView(label("PhysicalKeyPro 0.11", 12f, text2).apply { gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0) })
    }

    private fun homeStatus(root: LinearLayout) {
        val enabled = KeepSelected.isEnabled(this)
        val selected = KeepSelected.isSelected(this)
        val protected = KeepSelected.canRestore(this)
        val statusColor = if (enabled && selected && protected) good else warn
        val title: String
        val sub: String
        val action: String?
        val actionClick: (() -> Unit)?
        when {
            !enabled -> {
                title = "Turn on PhysicalKeyPro"
                sub = "Step 1 of 2 · enable it in Android's keyboard list"
                action = "Turn on"
                actionClick = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
            }
            !selected -> {
                title = "Choose PhysicalKeyPro"
                sub = "Step 2 of 2 · make it your active keyboard"
                action = "Choose"
                actionClick = { getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() }
            }
            !protected -> {
                title = "Active · auto-restore off"
                sub = "Set up recovery if another keyboard takes over"
                action = "Set up"
                actionClick = { go(PAGE_STAY) }
            }
            else -> {
                title = "Active & protected"
                sub = "Switches back by itself if another keyboard takes over"
                action = null
                actionClick = null
            }
        }
        root.addView(card(16) {
            background = rounded(if (night && enabled && selected && protected) 0xFF20291D.toInt() else cardBg, dp(18), dp(1), if (night && enabled && selected && protected) 0xFF3C4B32.toInt() else line)
            addView(label(if (enabled && selected && protected) "●  EVERYTHING IS SET" else "●  SETUP", 10f, statusColor, bold = true).apply {
                letterSpacing = 0.09f
            })
            gap(this, 8)
            addView(label(title, 18f, text1, bold = true))
            addView(label(sub, 11f, text2).apply { setPadding(0, dp(3), 0, 0) })
            if (enabled || selected || protected) {
                gap(this, 10)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    listOf("Enabled" to enabled, "Selected" to selected, "Auto-restore" to protected).forEach { (name, isOn) ->
                        val chipView = label((if (isOn) "✓ " else "○ ") + name, 9f, if (isOn) text1 else text2).apply {
                            background = rounded(if (isOn) chip else if (night) 0x12FFFFFF else bg, dp(20))
                            setPadding(dp(8), dp(5), dp(8), dp(5))
                        }
                        addView(chipView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginEnd = dp(5)
                        })
                    }
                })
            }
            if (action != null && actionClick != null) {
                gap(this, 12)
                addView(pill(action, primary = true, click = actionClick).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })
            }
        })
    }

    private fun look(root: LinearLayout) {
        header(root, "Appearance")
        Style.load(prefs.sp, night)
        root.addView(card(0) {
            addView(KeyBar(context, {}, {}, {}, {}).apply { setLanguage(true); setSuggestions(listOf("שלום", "hello", "תודה"), autoPick = true) })
            clipToOutline = true
        })

        section(root, "Theme")
        root.addView(card {
            val current = prefs.sp.getInt(Style.K_THEME, Style.AUTO)
            val rows = Style.THEMES.indices.chunked(4)
            rows.forEach { idxs ->
                addView(LinearLayout(context).apply {
                    idxs.forEach { i -> addView(themeTile(i, i == current), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
                    repeat(4 - idxs.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
                })
            }
        })

        section(root, "Accent")
        root.addView(card {
            val current = prefs.sp.getInt(Style.K_ACCENT, 0)
            addView(LinearLayout(context).apply {
                Style.ACCENTS.forEach { c -> addView(swatch(c, c == current), LinearLayout.LayoutParams(0, dp(44), 1f)) }
            })
        })

        section(root, "Font")
        root.addView(card(0) {
            val current = prefs.sp.getInt(Style.K_FONT, 0)
            Style.FONTS.forEachIndexed { i, f ->
                addView(choiceRow(f.label, i == current, f.family?.let { Typeface.create(it, Typeface.NORMAL) }, last = i == Style.FONTS.lastIndex) {
                    saveStyle(Style.K_FONT, i) })
            }
        })

        section(root, "Text size")
        root.addView(segmented(Style.SIZES.map { it.first }, prefs.sp.getInt(Style.K_SIZE, 1)) { saveStyle(Style.K_SIZE, it) })
    }

    private fun typing(root: LinearLayout) {
        header(root, "Typing")
        root.addView(label("Set the rhythm that feels right", 12f, text2))
        gap(root, 10)
        root.addView(segmented(listOf("עברית", "English"), if (typingHebrew) 0 else 1) { typingHebrew = it == 0; render() })
        gap(root, 12)
        val he = typingHebrew
        root.addView(card(0) {
            addView(toggle("Suggestions", "Words on the bar while you type", prefs.suggestions(he)) { prefs.setSuggestions(he, it) })
            addView(toggle("Autocorrect on Space", "Fixes typos and finishes words (the bold suggestion). Delete right after undoes it", prefs.autocorrect(he)) { prefs.setAutocorrect(he, it) })
            if (he) addView(toggle("Smart final letters", "מ → ם, כ → ך at the end of a word", prefs.smart(true), last = true) { prefs.setSmart(true, it) })
            else addView(toggle("Auto-capitalise", "Capital letter at the start and after . ! ?", prefs.smart(false), last = true) { prefs.setSmart(false, it) })
        })

        section(root, "Smarter typing")
        root.addView(card(0) {
            addView(toggle("Next-word predictions", "After a space, the bar suggests the next word. hold Shift + Space takes the first", prefs.nextWord) { prefs.nextWord = it })
            addView(toggle("Wrong-keyboard rescue", "Typed akuo with English on? Space makes it שלום and switches. Delete undoes it", prefs.wrongKeyboardRescue) { prefs.wrongKeyboardRescue = it })
            addView(toggle("Hebrew ׳ and ״", "צ'יפס → צ׳יפס, צה\"ל → צה״ל", prefs.hebrewMarks) { prefs.hebrewMarks = it })
            addView(toggle("Learn my words", "Words you use twice, or keep after a correction, are suggested and never corrected", prefs.learnWords, last = true) { prefs.learnWords = it })
        })

        section(root, "Type anywhere")
        val helperOn = TypeAnywhere.isOn(this)
        root.addView(card(0) {
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(if (helperOn) "Helper is on" else "Helper is off", 15f, text1))
                    addView(label("Open any app and just type: your first letter selects its text box, or taps its search button", 12f, text2))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(pill(if (helperOn) "Settings" else "Turn on", primary = !helperOn) {
                    if (!helperOn && KeepSelected.canRestore(this@SettingsActivity) && TypeAnywhere.turnOnWithAdbPermission(this@SettingsActivity)) {
                        Toast.makeText(this@SettingsActivity, "Type anywhere is on", Toast.LENGTH_SHORT).show()
                        render()
                    } else {
                        if (!helperOn) Toast.makeText(this@SettingsActivity,
                            "Tap \"PhysicalKeyPro · Type anywhere\" and turn it on", Toast.LENGTH_LONG).show()
                        startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                })
            })
            addView(toggle("Use it", "A letter pressed with no text box selected goes into the app's text box", prefs.typeAnywhere) { prefs.typeAnywhere = it })
            addView(toggle("Open search when there's no text box", "E.g. WhatsApp's chat list: typing opens its search", prefs.typeAnywhereSearch, last = true) { prefs.typeAnywhereSearch = it })
        })
        if (!helperOn) root.addView(label("Android may say it's a \"restricted setting\". If so: Settings ▸ Apps ▸ PhysicalKeyPro ▸ ⋮ (top right) ▸ Allow restricted settings, then try again. With the adb command from Stay selected, Turn on works in one tap.", 12f, text2).apply {
            setPadding(dp(6), dp(6), dp(6), 0)
        })

        section(root, "Language per app")
        root.addView(card(0) {
            addView(toggle("Remember language per app", "Each app opens in the language you type most there", prefs.perAppLanguage) { prefs.perAppLanguage = it })
            addView(toggle("English on the home screen", "Your launcher's search (e.g. Niagara) always starts in English", prefs.launcherEnglish, last = prefs.appLanguageCount() == 0) { prefs.launcherEnglish = it })
            val remembered = prefs.appLanguageCount()
            if (remembered > 0) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(label("$remembered apps remembered", 15f, text1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(pill("Forget", primary = false) { prefs.clearAppLanguages(); render() })
            })
        })
        gap(root, 8)
        root.addView(card(0) {
            navRow(R.drawable.ic_text, 0xFF7CB4FF.toInt(), "My words", "${myWordsStore().learned().size} words learned · tap to see or remove", PAGE_WORDS, last = true)
        })

        section(root, "Clipboard history")
        root.addView(card(0) {
            addView(toggle("Keep what I copy", "The last 30 copies, in the 📋 tab of the emoji panel. Passwords are never kept. Stays on this phone", prefs.clipboardHistory) { prefs.clipboardHistory = it })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(label("Clear history (pinned items stay)", 15f, text1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(pill("Clear", primary = false) {
                    ClipboardStore(this@SettingsActivity).clear()
                    Toast.makeText(this@SettingsActivity, "Clipboard history cleared", Toast.LENGTH_SHORT).show()
                })
            })
        })

        section(root, "Suggestion bar")
        root.addView(segmented(listOf("Hold Sym", "While typing", "Always"), prefs.barMode) { prefs.barMode = it; render() })
        root.addView(label(when (prefs.barMode) {
            Prefs.BAR_HIDDEN -> "Only shows while you hold Sym. Suggestions stay out of sight, but autocorrect still works."
            Prefs.BAR_ALWAYS -> "Always in text boxes, never on the home screen."
            else -> "Appears once you start typing in a text box, and goes away when you leave it. Never on the home screen."
        }, 12f, text2).apply { setPadding(dp(4), dp(8), dp(4), 0) })

        section(root, "Keys")
        root.addView(card {
            val value = label("${prefs.longPressMs} ms", 15f, accent)
            addView(LinearLayout(context).apply {
                addView(label("Long-press delay", 15f, text1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(value)
            })
            addView(SeekBar(context).apply {
                max = 8 // 250..650 in 50 ms steps
                progress = ((prefs.longPressMs - 250) / 50).coerceIn(0, 8)
                progressTintList = ColorStateList.valueOf(accent)
                thumbTintList = ColorStateList.valueOf(accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        val ms = 250 + p * 50
                        value.text = "$ms ms"
                        if (fromUser) prefs.longPressMs = ms
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
            addView(LinearLayout(context).apply {
                addView(label("Faster", 11f, text2), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(label("Easier", 11f, text2))
            })
        })
        gap(root, 8)
        root.addView(card(0) {
            addView(toggle("Vibrate on long-press", "Feel when ת, ף, ץ or a capital kicks in", prefs.haptics) { prefs.haptics = it })
            addView(toggle("Show language switch", "Brief עברית / English badge when you hold Space", prefs.languageBadge, last = true) { prefs.languageBadge = it })
        })

        section(root, "Flick up on the keys")
        root.addView(card(0) {
            addView(toggle("Flick up to complete", "Finishes the word you're typing, or adds the next one. Flick on the left, middle or right of the keys to pick that word. Delete right after undoes it", prefs.flickUp) { prefs.flickUp = it })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label("Scroll assistant", 15f, text1))
                    addView(label("Must be on, with your apps on Sliding Mode 1, or the phone doesn't pass flicks to the keyboard", 12f, text2))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(pill("Open", primary = false) { openScrollAssistant() })
            })
        })
        root.addView(label(if (prefs.barMode == Prefs.BAR_HIDDEN)
            "Flicks only work while the suggestion bar is showing. Set Suggestion bar to While typing or Always to use them."
            else "Flick quickly, without pressing a key, while the suggestion bar is showing.",
            12f, text2).apply { setPadding(dp(4), dp(8), dp(4), 0) })

        section(root, "Swipe across the keys")
        root.addView(segmented(listOf("Off", "Language", "Suggestion", "Delete word"), prefs.swipeAction) { prefs.swipeAction = it; render() })
        root.addView(label(when (prefs.swipeAction) {
            Prefs.SWIPE_LANGUAGE -> "A long swipe across the keys, all the way to the edge (left or right), switches עברית ⇄ English."
            Prefs.SWIPE_SUGGESTION -> "A long swipe across the keys, all the way to the edge (left or right), types the bold suggestion."
            Prefs.SWIPE_DELETE_WORD -> "A long swipe across the keys, all the way to the edge (left or right), deletes the last word."
            else -> "Long swipes across the keys do nothing in PhysicalKeyPro."
        } + " With the emoji or symbol panel open, it flips to the next page. The phone may still scroll a little as you swipe.", 12f, text2).apply { setPadding(dp(4), dp(8), dp(4), 0) })
        gap(root, 8)
        root.addView(card(0) {
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label("Keyboard swipe test", 15f, text1))
                    addView(label("Swipe on the keys and see what the phone sends. Helps add swipe gestures", 12f, text2))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(pill("Open", primary = false) { startActivity(Intent(this@SettingsActivity, TouchTestActivity::class.java)) })
            })
        })

        section(root, "Shortcuts")
        root.addView(card(0) {
            listOf("Hold Space" to "עברית ⇄ English", "Tap Sym (Hebrew)" to "ת", "Hold Q · P · M" to "ת · ף · ץ",
                "Hold Sym" to "Bar + symbols", "Flick up" to "Complete / next word", "Alt + Space" to "Emoji", "Alt + Enter" to "Voice typing")
                .forEachIndexed { i, (k, v) -> addView(pairRow(k, v, last = i == 6)) }
        })
    }

    private fun voice(root: LinearLayout) {
        header(root, "Voice typing")
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val engine = android.speech.SpeechRecognizer.isRecognitionAvailable(this)
        if (!micOk) {
            root.addView(status("Microphone not allowed", "Needed to hear you. Nothing is recorded or kept by this app", warn, "Allow") {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC) })
        } else if (!engine) {
            root.addView(status("No speech service found", "Install or update the Google app. Until then the mic opens Google voice typing", warn, null, null))
        } else {
            root.addView(status("Ready", "Microphone allowed · speech service found", good, null, null))
        }

        section(root, "How to start")
        root.addView(card(0) {
            addView(pairRow("Mic on the bar", "Hold Sym, then tap"))
            addView(pairRow("Alt + Enter", "Start or stop anywhere", last = true))
        })

        section(root, "Language")
        root.addView(card(0) {
            listOf("Follow the keyboard" to "Speaks the language you're typing in", "Always עברית" to "Hebrew (Israel)", "Always English" to "English (US)")
                .forEachIndexed { i, (t, s) ->
                    addView(choiceRow(t, prefs.voiceLanguage == i, null, sub = s, last = i == 2) { prefs.voiceLanguage = i; render() })
                }
        })
        gap(root, 8)
        root.addView(card(0) {
            addView(toggle("Spoken punctuation", "Say \"comma\", \"נקודה\", \"question mark\"", prefs.spokenPunctuation) { prefs.spokenPunctuation = it })
            addView(toggle("Stop after a pause", "Off: keeps listening until you press a key or ✕", prefs.stopAfterPause, last = true) { prefs.stopAfterPause = it })
        })
        root.addView(label("Tip: in Google settings › Voice › Offline speech recognition, download Hebrew to dictate without internet.", 12f, text2)
            .apply { setPadding(dp(4), dp(8), dp(4), 0) })
    }

    /** Voice notes: how to put the voice key on the side button, and the notes taken with it. */
    private fun notes(root: LinearLayout) {
        header(root, "Voice notes")
        root.addView(card {
            addView(label("Put it on the side button", 15f, text1, bold = true))
            addView(label("In the phone's settings, search for \"Shortcut keys\". Pick the side button, then choose to open the app called Voice key.", 13f, text2)
                .apply { setPadding(0, dp(4), 0, dp(10)) })
            addView(LinearLayout(context).apply {
                addView(pill("Phone settings", primary = true) { startActivity(Intent(Settings.ACTION_SETTINGS)) })
                addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                addView(pill("Try it", primary = false) { startActivity(Intent(this@SettingsActivity, VoiceKeyActivity::class.java)) })
            })
        })
        gap(root, 8)
        root.addView(card(0) {
            addView(pairRow("In a text box", "Voice typing"))
            addView(pairRow("Anywhere else", "Voice note"))
            addView(pairRow("Press again", "Stop / save"))
            addView(pairRow("Space on the note", "עברית ⇄ English", last = true))
        })

        section(root, "Your notes")
        val store = NoteStore(this)
        val all = store.all()
        root.addView(card(0) {
            if (all.isEmpty()) addView(label("No notes yet.", 14f, text2).apply { setPadding(dp(14), dp(14), dp(14), dp(14)) })
            all.forEachIndexed { i, n ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    addView(label(DateUtils.formatDateTime(context, n.time,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL), 12f, text2))
                    addView(label(n.text, 15f, text1).apply {
                        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                        setTextIsSelectable(true)
                        setPadding(0, dp(4), 0, dp(10))
                    })
                    addView(LinearLayout(context).apply {
                        addView(pill("Copy", primary = false) {
                            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Voice note", n.text))
                            Toast.makeText(this@SettingsActivity, "Copied", Toast.LENGTH_SHORT).show()
                        })
                        addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                        addView(pill("Share", primary = false) {
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, n.text), null))
                        })
                        addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                        addView(pill("Delete", primary = false) {
                            android.app.AlertDialog.Builder(this@SettingsActivity)
                                .setMessage("Delete this note?")
                                .setPositiveButton("Delete") { _, _ -> store.remove(n); render() }
                                .setNegativeButton("Keep", null)
                                .show()
                        })
                    })
                })
                if (i < all.lastIndex) addView(divider())
            }
        })
        root.addView(label("Notes are saved as text in this app. The sound isn't kept. Your phone's speech service turns it into text, and may do that online.", 12f, text2)
            .apply { setPadding(dp(4), dp(8), dp(4), 0) })
    }

    private fun stay(root: LinearLayout) {
        header(root, "Stay selected")
        val enabled = KeepSelected.isEnabled(this)
        val selected = KeepSelected.isSelected(this)
        val granted = KeepSelected.canRestore(this)
        val others = KeepSelected.otherKeyboards(this)

        section(root, "Checklist")
        root.addView(card(0) {
            addView(checkRow(enabled, "Keyboard turned on", "In Android's keyboard list", if (enabled) null else "Open") {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) })
            addView(checkRow(selected, "Selected as your keyboard", "Right now", if (selected) null else "Choose") {
                getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() })
            addView(checkRow(granted, "Auto-restore allowed", if (granted) "Switches back by itself" else "One adb command, below", null, onAction = null))
            // Without this, Android may not tell apps (e.g. WhatsApp) to move their text box above the bar.
            val onScreen = try { Settings.Secure.getInt(contentResolver, "show_ime_with_hard_keyboard", 0) == 1 } catch (t: Throwable) { false }
            addView(checkRow(onScreen, "\"Use on-screen keyboard\" is on", if (onScreen) "Apps make room for the bar" else "Turn it on so apps don't hide their text box behind the bar",
                if (onScreen) null else "Open") {
                startActivity(Intent("android.settings.HARD_KEYBOARD_SETTINGS"))
            })
            val otherName = others.firstOrNull()?.let { KeepSelected.friendlyName(this@SettingsActivity, it) }
            addView(checkRow(others.isEmpty(), if (others.isEmpty()) "No other keyboard to fall back to" else "$otherName is still turned on",
                if (others.isEmpty()) "Nothing can take over" else "Android falls back to it. Turn it off", if (others.isEmpty()) null else "Open", last = true) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) })
        })

        if (!granted) {
            gap(root, 12)
            root.addView(card {
                addView(label("Run once from your PC with the phone connected:", 14f, text1))
                addView(label(ADB, 12f, text1).apply {
                    typeface = Typeface.MONOSPACE
                    background = rounded(bg, dp(8))
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    setTextIsSelectable(true)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8); bottomMargin = dp(10) }
                })
                addView(pill("Copy command", primary = false) {
                    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("adb", ADB))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                })
            })
        } else {
            gap(root, 8)
            root.addView(card(0) {
                addView(toggle("Switch back automatically", "Voice keyboards you pick are always left alone", prefs.autoSwitchBack, last = true) { prefs.autoSwitchBack = it })
            })
        }

        section(root, "Takeover log")
        val entries = KeepSelected.entries(this)
        root.addView(card(0) {
            if (entries.isEmpty()) addView(label("Nothing yet. If another keyboard takes over, it shows up here.", 14f, text2).apply { setPadding(dp(14), dp(14), dp(14), dp(14)) })
            entries.forEachIndexed { i, e ->
                val sub = e.reason + if (e.restored) " · switched back" else ""
                val time = DateUtils.getRelativeTimeSpanString(e.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label("${e.by} took over", 14f, text1))
                        addView(label(sub, 12f, text2))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(label(time, 12f, text2))
                })
                if (i < entries.lastIndex) addView(divider())
            }
        })
        root.addView(label("Shows what replaced PhysicalKeyPro and when, so the cause is easy to spot.", 12f, text2).apply { setPadding(dp(4), dp(8), dp(4), 0) })
    }

    private fun myWordsStore() = PersonalWords(this)

    /** My words: what the keyboard learned from you. Remove any, or add one yourself. */
    private fun words(root: LinearLayout) {
        header(root, "My words", back = PAGE_TYPING)
        val store = myWordsStore()
        val learned = store.learned().entries.sortedWith(compareBy({ -it.value }, { it.key }))
        root.addView(label("Words you use twice, or keep by pressing Delete after a correction. They're suggested and never corrected. Stored on this phone only.",
            13f, text2).apply { setPadding(dp(4), 0, dp(4), dp(10)) })

        root.addView(card {
            val input = EditText(context).apply {
                hint = "Add a word"
                setTextColor(text1); setHintTextColor(text2)
                background = null
                textSize = 16f
                isSingleLine = true
            }
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(pill("Add", primary = true) {
                    val w = input.text.toString().trim().lowercase()
                    if (w.isNotEmpty() && !w.contains(' ')) { store.keep(w); render() }
                })
            })
        })
        gap(root, 8)
        root.addView(card(0) {
            if (learned.isEmpty()) addView(label("Nothing learned yet.", 14f, text2).apply { setPadding(dp(14), dp(14), dp(14), dp(14)) })
            learned.forEachIndexed { i, (w, uses) ->
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(6), dp(6), dp(6))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(w, 16f, text1).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
                        addView(label(if (uses == 1) "used once" else "used $uses times", 12f, text2))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_close); setColorFilter(text2); contentDescription = "Remove $w"
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        setOnClickListener {
                            store.remove(w)
                            PersonalPairs(this@SettingsActivity).forget(w)
                            Toast.makeText(this@SettingsActivity, "“$w” won't be suggested", Toast.LENGTH_SHORT).show()
                            render()
                        }
                    }, LinearLayout.LayoutParams(dp(44), dp(44)))
                })
                if (i < learned.lastIndex) addView(divider())
            }
        })
        root.addView(label("Changes reach the keyboard the next time you tap into a text box.", 12f, text2).apply { setPadding(dp(4), dp(8), dp(4), 0) })
    }

    // ================================================================ building blocks

    private fun saveStyle(key: String, value: Int) { Style.save(prefs.sp, key, value, night); render() }

    private fun rounded(color: Int, radius: Int, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius.toFloat(); if (stroke > 0) setStroke(stroke, strokeColor)
    }

    private fun label(text: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun gap(root: LinearLayout, h: Int) = root.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))

    private fun header(root: LinearLayout, title: String, back: String = PAGE_HOME) {
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back); setColorFilter(text1); contentDescription = "Back"
                setPadding(dp(10), dp(10), dp(10), dp(10))
                setOnClickListener { go(back) }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = -dp(10) })
            addView(label(title, 20f, text1, bold = true))
        })
        gap(root, 12)
    }

    private fun section(root: LinearLayout, title: String) {
        root.addView(label(title.uppercase(), 11f, text2, bold = true).apply {
            letterSpacing = 0.08f
            setPadding(dp(4), dp(18), 0, dp(8))
        })
    }

    private fun card(padding: Int = 14, build: LinearLayout.() -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardBg, dp(14))
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        build()
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun iconTile(res: Int, fill: Int, tint: Int, size: Int = 40) = FrameLayout(this).apply {
        background = rounded(fill, dp(12))
        addView(ImageView(context).apply { setImageResource(res); setColorFilter(tint) },
            FrameLayout.LayoutParams(dp(size / 2 + 2), dp(size / 2 + 2), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun status(title: String, sub: String, color: Int, action: String?, onAction: (() -> Unit)?) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(cardBg, dp(17), dp(1), line)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) } },
            LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 15f, text1, bold = true))
            addView(label(sub, 12f, text2))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (action != null && onAction != null) addView(pill(action, primary = true, onAction))
    }

    private fun pill(text: String, primary: Boolean, click: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setTextColor(if (primary) accentInk else accent)
        background = if (primary) rounded(accent, dp(18)) else rounded(Color.TRANSPARENT, dp(18), dp(1), accent)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        minHeight = dp(36)
        setOnClickListener { click() }
    }

    private fun LinearLayout.navRow(icon: Int, tint: Int, title: String, sub: String, target: String, last: Boolean = false) {
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minimumHeight = dp(56)
            addView(iconTile(icon, chip, tint, 34).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 15f, text1, bold = true))
                addView(label(sub, 12f, text2))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_chevron); setColorFilter(text2) }, LinearLayout.LayoutParams(dp(18), dp(18)))
            setOnClickListener { go(target) }
        })
        if (!last) addView(divider())
    }

    /** The Titan's own page for touch on the keys; the phone's main settings if it can't be opened. */
    private fun openScrollAssistant() {
        try {
            startActivity(Intent().setClassName("com.agui.settings", "com.agui.settings.touchpad.ScrollAssistantActivity"))
        } catch (t: Throwable) {
            Toast.makeText(this, "Look for Gestures \u25b8 Keyboard gestures \u25b8 Scroll assistant", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Throwable) {}
        }
    }

    private fun toggle(title: String, sub: String, checked: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minimumHeight = dp(56)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 15f, text1, bold = true))
                addView(label(sub, 12f, text2))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = Switch(context).apply {
                isChecked = checked
                val checkedState = intArrayOf(android.R.attr.state_checked)
                val uncheckedState = intArrayOf(-android.R.attr.state_checked)
                thumbTintList = ColorStateList(
                    arrayOf(checkedState, uncheckedState),
                    intArrayOf(accent, if (night) 0xFFB6BDB2.toInt() else 0xFF747B70.toInt())
                )
                trackTintList = ColorStateList(
                    arrayOf(checkedState, uncheckedState),
                    intArrayOf(if (night) 0x665C7740 else 0x66456F1C, if (night) 0xFF3A4038.toInt() else 0xFFD5DAD1.toInt())
                )
                setOnCheckedChangeListener { _, on -> onChange(on) }
            }
            addView(sw)
            setOnClickListener { sw.toggle() }
        })
        if (!last) addView(divider())
    }

    private fun choiceRow(title: String, selected: Boolean, face: Typeface?, sub: String? = null, last: Boolean = false, click: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minimumHeight = dp(48)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 15f, text1).apply { if (face != null) typeface = face })
                if (sub != null) addView(label(sub, 12f, text2))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (selected) addView(ImageView(context).apply { setImageResource(R.drawable.ic_check); setColorFilter(accent) }, LinearLayout.LayoutParams(dp(20), dp(20)))
            setOnClickListener { click() }
        })
        if (!last) addView(divider())
    }

    private fun pairRow(left: String, right: String, last: Boolean = false): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            setPadding(dp(14), dp(11), dp(14), dp(11))
            addView(label(left, 14f, text1, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label(right, 14f, text2))
        })
        if (!last) addView(divider())
    }

    private fun checkRow(ok: Boolean, title: String, sub: String, action: String?, last: Boolean = false, onAction: (() -> Unit)?): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minimumHeight = dp(56)
            addView(FrameLayout(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (night) (if (ok) 0xFF1F4D33.toInt() else 0xFF3D3218.toInt()) else (if (ok) chip else 0xFFFBEFD0.toInt())) }
                if (ok) addView(ImageView(context).apply { setImageResource(R.drawable.ic_check); setColorFilter(good) }, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                else addView(label("!", 13f, warn, bold = true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 15f, text1, bold = true))
                addView(label(sub, 12f, text2))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (action != null && onAction != null) addView(pill(action, primary = false, onAction))
        })
        if (!last) addView(divider())
    }

    private fun segmented(options: List<String>, selected: Int, pick: (Int) -> Unit): View = LinearLayout(this).apply {
        background = rounded(cardBg, dp(12))
        setPadding(dp(4), dp(4), dp(4), dp(4))
        options.forEachIndexed { i, o ->
            addView(TextView(context).apply {
                text = o
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(if (i == selected) accentInk else text2)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = if (i == selected) rounded(accent, dp(9)) else null
                setOnClickListener { pick(i) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
    }

    /** Tile drawn in the theme's own colors. */
    private fun themeTile(index: Int, selected: Boolean): View {
        val th = Style.THEMES[index]
        val auto = index == Style.AUTO
        val tile = FrameLayout(this).apply {
            background = if (auto) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF2F2F7.toInt(), 0xFF1C1C1E.toInt())).apply { cornerRadius = dp(12).toFloat() }
            else rounded(th.bg, dp(12))
            foreground = if (selected) rounded(Color.TRANSPARENT, dp(12), dp(3), accent) else rounded(Color.TRANSPARENT, dp(12), dp(1), line)
            addView(TextView(context).apply {
                text = if (auto) "◐" else "Aa"
                textSize = 16f
                setTextColor(if (auto) accent else th.fg)
                if (th.name == "Neon") setShadowLayer(12f, 0f, 0f, th.fg)
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(6))
            addView(tile, LinearLayout.LayoutParams(dp(60), dp(50)))
            addView(label(th.name.substringBefore(" ("), 11f, if (selected) accent else text2).apply { gravity = Gravity.CENTER; setPadding(0, dp(5), 0, 0) })
            contentDescription = th.name
            setOnClickListener { saveStyle(Style.K_THEME, index) }
        }
    }

    /** Round accent swatch; 0 = use the theme's own accent. */
    private fun swatch(color: Int, selected: Boolean) = FrameLayout(this).apply {
        val size = dp(28)
        addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (color == 0) { setColor(Color.TRANSPARENT); setStroke(dp(2), text2) } else setColor(color)
            }
        }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        if (color == 0) addView(label("A", 12f, text2, bold = true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        if (selected) addView(View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke(dp(2), text1) }
        }, FrameLayout.LayoutParams(size + dp(8), size + dp(8), Gravity.CENTER))
        contentDescription = if (color == 0) "Theme accent" else "Accent color"
        setOnClickListener { saveStyle(Style.K_ACCENT, color) }
    }
}
