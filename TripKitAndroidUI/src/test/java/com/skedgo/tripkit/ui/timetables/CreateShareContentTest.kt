package com.skedgo.tripkit.ui.timetables

import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.ui.R
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CreateShareContentTest {

    private val regionService = mockk<RegionService>()
    private val stop = mockk<ScheduledStop> {
        every { displayName } returns "Station"
        every { displayAddress } returns "Station"
        every { code } returns "stop-123"
    }
    private val createShareContent = CreateShareContent(regionService)

    @Test
    fun `default stop sharing is disabled and emits no content`() {
        val shareUrl = RuntimeEnvironment.getApplication().getString(R.string.share_url)

        assertTrue(shareUrl.isBlank())
        createShareContent.execute(shareUrl, stop, emptyList()).test().assertResult()
    }

    @Test
    fun `whitespace configuration emits no content`() {
        createShareContent.execute("  ", stop, emptyList()).test().assertResult()
    }

    @Test
    fun `configured stop sharing retains the region and stop code`() {
        every { regionService.getRegionByLocationAsync(stop) } returns Observable.just(mockk {
            every { name } returns "UK_Leicester"
        })
        val shareUrl = "https://www.choosehowyoumove.co.uk/journeyplanner/#/stop/"

        createShareContent.execute(shareUrl, stop, emptyList()).test()
            .assertResult("Station\n\n\n${shareUrl}UK_Leicester/stop-123")
    }
}
