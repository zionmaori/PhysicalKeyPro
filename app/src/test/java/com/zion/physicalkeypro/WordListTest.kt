package com.zion.physicalkeypro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordListTest {
    private val he = WordList(listOf("שלום", "של", "שלושה", "שלוש", "בית"), WordList.HEBREW_LETTERS)
    private val en = WordList(listOf("the", "they", "then", "there", "because", "beck", "tehran"), WordList.ENGLISH_LETTERS)

    @Test fun hebrewPrefixOrderedByFrequency() {
        assertEquals(listOf("שלום", "שלושה", "שלוש"), he.suggest("של"))
    }

    @Test fun excludesExactPrefix() {
        assertTrue("the" !in en.suggest("the"))
    }

    @Test fun learnedWordsMoveUp() {
        en.learn("there")
        assertEquals("there", en.suggest("th").first())
    }

    @Test fun fixesSwappedLetters() {
        assertEquals("the", en.correction("teh"))
        assertEquals("the", en.autoPick("teh"))
    }

    @Test fun completesWhenThatIsMoreLikely() {
        assertEquals("because", en.autoPick("beca"))
    }

    @Test fun fixesHebrewTypo() {
        assertEquals("שלום", he.autoPick("שלוס"))
    }

    @Test fun leavesRealWordsAlone() {
        assertNull(en.autoPick("then"))
        assertNull(he.autoPick("בית"))
    }
}
