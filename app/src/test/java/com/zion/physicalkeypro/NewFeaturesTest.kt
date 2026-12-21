package com.zion.physicalkeypro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFeaturesTest {
    private val emoji = EmojiIndex(listOf(
        "❤️\tאדום | לב | לב אדום | heart | love | red heart",
        "🍕\tפיצה | pizza | food",
        "🎂\tיום הולדת | עוגה | birthday | cake",
        "🇮🇱\tישראל | דגל | israel | flag",
    ))

    @Test fun emojiSearchHebrew() = assertEquals("❤️", emoji.search("לב").first())
    @Test fun emojiSearchEnglish() = assertEquals(listOf("🍕"), emoji.search("pizza"))
    @Test fun emojiSearchPhrase() = assertEquals("🎂", emoji.search("יום הולדת").first())
    @Test fun emojiSearchPrefix() = assertEquals("🇮🇱", emoji.search("isr").first())
    @Test fun emojiSearchNoMatch() = assertTrue(emoji.search("zzzz").isEmpty())

    @Test fun nextWordsMineComeFirst() {
        val next = NextWords(listOf("אני\tמרגיש:3 אוהב:3 רואה:3"))
        assertEquals(listOf("מרגיש", "אוהב", "רואה"), next.predict("אני", emptyMap()))
        assertEquals("בדרך", next.predict("אני", mapOf("בדרך" to 1)).first())
    }

    @Test fun personalWordsAreKnownAndSuggested() {
        val en = WordList(listOf("the", "they"), WordList.ENGLISH_LETTERS)
        en.setPersonal(mapOf("zion" to 2))
        assertTrue(en.contains("zion"))
        assertEquals(listOf("zion"), en.suggest("zi"))
        assertEquals(null, en.autoPick("zion"))
    }
}
