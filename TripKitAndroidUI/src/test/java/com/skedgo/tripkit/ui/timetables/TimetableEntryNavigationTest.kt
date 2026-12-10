package com.skedgo.tripkit.ui.timetables

import android.os.Parcel
import com.skedgo.tripkit.ui.model.TimetableEntry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableEntryNavigationTest {
    @Test fun `navigation parcel preserves platform identity and explicit predictions`() {
        val entry = TimetableEntry().apply {
            serviceTripId = "Randwick-trip"; serviceDirection = "Randwick"; stopCode = "central3"
            serviceNumber = "L2"; startPlatform = "3"; serviceTime = 2000000000
            startTimeInSecs = serviceTime; realTimeDeparture = 2000000120; realTimeArrival = 2000000500
        }
        val parcel = Parcel.obtain()
        try {
            entry.writeToParcel(parcel, 0); parcel.setDataPosition(0)
            val restored = TimetableEntry.CREATOR.createFromParcel(parcel)
            assertEquals(entry.departureKey(), restored.departureKey())
            assertEquals("Randwick", restored.serviceDirection)
            assertEquals("3", restored.startPlatform)
            assertEquals(entry.realTimeDeparture, restored.realTimeDeparture)
            assertEquals(entry.realTimeArrival, restored.realTimeArrival)
        } finally { parcel.recycle() }
    }
}
