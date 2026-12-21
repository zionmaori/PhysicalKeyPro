package com.zion.physicalkeypro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SymbolsTest {
    @Test fun pagesMatchTheKeyRows() {
        Symbols.PAGES.forEach { p ->
            assertEquals(listOf(10, 9, 7), p.rows.map { it.size })
            assertEquals(p.symbols.size, p.symbols.toSet().size) // no symbol twice on a page
        }
    }

    @Test fun zeroSitsOnTheOKey() = assertEquals("0", Symbols.forKey(0, 'o'))

    @Test fun pageOneSkipsSymbolsPrintedOnTheKeys() {
        // only the letter keys' printed symbols (there's no 0 printed on a letter key)
        val printed = KeyMaps.ALT_FALLBACK.filterKeys { it in android.view.KeyEvent.KEYCODE_A..android.view.KeyEvent.KEYCODE_Z }.values.map { it.toString() }.toSet()
        Symbols.PAGES[0].symbols.forEach { assertFalse("$it is already on a keycap", it in printed) }
    }
}
