package com.skedgo.tripkit.ui.timetables

import com.skedgo.tripkit.common.StyleManager
import org.junit.Assert.assertEquals
import org.junit.Test

class DepartureCountdownTest {
    @Test fun `pessimistic minutes and floor hours match pinned iOS countdown`() {
        for ((input, expected) in listOf(2L to 2, 9L to 9, 11L to 10, 19L to 18, 24L to 20, 59L to 55))
            assertEquals("$expected ${StyleManager.FORMAT_TIME_SPAN_MIN}", departureCountdown(input))
        assertEquals(StyleManager.FORMAT_TIME_SPAN_NOW, departureCountdown(0))
        assertEquals(StyleManager.FORMAT_TIME_SPAN_NOW, departureCountdown(1))
        assertEquals("1 ${StyleManager.FORMAT_TIME_SPAN_HOUR}", departureCountdown(119))
        assertEquals("1 ${StyleManager.FORMAT_TIME_SPAN_DAY}", departureCountdown(2800))
        assertEquals("-2 ${StyleManager.FORMAT_TIME_SPAN_MIN}", departureCountdown(-2))
    }
}
