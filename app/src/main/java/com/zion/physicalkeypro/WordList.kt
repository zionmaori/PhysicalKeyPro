package com.zion.physicalkeypro

/**
 * Word suggestions and autocorrect over a frequency-ordered word list (most common first).
 * Pure Kotlin so it can be unit-tested on the JVM.
 */
class WordList(wordsByFrequency: List<String>, private val alphabet: String) {

    private val sorted: Array<String>
    private val rank: IntArray
    private val rankOf = HashMap<String, Int>()
    private val learned = HashMap<String, Int>() // word -> times picked/typed this session

    /** Your own words (My words), treated as real words and ranked like fairly common ones. */
    @Volatile private var personal: Map<String, Int> = emptyMap()

    init {
        val unique = LinkedHashMap<String, Int>()
        wordsByFrequency.forEachIndexed { i, w -> if (w.isNotBlank()) unique.putIfAbsent(w.trim(), i) }
        rankOf.putAll(unique)
        val entries = unique.entries.sortedBy { it.key }
        sorted = Array(entries.size) { entries[it].key }
        rank = IntArray(entries.size) { entries[it].value }
    }

    val size get() = sorted.size

    fun contains(word: String) = rankOf.containsKey(word) || personal.containsKey(word)

    /** Frequency rank (0 = most common), or null if unknown. */
    fun rank(word: String): Int? = rankOf[word] ?: personal[word]

    /** Replace the personal words: word -> how many times you've used it. */
    fun setPersonal(words: Map<String, Int>) {
        personal = words.mapValues { (_, uses) -> (PERSONAL_RANK - uses.coerceAtMost(50) * 20).coerceAtLeast(0) }
    }

    /** Up to [max] completions for [prefix], best first, excluding the prefix itself. */
    fun suggest(prefix: String, max: Int = 3, scanLimit: Int = 6000): List<String> =
        completions(prefix, scanLimit).take(max).map { it.first }

    /** Completions with their scores (lower = better). */
    private fun completions(prefix: String, scanLimit: Int = 6000): List<Pair<String, Int>> {
        if (prefix.isEmpty()) return emptyList()
        var i = lowerBound(prefix)
        val best = ArrayList<Pair<String, Int>>()
        var scanned = 0
        while (i < sorted.size && sorted[i].startsWith(prefix) && scanned < scanLimit) {
            val w = sorted[i]
            if (w != prefix) best.add(w to score(w, rank[i]))
            i++; scanned++
        }
        for ((w, r) in personal) if (w != prefix && w.startsWith(prefix) && !rankOf.containsKey(w)) best.add(w to score(w, r))
        best.sortBy { it.second }
        return best
    }

    /** Learned words jump ahead of the static ranking. */
    private fun score(w: String, r: Int) = r - (learned[w] ?: 0) * 100_000

    /**
     * The most likely spelling fix for a word that isn't in the list, scored by how common the
     * result is and how likely the slip was on the Titan's keyboard: a neighbouring key or two
     * swapped letters is likely, a doubled letter is likely, anything else less so.
     * Words under 4 letters only get the likely kinds of fix.
     */
    private fun corrections(word: String): List<Pair<String, Int>> {
        val n = word.length
        if (n < 3) return emptyList()
        val short = n < 4
        val out = HashMap<String, Int>()
        fun add(c: String, mult: Int) {
            val r = rankOf[c] ?: personal[c] ?: return
            val sc = score(c, r).let { if (it < 0) it else it * mult }
            if (sc < (out[c] ?: Int.MAX_VALUE)) out[c] = sc
        }
        for (i in 0..n) {
            if (i < n) {
                val doubled = (i > 0 && word[i - 1] == word[i]) || (i < n - 1 && word[i + 1] == word[i])
                if (doubled || !short) add(word.removeRange(i, i + 1), if (doubled) 1 else 4)     // extra letter
            }
            if (i < n - 1) add(word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2), 1) // swapped
            for (ch in alphabet) {
                if (i < n && ch != word[i]) {
                    val near = adjacent(word[i], ch)
                    if (near || !short) add(word.substring(0, i) + ch + word.substring(i + 1), if (near) 1 else 3) // wrong key
                }
                if (!short) add(word.substring(0, i) + ch + word.substring(i), 4)                 // missing letter
            }
        }
        return out.entries.map { it.key to it.value }
    }

    fun correction(word: String): String? =
        if (contains(word)) null else corrections(word).minByOrNull { it.second }?.first

    /**
     * What Space should turn [word] into, or null to leave it alone: the best of the spelling
     * fixes and the completions, so "teh" → "the", "beca" → "because", "בבקשע" → "בבקשה".
     */
    fun autoPick(word: String): String? {
        if (contains(word) || word.length < 3) return null
        val fixes = corrections(word)
        val done = completions(word, 2000)
            .filter { word.length > 3 || (rank(it.first) ?: Int.MAX_VALUE) < 3000 } // 3 letters: only common words
            .map { it.first to (if (it.second < 0) it.second else it.second * 2) }
        return (fixes + done).minByOrNull { it.second }?.first
    }

    fun learn(word: String) {
        if (contains(word)) learned[word] = (learned[word] ?: 0) + 1
    }

    private fun lowerBound(key: String): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        /** Key positions on the Titan's QWERTY rows, and the Hebrew letter each key types. */
        private const val QWERTY = "qwertyuiopasdfghjklzxcvbnm"
        private const val HEBREW_ON_KEYS = "/'קראטוןםפשדגכעיחלךזסבהנמצ"
        private val ROW_START = intArrayOf(0, 10, 19)
        private val POSITION: Map<Char, Int> = HashMap<Char, Int>().apply {
            QWERTY.forEachIndexed { i, c ->
                val row = if (i < 10) 0 else if (i < 19) 1 else 2
                val pos = row * 16 + (i - ROW_START[row])
                put(c, pos); put(HEBREW_ON_KEYS[i], pos)
            }
            put('ת', get('q')!!); put('ף', get('p')!!); put('ץ', get('m')!!) // long-press letters
        }

        /** Neighbouring keys (including diagonals) on the physical keyboard. */
        fun adjacent(a: Char, b: Char): Boolean {
            val pa = POSITION[a.lowercaseChar()] ?: return false
            val pb = POSITION[b.lowercaseChar()] ?: return false
            return kotlin.math.abs(pa / 16 - pb / 16) <= 1 && kotlin.math.abs(pa % 16 - pb % 16) <= 1
        }

        /** Rank given to a personal word used once; more uses move it up. */
        const val PERSONAL_RANK = 1500

        const val HEBREW_LETTERS = "אבגדהוזחטיכךלמםנןסעפףצץקרשת"
        const val ENGLISH_LETTERS = "abcdefghijklmnopqrstuvwxyz'"
        /** Letters Hebrew attaches to the front of a word: ו ה ב כ ל מ ש. */
        const val HEBREW_PREFIXES = "והבכלמש"
    }
}
