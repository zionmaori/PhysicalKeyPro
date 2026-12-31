package com.zion.physicalkeypro

import org.junit.Assert.assertEquals
import org.junit.Test

/** Swipes marked "log" were recorded on the Titan 2 Elite with the keyboard swipe test. */
class FlickUpTest {
    private fun flick(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long, cut: Boolean = false, before: FlickUp.() -> Unit = {}): Boolean =
        FlickUp().run { before(); down(x1.toFloat(), y1.toFloat(), 1000); up(x2.toFloat(), y2.toFloat(), 1000 + ms, cut) }

    @Test fun recordedFlicksUp() {
        assertEquals(true, flick(618, 569, 626, 421, 70))   // log
        assertEquals(true, flick(602, 695, 596, 430, 160))  // log
        assertEquals(true, flick(425, 656, 514, 428, 160))  // log, slanted
        assertEquals(true, flick(566, 545, 575, 446, 30, cut = true)) // log, ended by the phone
        assertEquals(true, flick(566, 616, 558, 515, 40, cut = true)) // log, ended by the phone
    }

    @Test fun otherSwipesAreIgnored() {
        assertEquals(false, flick(610, 928, 608, 319, 440)) // log: slow scroll up
        assertEquals(false, flick(663, 345, 659, 799, 120)) // log: down
        assertEquals(false, flick(492, 400, 989, 434, 220)) // log: right
        assertEquals(false, flick(613, 371, 405, 421, 180)) // log: left
        assertEquals(false, flick(426, 318, 458, 303, 30, cut = true)) // log: sideways, ended by the phone
        assertEquals(false, flick(500, 500, 505, 410, 60))  // finger brushing the keys
    }

    @Test fun typingIsNotAFlick() {
        assertEquals(false, flick(600, 600, 600, 300, 100) { keyDown(29, 900) })
        assertEquals(true, flick(600, 600, 600, 300, 100) { keyDown(29, 900); keyUp(29) })
        assertEquals(true, flick(600, 600, 600, 300, 100) { keyDown(113, 100) }) // Fn, whose release never comes
        val f = FlickUp()
        f.down(600f, 600f, 0); f.keyDown(29, 50); f.keyUp(29)
        assertEquals(false, f.up(600f, 300f, 100))
    }

    @Test fun placePicksTheWord() {
        fun slot(x: Int, count: Int) = FlickUp.slot(x.toFloat(), 0f, 1079f, count)
        assertEquals(listOf(0, 0, 1, 1, 2, 2), listOf(0, 350, 370, 710, 730, 1079).map { slot(it, 3) })
        assertEquals(listOf(0, 1, 1), listOf(100, 540, 1000).map { slot(it, 2) })
        assertEquals(listOf(0, 0, 0), listOf(100, 540, 1000).map { slot(it, 1) })
        assertEquals(-1, slot(540, 0))
    }

    @Test fun oneFlickCountsOnce() {
        val f = FlickUp()
        f.down(600f, 600f, 0)
        assertEquals(true, f.up(600f, 300f, 100))
        assertEquals(false, f.up(600f, 300f, 100))
    }
}
