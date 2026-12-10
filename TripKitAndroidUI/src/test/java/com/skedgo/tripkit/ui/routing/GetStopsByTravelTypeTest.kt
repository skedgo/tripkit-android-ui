package com.skedgo.tripkit.ui.routing

import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.routing.ServiceColor
import com.skedgo.tripkit.routing.Shape
import com.skedgo.tripkit.routing.TripSegment
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GetStopsByTravelTypeTest {

    @Test
    fun `stops arrive and depart at their relative times after the segment starts`() {
        val stop = ServiceStop().apply {
            code = "200060"
            relativeArrival = 60
            relativeDeparture = 90
        }
        val segment = TripSegment().apply {
            startTimeInSecs = 1_796_870_000
            shapes = arrayListOf(
                Shape(isTravelled = true, stops = listOf(stop), serviceColor = ServiceColor(0, 0, 0), encodedWaypoints = "")
            )
        }

        val result = GetStopsByTravelType().execute(segment, travelled = true).test().values().single()

        assertEquals(1_796_870_060_000, result.arrivalDateTime?.millis)
        assertEquals(1_796_870_090_000, result.departureDateTime?.millis)
    }
}
