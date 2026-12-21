package com.zion.physicalkeypro

/**
 * Emoji search in Hebrew and English ("לב", "pizza", "יום הולדת"), from Unicode's emoji keywords.
 * Each line of the data file: emoji TAB keyword | keyword | ...
 */
class EmojiIndex(lines: List<String>) {

    private class Item(val emoji: String, val order: Int, val phrases: List<String>, val tokens: List<String>)

    private val items: List<Item> = lines.mapIndexedNotNull { i, line ->
        val tab = line.indexOf('\t')
        if (tab <= 0) return@mapIndexedNotNull null
        val phrases = line.substring(tab + 1).split('|').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val tokens = phrases.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.distinct()
        Item(line.substring(0, tab), i, phrases, tokens)
    }

    /** Best matches first. Every word of the query has to match one of the emoji's keywords. */
    fun search(query: String, max: Int = 60): List<String> {
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val whole = words.joinToString(" ")
        val hits = ArrayList<Pair<Item, Int>>()
        for (item in items) {
            var score = 0
            var ok = true
            for (w in words) {
                val s = when {
                    item.tokens.any { it == w } -> 0
                    item.tokens.any { it.startsWith(w) } -> 2
                    w.length >= 3 && item.tokens.any { it.contains(w) } -> 5
                    else -> -1
                }
                if (s < 0) { ok = false; break }
                score += s
            }
            if (!ok) continue
            if (item.phrases.any { it == whole }) score -= 3 // the emoji's own name
            hits.add(item to score)
        }
        return hits.sortedWith(compareBy({ it.second }, { it.first.order })).take(max).map { it.first.emoji }
    }
}
