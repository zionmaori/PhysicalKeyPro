package com.zion.physicalkeypro

import android.view.KeyEvent.*

/**
 * All key → character tables live here. Edit these to remap keys.
 *
 * Hebrew follows the standard Israeli (SI-1452) layout. A 26-letter phone
 * keyboard has no ; , . letter keys, so ת ף ץ are reachable three ways:
 *   1. the hardware , . ; keys (if your Titan sends them without Alt)
 *   2. tap Sym → ת (Hebrew mode, same as Kika);  long-press:  Q → ת,  P → ף,  M → ץ
 *   3. Alt layer (whatever the keycap prints)
 */
object KeyMaps {

    /** Standard Israeli layout, primary (tap) characters. */
    val HEBREW: Map<Int, Char> = mapOf(
        KEYCODE_Q to '/', KEYCODE_W to '\'', KEYCODE_E to 'ק', KEYCODE_R to 'ר',
        KEYCODE_T to 'א', KEYCODE_Y to 'ט', KEYCODE_U to 'ו', KEYCODE_I to 'ן',
        KEYCODE_O to 'ם', KEYCODE_P to 'פ',
        KEYCODE_A to 'ש', KEYCODE_S to 'ד', KEYCODE_D to 'ג', KEYCODE_F to 'כ',
        KEYCODE_G to 'ע', KEYCODE_H to 'י', KEYCODE_J to 'ח', KEYCODE_K to 'ל',
        KEYCODE_L to 'ך',
        KEYCODE_Z to 'ז', KEYCODE_X to 'ס', KEYCODE_C to 'ב', KEYCODE_V to 'ה',
        KEYCODE_B to 'נ', KEYCODE_N to 'מ', KEYCODE_M to 'צ',
        // Standard positions of the three letters that don't fit on 26 keys.
        KEYCODE_SEMICOLON to 'ף', KEYCODE_COMMA to 'ת', KEYCODE_PERIOD to 'ץ',
    )

    /** Hebrew long-press alternates. Keys not listed fall back to the Alt symbol. */
    val HEBREW_LONG: Map<Int, Char> = mapOf(
        KEYCODE_Q to 'ת',
        KEYCODE_P to 'ף',
        KEYCODE_M to 'ץ',
        KEYCODE_W to '״', // gershayim, e.g. צה״ל
    )

    /**
     * Used only when the device's own key character map has nothing for Alt+key.
     * BlackBerry-style layout. Change it to match the symbols printed on your keycaps.
     */
    val ALT_FALLBACK: Map<Int, Char> = mapOf(
        KEYCODE_Q to '#', KEYCODE_W to '1', KEYCODE_E to '2', KEYCODE_R to '3',
        KEYCODE_T to '(', KEYCODE_Y to ')', KEYCODE_U to '_', KEYCODE_I to '-',
        KEYCODE_O to '+', KEYCODE_P to '@',
        KEYCODE_A to '*', KEYCODE_S to '4', KEYCODE_D to '5', KEYCODE_F to '6',
        KEYCODE_G to '/', KEYCODE_H to ':', KEYCODE_J to ';', KEYCODE_K to '\'',
        KEYCODE_L to '"',
        KEYCODE_Z to '7', KEYCODE_X to '8', KEYCODE_C to '9', KEYCODE_V to '?',
        KEYCODE_B to '!', KEYCODE_N to ',', KEYCODE_M to '.',
        KEYCODE_0 to '0',
    )

    /** What a tap on the Sym key types in Hebrew mode (Kika puts ת there). Hold Sym for symbols. */
    const val SYM_TAP_HEBREW = 'ת'

    /** Smart finals: these letters change form at the end of a word. */
    val FINALS: Map<Char, Char> = mapOf('כ' to 'ך', 'מ' to 'ם', 'נ' to 'ן', 'פ' to 'ף', 'צ' to 'ץ')

    fun isHebrew(c: Char) = c in '\u05d0'..'\u05ea' || c == '״' || c == '׳'

    // ----- wrong-keyboard rescue: what the same keys type in the other language -----

    private val HEBREW_TO_KEY: Map<Char, Char> by lazy {
        HEBREW.entries.filter { it.key in KEYCODE_A..KEYCODE_Z && it.value in '\u05d0'..'\u05ea' }
            .associate { it.value to ('a' + (it.key - KEYCODE_A)) }
    }

    /** "akuo" → "שלום": the Hebrew the same keys would have typed (final letter fixed), or null. */
    fun englishToHebrew(word: String): String? {
        val sb = StringBuilder()
        for (c in word) {
            if (c !in 'a'..'z') return null
            val h = HEBREW[KEYCODE_A + (c - 'a')] ?: return null
            if (h !in '\u05d0'..'\u05ea') return null // q and w type / and ' in Hebrew
            sb.append(h)
        }
        val last = sb.lastOrNull() ?: return null
        FINALS[last]?.let { sb.setCharAt(sb.length - 1, it) }
        return sb.toString()
    }

    /** "יקךךם" → "hello": the English the same keys would have typed, or null (ת ף ץ have no plain key). */
    fun hebrewToEnglish(word: String): String? {
        val sb = StringBuilder()
        for (c in word) sb.append(HEBREW_TO_KEY[c] ?: return null)
        return sb.toString()
    }
}
