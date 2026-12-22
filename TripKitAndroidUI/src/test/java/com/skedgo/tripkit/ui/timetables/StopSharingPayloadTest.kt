package com.skedgo.tripkit.ui.timetables

import com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.ui.model.TimetableEntry
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import net.danlew.android.joda.JodaTimeAndroid
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StopSharingPayloadTest {

    private val stop = ScheduledStop().apply {
        name = "London Cct"
        code = "3422"
        timeZone = "Australia/Sydney"
    }
    private val regions = mockk<RegionService>()
    private val shareContent = CreateShareContent(regions)
    private val prefix = "https://myway.tripgo.com/#/stop/"

    init {
        every { regions.getRegionByLocationAsync(stop) } returns
            Observable.just(Region(name = "AU_ACT_Canberra", timezone = "Australia/Sydney"))
    }

    @Test
    fun `predicted departure is shared in the stop time zone`() {
        JodaTimeAndroid.init(RuntimeEnvironment.getApplication())
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Manila"))
            val departure = TimetableEntry().apply {
                serviceNumber = "7"
                serviceName = "City ANU"
                startTimeInSecs = 1796238000
                realTimeDeparture = 1796238060
                realTimeStatus = RealTimeStatus.IS_REAL_TIME
            }

            val text = shareContent.execute(prefix, stop, listOf(departure)).blockingFirst()
            assertTrue(text, text.contains("7 (City ANU) 6:01 AM*"))
            assertTrue(text, text.contains("* real-time"))
            assertTrue(text, text.endsWith("${prefix}AU_ACT_Canberra/3422"))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `region and stop identifiers are encoded as individual segments`() {
        stop.code = "platform A/#%"
        every { regions.getRegionByLocationAsync(stop) } returns
            Observable.just(Region(name = "AU ACT", timezone = "Australia/Sydney"))

        shareContent.execute(prefix, stop, emptyList()).test()
            .assertValue { it.endsWith("${prefix}AU%20ACT/platform%20A%2F%23%25") }
    }

    @Test
    fun `missing stop or region does not produce share content`() {
        stop.code = null
        shareContent.execute(prefix, stop, emptyList()).test().assertResult()
        stop.code = "3422"
        every { regions.getRegionByLocationAsync(stop) } returns Observable.just(Region())
        shareContent.execute(prefix, stop, emptyList()).test().assertResult()
    }

    @Test
    fun `share text contains up to ten usable departure rows`() {
        JodaTimeAndroid.init(RuntimeEnvironment.getApplication())
        val missingDeparture = TimetableEntry().apply {
            serviceNumber = "missing"
        }
        val departures = (1..12).map { number ->
            TimetableEntry().apply {
                serviceNumber = "route-$number"
                serviceName = "City ANU"
                startTimeInSecs = 1796238060L + number * 60
            }
        }
        val text = shareContent.execute(prefix, stop, listOf(missingDeparture) + departures).blockingFirst()
        val rows = text.lineSequence().filter { it.startsWith("route-") }.toList()

        assertTrue(rows.size == 10)
        assertTrue(rows.first().startsWith("route-1 "))
        assertTrue(rows.last().startsWith("route-10 "))
        assertTrue("missing" !in text)
    }

    @Test
    fun `a valid stop URL can be shared when departures are missing`() {
        val text = shareContent.execute(prefix, stop, emptyList()).blockingFirst()
        assertTrue(text.startsWith("London Cct\n"))
        assertTrue(text.endsWith("${prefix}AU_ACT_Canberra/3422"))
    }
}
