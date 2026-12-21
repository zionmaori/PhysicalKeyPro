package com.zion.physicalkeypro

/**
 * Symbol sheets opened with the Sym key, drawn as a map of the physical keys: three staggered
 * rows (Q–P, A–L, Z–M). Pressing a letter key types the symbol drawn on it.
 *
 * Page 1 holds only symbols that are NOT printed on the Titan's keycaps (those are one Alt press
 * away already), plus the 0 the keycaps lack, on the O key.
 */
object Symbols {
    val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    const val KEY_ORDER = "qwertyuiopasdfghjklzxcvbnm"

    data class Page(val icon: String, val symbols: List<String>) {
        /** The page's symbols split into the three key rows. */
        val rows: List<List<Pair<Char, String>>> by lazy {
            var i = 0
            ROWS.map { row -> row.map { k -> k to symbols[i++] } }
        }
    }

    private fun page(icon: String, s: String): Page {
        val list = s.trim().split(Regex("\\s+"))
        require(list.size == KEY_ORDER.length) { "a page needs exactly ${KEY_ORDER.length} symbols" }
        return Page(icon, list)
    }

    val PAGES: List<Page> = listOf(
        page("₪%", """
            ₪ € $ % & = [ ] 0 ^
            { } < > \ | ~ ` …
            ° × ÷ ≠ « » •
        """),
        page("→√", """
            £ ¥ ¢ ± √ ∞ ≈ ≤ ≥ §
            → ← ↑ ↓ ✓ ½ ¼ ¡ ¿
            ׳ ״ ־ – — © ™
        """),
    )

    /** Symbol for a physical key on [page], or null if the key isn't a letter. */
    fun forKey(page: Int, letter: Char): String? {
        val i = KEY_ORDER.indexOf(letter.lowercaseChar())
        return if (i < 0) null else PAGES.getOrNull(page)?.symbols?.getOrNull(i)
    }
}
