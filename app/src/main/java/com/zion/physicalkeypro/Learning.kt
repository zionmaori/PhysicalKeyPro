package com.zion.physicalkeypro

import android.content.Context
import android.os.UserManager
import android.util.Log
import java.io.File

/**
 * What the keyboard learns from you. Kept in a private file on this phone only, in storage
 * that's only readable after you unlock the phone. Nothing is sent anywhere (no internet permission).
 */
private fun Context.unlocked() = getSystemService(UserManager::class.java)?.isUserUnlocked != false

/** Words you use that aren't in the dictionary ("My words"). Used twice, or kept after a correction = learned. */
class PersonalWords(private val context: Context) {
    private val counts = HashMap<String, Int>()
    private var loaded = false
    private var stamp = 0L
    private val file get() = File(context.filesDir, "my_words.txt")

    /** (Re)reads the file if Settings changed it since. */
    @Synchronized
    fun load() {
        if (!context.unlocked()) return
        if (loaded && file.lastModified() == stamp) return
        counts.clear()
        try {
            if (file.exists()) file.readLines().forEach { l ->
                val p = l.split('\t')
                if (p.size == 2 && p[0].isNotBlank()) counts[p[0]] = p[1].toIntOrNull() ?: 1
            }
        } catch (t: Throwable) { Log.e("PhysicalKeyPro", "my words", t) }
        stamp = file.lastModified()
        loaded = true
    }

    /** Learned words with how many times you used them. */
    @Synchronized
    fun learned(): Map<String, Int> { load(); return counts.filterValues { it >= LEARN_AT } }

    /** Counts a use. Returns true when the word just became learned. */
    @Synchronized
    fun noteUse(word: String): Boolean {
        load()
        val c = (counts[word] ?: 0) + 1
        counts[word] = c
        if (counts.size > 3000) counts.entries.filter { it.value < LEARN_AT }.take(500).forEach { counts.remove(it.key) }
        save()
        return c == LEARN_AT
    }

    /** You insisted on this word (undid a correction, or added it): learned right away. */
    @Synchronized
    fun keep(word: String) { load(); counts[word] = maxOf(counts[word] ?: 0, LEARN_AT); save() }

    @Synchronized
    fun remove(word: String) { load(); counts.remove(word); save() }

    private fun save() {
        if (!context.unlocked()) return
        try { file.writeText(counts.entries.joinToString("\n") { "${it.key}\t${it.value}" }); stamp = file.lastModified() }
        catch (t: Throwable) { Log.e("PhysicalKeyPro", "save my words", t) }
    }

    companion object { const val LEARN_AT = 2 }
}

/** Word pairs you type ("אני" → "בדרך"), so next-word predictions follow how you write. */
class PersonalPairs(private val context: Context) {
    private val pairs = HashMap<String, HashMap<String, Int>>()
    private var loaded = false
    private var stamp = 0L
    private var unsaved = 0
    private val file get() = File(context.filesDir, "my_pairs.txt")

    @Synchronized
    fun load() {
        if (!context.unlocked()) return
        if (loaded && (unsaved > 0 || file.lastModified() == stamp)) return
        pairs.clear()
        try {
            if (file.exists()) file.readLines().forEach { l ->
                val p = l.split('\t')
                if (p.size == 3) pairs.getOrPut(p[0]) { HashMap() }[p[1]] = p[2].toIntOrNull() ?: 1
            }
        } catch (t: Throwable) { Log.e("PhysicalKeyPro", "pairs", t) }
        stamp = file.lastModified()
        loaded = true
    }

    @Synchronized
    fun after(prev: String): Map<String, Int> { load(); return pairs[prev]?.toMap() ?: emptyMap() }

    @Synchronized
    fun note(prev: String, next: String) {
        load()
        val m = pairs.getOrPut(prev) { HashMap() }
        m[next] = (m[next] ?: 0) + 1
        if (++unsaved >= 5) flush()
    }

    @Synchronized
    fun forget(word: String) {
        load()
        pairs.remove(word)
        pairs.values.forEach { it.remove(word) }
        flush()
    }

    @Synchronized
    fun flush() {
        unsaved = 0
        if (!context.unlocked()) return
        try {
            val lines = ArrayList<String>()
            for ((a, m) in pairs) for ((b, c) in m) lines.add("$a\t$b\t$c")
            file.writeText(lines.takeLast(8000).joinToString("\n"))
            stamp = file.lastModified()
        } catch (t: Throwable) { Log.e("PhysicalKeyPro", "save pairs", t) }
    }
}

/** Next-word predictions: built-in pairs from public text, plus your own pairs (weighted much higher). */
class NextWords(seed: List<String>, everyday: List<String> = emptyList()) {
    private val base = HashMap<String, List<Pair<String, Int>>>()

    init {
        for (line in seed) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            base[line.substring(0, tab)] = line.substring(tab + 1).split(' ').mapNotNull {
                val i = it.lastIndexOf(':')
                if (i > 0) it.substring(0, i) to (it.substring(i + 1).toIntOrNull() ?: 1) else null
            }
        }
        // Everyday phrases, best first: ahead of the counted pairs, but a few uses of your own still win.
        for (line in everyday) {
            val word = line.substringBefore('\t')
            val top = line.substringAfter('\t', "").split(' ').filter { it.isNotEmpty() }
            val counted = base[word].orEmpty().filter { it.first !in top }.map { (w, c) -> w to minOf(c, 30) }
            if (top.isNotEmpty()) base[word] = top.mapIndexed { i, w -> w to 40 - i } + counted
        }
    }

    fun predict(prev: String, mine: Map<String, Int>, max: Int = 3): List<String> {
        val scores = LinkedHashMap<String, Int>() // ties keep the file's order
        base[prev]?.forEach { (w, c) -> scores[w] = (scores[w] ?: 0) + c }
        mine.forEach { (w, c) -> scores[w] = (scores[w] ?: 0) + c * 20 }
        return scores.entries.sortedByDescending { it.value }.take(max).map { it.key }
    }
}
