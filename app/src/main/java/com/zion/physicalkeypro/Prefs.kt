package com.zion.physicalkeypro

import android.content.Context
import android.content.SharedPreferences

/**
 * Every setting in one place. Stored in device-protected storage so the keyboard can read it
 * right after a restart, before the phone is unlocked (otherwise Android falls back to Kika).
 */
class Prefs(context: Context) {
    companion object {
        const val BAR_HIDDEN = 0
        const val BAR_WHILE_TYPING = 1
        const val SWIPE_OFF = 0
        const val SWIPE_LANGUAGE = 1
        const val SWIPE_SUGGESTION = 2
        const val SWIPE_DELETE_WORD = 3
        const val BAR_ALWAYS = 2
    }

    val sp: SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("physicalkeypro", Context.MODE_PRIVATE)

    private fun b(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun put(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    private fun lang(name: String, hebrew: Boolean) = name + if (hebrew) "_he" else "_en"

    // ----- language -----
    var hebrew: Boolean
        get() = b("hebrew", true)
        set(v) = put("hebrew", v)

    // ----- per-language typing -----
    fun suggestions(hebrew: Boolean) = b(lang("suggest", hebrew), true)
    fun setSuggestions(hebrew: Boolean, on: Boolean) = put(lang("suggest", hebrew), on)
    /** Autocorrect on Space: fixes typos and finishes half-typed words. On by default. */
    fun autocorrect(hebrew: Boolean) = b(lang("autocorrect", hebrew), true)
    fun setAutocorrect(hebrew: Boolean, on: Boolean) = put(lang("autocorrect", hebrew), on)

    /** Words kept by older versions (now moved into My words). */
    fun legacyUserWords(): Set<String> = sp.getStringSet("user_words", emptySet()) ?: emptySet()
    fun clearLegacyUserWords() = sp.edit().remove("user_words").apply()

    // ----- smarter typing (all on by default) -----
    var nextWord: Boolean
        get() = b("next_word", true)
        set(v) = put("next_word", v)
    var learnWords: Boolean
        get() = b("learn_words", true)
        set(v) = put("learn_words", v)
    var wrongKeyboardRescue: Boolean
        get() = b("wrong_keyboard", true)
        set(v) = put("wrong_keyboard", v)
    var hebrewMarks: Boolean
        get() = b("hebrew_marks", true)
        set(v) = put("hebrew_marks", v)
    /** Each app opens in the language you type most in it. */
    var perAppLanguage: Boolean
        get() = b("per_app_language", true)
        set(v) = put("per_app_language", v)
    /** Type anywhere: a letter with no text box selected selects the app's text box. */
    var typeAnywhere: Boolean
        get() = b("type_anywhere", true)
        set(v) = put("type_anywhere", v)
    /** …and if there's no text box on screen, tap the app's search button. */
    var typeAnywhereSearch: Boolean
        get() = b("type_anywhere_search", true)
        set(v) = put("type_anywhere_search", v)
    /** The home launcher (e.g. Niagara's search) always opens in English. */
    var launcherEnglish: Boolean
        get() = b("launcher_english", true)
        set(v) = put("launcher_english", v)
    var clipboardHistory: Boolean
        get() = b("clipboard_history", true)
        set(v) = put("clipboard_history", v)
    /** Hebrew: smart final letters (מ → ם at word end). English: auto-capitalise sentences. */
    fun smart(hebrew: Boolean) = b(lang("smart", hebrew), true)
    fun setSmart(hebrew: Boolean, on: Boolean) = put(lang("smart", hebrew), on)

    /** Latest error the keyboard recovered from (shown in Settings, for bug reports). */
    var lastError: String
        get() = sp.getString("last_error", "").orEmpty()
        set(v) = sp.edit().putString("last_error", v).apply()

    // ----- keys and bar -----
    /** Long sideways swipe across the keys: 0 off, 1 switch language, 2 take suggestion, 3 delete last word. */
    var swipeAction: Int
        get() = sp.getInt("swipe_action", SWIPE_LANGUAGE)
        set(v) = sp.edit().putInt("swipe_action", v).apply()
    /** Flick up on the keys: finish the word, or add the predicted next one. */
    var flickUp: Boolean
        get() = b("flick_up", true)
        set(v) = put("flick_up", v)
    /** Bar: 0 = only while a panel or voice is open (hold Sym), 1 = once you start typing in a box, 2 = always. */
    var barMode: Int
        get() = sp.getInt("bar_mode", if (b("bar_always", false)) BAR_ALWAYS else BAR_WHILE_TYPING)
        set(v) = sp.edit().putInt("bar_mode", v).apply()
    var haptics: Boolean
        get() = b("haptics", true)
        set(v) = put("haptics", v)
    var languageBadge: Boolean
        get() = b("lang_badge", true)
        set(v) = put("lang_badge", v)
    var longPressMs: Int
        get() = sp.getInt("long_press_ms", 350)
        set(v) = sp.edit().putInt("long_press_ms", v.coerceIn(200, 700)).apply()

    // ----- voice -----
    /** Voice notes: the language last used on the note card (when voice typing has no fixed language). */
    var noteHebrew: Boolean
        get() = b("note_hebrew", true)
        set(v) = put("note_hebrew", v)
    /** 0 = follow the keyboard language, 1 = always Hebrew, 2 = always English. */
    var voiceLanguage: Int
        get() = sp.getInt("voice_lang", 0)
        set(v) = sp.edit().putInt("voice_lang", v).apply()
    var spokenPunctuation: Boolean
        get() = b("voice_punct", true)
        set(v) = put("voice_punct", v)
    var stopAfterPause: Boolean
        get() = b("voice_stop_pause", true)
        set(v) = put("voice_stop_pause", v)

    // ----- stay selected -----
    var autoSwitchBack: Boolean
        get() = b("auto_switch_back", true)
        set(v) = put("auto_switch_back", v)

    // ----- emoji recents -----
    fun recents(): List<String> = sp.getString("recents", "").orEmpty().split(' ').filter { it.isNotEmpty() }
    fun addRecent(e: String) {
        val list = (listOf(e) + recents().filter { it != e }).take(32)
        sp.edit().putString("recents", list.joinToString(" ")).apply()
    }

    // ----- recent symbols (strip on top of the symbol sheet) -----
    fun recentSymbols(): List<String> = sp.getString("recent_symbols", "").orEmpty().split('\u0001').filter { it.isNotEmpty() }
    fun addRecentSymbol(s: String) {
        val list = (listOf(s) + recentSymbols().filter { it != s }).take(8)
        sp.edit().putString("recent_symbols", list.joinToString("\u0001")).apply()
    }

    // ----- language per app: words typed in Hebrew vs English, per app -----
    /** Hebrew to use in [pkg], or null if you haven't typed enough there yet to tell. */
    fun appLanguage(pkg: String): Boolean? {
        val (he, en) = appCounts(pkg)
        if (he + en < 4f) return null
        return he > en
    }
    fun noteAppWord(pkg: String, hebrew: Boolean) {
        var (he, en) = appCounts(pkg)
        if (hebrew) he += 1f else en += 1f
        if (he + en > 60f) { he /= 2f; en /= 2f } // recent typing counts most
        sp.edit().putString("app_lang:$pkg", "$he,$en").apply()
    }
    fun clearAppLanguages() {
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith("app_lang:") }.forEach { e.remove(it) }
        e.apply()
    }
    fun appLanguageCount(): Int = sp.all.keys.count { it.startsWith("app_lang:") }
    private fun appCounts(pkg: String): Pair<Float, Float> {
        val p = sp.getString("app_lang:$pkg", null)?.split(',') ?: return 0f to 0f
        return (p.getOrNull(0)?.toFloatOrNull() ?: 0f) to (p.getOrNull(1)?.toFloatOrNull() ?: 0f)
    }
}
