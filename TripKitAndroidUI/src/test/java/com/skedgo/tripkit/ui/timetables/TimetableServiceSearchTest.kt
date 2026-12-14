package com.skedgo.tripkit.ui.timetables

import com.skedgo.tripkit.ui.model.TimetableEntry
import org.junit.Assert.*
import org.junit.Test

class TimetableServiceSearchTest {
    private fun service() = TimetableEntry().apply {
        serviceNumber = "333"
        serviceName = "North Bondi to City"
        serviceDirection = "Circular Quay"
        searchString = "Bondi Junction; Oxford St; Museum Station"
    }

    @Test fun `downstream name absent from title and direction matches`() {
        assertTrue(service().matchesTimetableSearch("Museum Station"))
        assertFalse(service().matchesTimetableSearch("Manly"))
    }
    @Test fun `number name and direction retain matching`() {
        for (query in listOf("333", "North Bondi", "Circular Quay")) {
            assertTrue(query, service().matchesTimetableSearch(query))
        }
    }
    @Test fun `all fields support partial case insensitive matching`() {
        for (query in listOf("33", "nOrTh", "qUaY", "mUsEuM sta")) {
            assertTrue(query, service().matchesTimetableSearch(query))
        }
    }
    @Test fun `missing search string retains existing matches without inventing stops`() {
        val entry = service().apply { searchString = null }
        assertTrue(entry.matchesTimetableSearch("333"))
        assertFalse(entry.matchesTimetableSearch("Museum"))
    }
    @Test fun `clearing query restores even entries with missing metadata`() {
        val all = listOf(service(), TimetableEntry())
        assertEquals(1, all.filter { it.matchesTimetableSearch("Museum") }.size)
        assertEquals(all, all.filter { it.matchesTimetableSearch("") })
    }
    @Test fun `search metadata remains usable when realtime time and vehicle change`() {
        val entry = service()
        entry.realTimeDeparture = 120
        entry.startTimeInSecs = 5000
        assertTrue(entry.matchesTimetableSearch("Oxford"))
        entry.realTimeDeparture = 180
        assertTrue(entry.matchesTimetableSearch("Oxford"))
    }
}
