package com.zion.physicalkeypro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What a flick up has to work with, from the real word lists: half words finish, and a next word follows. */
class FlickWordsTest {
    private fun lines(name: String) = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name")).first { it.exists() }.readLines()

    private fun check(words: WordList, next: NextWords, halves: List<String>, starters: List<String>) {
        halves.forEach { h -> assertTrue(h, words.suggest(h).firstOrNull()?.let { it.startsWith(h) && it.length > h.length } == true) }
        starters.forEach { s -> assertTrue(s, next.predict(s, emptyMap()).isNotEmpty()) }
    }

    @Test fun english() = check(WordList(lines("words_en.txt"), WordList.ENGLISH_LETTERS), NextWords(lines("next_en.txt"), lines("next_en_everyday.txt")),
        listOf("hel", "tomor", "becau", "than"), listOf("hello", "help", "i", "thank", "want"))

    @Test fun hebrew() = check(WordList(lines("words_he.txt"), WordList.HEBREW_LETTERS), NextWords(lines("next_he.txt"), lines("next_he_everyday.txt")),
        listOf("שלו", "בבק", "תוד", "אנח"), listOf("אני", "תודה", "רוצה", "לא", "שלום", "מה"))

    @Test fun everydayHebrewComesFirstUntilYouTeachIt() {
        val next = NextWords(lines("next_he.txt"), lines("next_he_everyday.txt"))
        assertEquals("רבה", next.predict("תודה", emptyMap()).first())
        assertEquals("אחי", next.predict("תודה", mapOf("אחי" to 3)).first())
    }
}
