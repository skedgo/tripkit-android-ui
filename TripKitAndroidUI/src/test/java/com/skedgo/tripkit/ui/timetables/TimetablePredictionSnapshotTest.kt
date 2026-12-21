package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.model.TimetableEntry
import io.mockk.*
import org.joda.time.DateTimeZone
import org.junit.*
import org.junit.Assert.*

class TimetablePredictionSnapshotTest {
    @Test fun `explicit prediction supplies both status and formatted departure`() {
        mockkStatic(DateFormat::class)
        try {
            every { DateFormat.is24HourFormat(any()) } returns true
            val context = mockk<Context>(relaxed = true)
            every { context.resources.getBoolean(R.bool.is_right_to_left) } returns false
            every { context.getString(R.string.on_time) } returns "On time"
            val entry = TimetableEntry().apply {
                serviceTime = 2000000000; startTimeInSecs = serviceTime
                realTimeStatus = RealTimeStatus.IS_REAL_TIME
                realtimeVehicle = RealTimeVehicle().apply { arriveAtStartStopTime = serviceTime + 600 }
            }
            val current = RealTimeVehicle().apply { arriveAtStartStopTime = entry.serviceTime }
            val formatter = GetRealtimeText(context, mockk(relaxed = true))
            val expected = org.joda.time.DateTime(entry.serviceTime * 1000, DateTimeZone.UTC).toString("H:mm")
            assertEquals("On time • $expected", formatter.execute(DateTimeZone.UTC, entry, current).first)
            assertEquals("On time • $expected", formatter.getWithIsOnTime(DateTimeZone.UTC, entry, current).first)
        } finally { unmockkAll() }
    }
    @Test fun `iOS treats displayed minute differences within one minute as on time`() {
        mockkStatic(DateFormat::class)
        try {
            every { DateFormat.is24HourFormat(any()) } returns true
            val context = mockk<Context>(relaxed = true)
            every { context.resources.getBoolean(R.bool.is_right_to_left) } returns false
            every { context.getString(R.string.on_time) } returns "On time"
            every { context.getString(R.string.realtime_early, any()) } returns "Early"
            every { context.getString(R.string.realtime_late, any()) } returns "Late"
            val formatter = GetRealtimeText(context, mockk(relaxed = true))
            val entry = TimetableEntry().apply {
                serviceTime = 2000000040; startTimeInSecs = serviceTime
                realTimeStatus = RealTimeStatus.IS_REAL_TIME
            }
            for (minutes in -2..2) {
                val prediction = RealTimeVehicle().apply { arriveAtStartStopTime = entry.serviceTime + minutes * 60 }
                val status = formatter.getWithIsOnTime(DateTimeZone.UTC, entry, prediction)
                assertEquals("minutes=$minutes", minutes in -1..1, status.third)
            }
        } finally { unmockkAll() }
    }

    @Test fun `delay labels use the same displayed minute difference as iOS`() {
        mockkStatic(DateFormat::class)
        try {
            every { DateFormat.is24HourFormat(any()) } returns true
            val context = mockk<Context>(relaxed = true)
            every { context.resources.getBoolean(R.bool.is_right_to_left) } returns false
            every { context.resources.getQuantityString(com.skedgo.tripkit.common.R.plurals.str_minutes, any(), any()) } answers {
                "${secondArg<Int>()} mins"
            }
            every { context.getString(R.string.realtime_late, any()) } answers { "${secondArg<Array<Any>>().single()} late" }
            every { context.getString(R.string.realtime_early, any()) } answers { "${secondArg<Array<Any>>().single()} early" }
            val formatter = GetRealtimeText(context, mockk(relaxed = true))
            // Actual physical-device pair: 18:59:35 to 19:11:27 Sydney.
            val entry = TimetableEntry().apply {
                serviceTime = 1795766375; startTimeInSecs = serviceTime
                realTimeStatus = RealTimeStatus.IS_REAL_TIME
            }
            val prediction = RealTimeVehicle().apply { arriveAtStartStopTime = 1795767087 }
            val zone = DateTimeZone.forOffsetHours(11) // Sydney on 2026-11-27
            assertEquals("12 mins late • 19:11", formatter.execute(zone, entry, prediction).first)
            assertEquals("12 mins late • 19:11", formatter.getWithIsOnTime(zone, entry, prediction).first)
            entry.serviceTime = 1795767087
            prediction.arriveAtStartStopTime = 1795766375
            assertEquals("12 mins early • 18:59", formatter.execute(zone, entry, prediction).first)
            assertEquals("12 mins early • 18:59", formatter.getWithIsOnTime(zone, entry, prediction).first)
        } finally { unmockkAll() }
    }

}
