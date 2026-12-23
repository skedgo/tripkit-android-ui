package com.skedgo.tripkit.ui.model

import android.os.Parcel
import com.skedgo.tripkit.routing.ServiceColor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableEntryTest {

    @Test fun `survives a parcel`() {
        val entry = TimetableEntry().apply {
            serviceNumber = "731"
            serviceColor = ServiceColor(255, 255, 255)
            serviceTextColor = ServiceColor(0, 0, 0)
            startStopShortName = "Bay 2"
            alertHashCodes = arrayListOf(42L)
            startPlatform = "Platform 3"
            isCancelled = true
            realTimeDeparture = 123
            realTimeArrival = 456
        }

        val parcel = Parcel.obtain()
        entry.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val copy = TimetableEntry.CREATOR.createFromParcel(parcel)
        parcel.recycle()

        assertEquals("731", copy.serviceNumber)
        assertEquals(ServiceColor(255, 255, 255), copy.serviceColor)
        assertEquals(ServiceColor(0, 0, 0), copy.serviceTextColor)
        assertEquals("Bay 2", copy.startStopShortName)
        assertEquals(listOf(42L), copy.alertHashCodes)
        assertEquals("Platform 3", copy.startPlatform)
        assertEquals(true, copy.isCancelled)
        assertEquals(123, copy.realTimeDeparture)
        assertEquals(456, copy.realTimeArrival)
    }
}
