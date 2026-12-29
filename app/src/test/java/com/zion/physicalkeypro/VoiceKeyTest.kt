package com.zion.physicalkeypro

import com.zion.physicalkeypro.VoiceKey.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceKeyTest {
    private val long = 60_000L

    @Test fun textBoxStartsTyping() = assertEquals(Action.START_TYPING, VoiceKey.decide(false, long, true, long))
    @Test fun textBoxJustLostStillCounts() = assertEquals(Action.START_TYPING, VoiceKey.decide(false, long, false, 100))
    @Test fun noTextBoxTakesNote() = assertEquals(Action.TAKE_NOTE, VoiceKey.decide(false, long, false, long))
    @Test fun secondPressStops() = assertEquals(Action.STOP_TYPING, VoiceKey.decide(true, long, true, long))
    @Test fun secondPressStopsEvenIfFocusLossStoppedItFirst() =
        assertEquals(Action.STOP_TYPING, VoiceKey.decide(false, 100, false, 100))

    @Test fun joinsPieces() {
        assertEquals("לקנות חלב", VoiceKey.join("לקנות", "חלב"))
        assertEquals("milk, eggs", VoiceKey.join("milk", ", eggs"))
        assertEquals("milk\neggs", VoiceKey.join("milk\n", "eggs"))
        assertEquals("milk", VoiceKey.join("milk", " "))
        assertEquals("milk", VoiceKey.join("", "milk"))
    }
}
