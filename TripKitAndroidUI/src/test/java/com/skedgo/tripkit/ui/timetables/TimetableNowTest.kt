package com.skedgo.tripkit.ui.timetables

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.time.GetNow
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.model.DeparturesResponse
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.realtime.RealTimeChoreographer
import com.skedgo.tripkit.ui.timetables.data.DepartureRequestBody
import com.skedgo.tripkit.ui.timetables.data.DeparturesApi
import com.skedgo.tripkit.ui.timetables.data.DeparturesRepositoryImpl
import com.skedgo.tripkit.ui.utils.Optional
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import io.reactivex.Single
import io.reactivex.subjects.PublishSubject
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableNowTest : MockKTest() {
    @get:Rule val instantTasks = InstantTaskExecutorRule()

    private var now = DateTime(2026, 12, 4, 0, 5, 0, DateTimeZone.UTC)
    private val clock = mockk<GetNow> { every { execute() } answers { now } }
    private val region = mockk<Region> {
        every { name } returns "AU_NSW_Sydney"
        every { timezone } returns "Australia/Sydney"
        every { getURLs() } returns arrayListOf("https://departures.example")
    }
    private val regionService = mockk<RegionService> {
        every { getRegionByLocationAsync(any()) } returns Observable.just(region)
        every { getRegionByNameAsync(any()) } returns Observable.just(region)
    }
    private val updates = PublishSubject.create<List<RealTimeVehicle>>()
    private val realtime = mockk<RealTimeChoreographer> {
        every { getRealTimeResultsFromCleanElements(any(), any()) } returns updates
    }
    private val fetch = mockk<FetchAndLoadTimetable>()
    private lateinit var viewModel: TimetableViewModel

    @Before fun setup() {
        initRx()
        initDispatchers()
        viewModel = TimetableViewModel(
            realtime, fetch, mockk(), regionService, mockk(), clock, mockk(), mockk(), mockk(), mockk()
        )
    }

    @After fun cleanUp() {
        viewModel.onCleared()
        tearDownDispatchers()
        tearDownRx()
    }

    @Test
    fun `Now anchor uses the first effective departure inside the iOS grace period`() {
        viewModel.services.update(listOf(row(-300), row(-30), row(-29), row(60)))

        assertEquals(2, viewModel.getStopNowPosition())
    }

    @Test
    fun `a delayed earlier service can be the anchor ahead of a scheduled future service`() {
        val delayed = row(-300, predictedSecondsFromNow = 300)
        val scheduled = row(480)
        viewModel.services.update(listOf(row(-360), delayed, scheduled))

        assertEquals(1, viewModel.getStopNowPosition())
        viewModel.services.update(listOf(scheduled))
        assertEquals(0, viewModel.getStopNowPosition())
    }

    @Test
    fun `Now keeps an earlier delayed departure and excludes cancelled departures`() {
        val delayed = row(-16 * 60, predictedSecondsFromNow = 300).service
        assertTrue(delayed.isInNowWindow(now.millis))

        delayed.isCancelled = true
        assertFalse(delayed.isInNowWindow(now.millis))
    }

    @Test
    fun `manual Go to Now retains its existing anchor`() {
        viewModel.services.update(listOf(row(-29), row(30)))

        assertEquals(0, viewModel.getStopNowPosition())
        assertEquals(1, viewModel.getFirstNowPosition())
    }

    @Test
    fun `empty results or only departed and frequency rows have no Now anchor`() {
        assertEquals(-1, viewModel.getStopNowPosition())
        viewModel.services.update(listOf(row(-60), row(60, frequencyBased = true)))
        assertEquals(-1, viewModel.getStopNowPosition())
    }

    @Test
    fun `initial Now scroll waits through empty and departed results then runs once`() {
        val selection = TimetableTimeSelection(now.millis, isNow = true, scrollPending = true)
        val initialPosition = { selection.takeInitialScrollPosition(viewModel::getStopNowPosition) }

        assertNull(initialPosition())
        viewModel.services.update(listOf(row(-60)))
        assertNull(initialPosition())
        viewModel.services.update(listOf(row(-60), row(30)))
        assertEquals(1, initialPosition())
        viewModel.services.update(listOf(row(10)))
        assertNull(initialPosition())
    }

    @Test
    fun `manual scrolling cancels the pending Now anchor even after predictions change`() {
        val selection = TimetableTimeSelection(now.millis, isNow = true, scrollPending = true)
        viewModel.services.update(listOf(row(-60)))
        assertNull(selection.takeInitialScrollPosition(viewModel::getStopNowPosition))

        selection.cancelInitialScroll()
        viewModel.services.update(listOf(row(-60, predictedSecondsFromNow = 60)))
        assertNull(selection.takeInitialScrollPosition(viewModel::getStopNowPosition))
    }

    @Test
    fun `Now and custom send distinct API timestamps and background updates do not reload departures`() {
        val requests = mutableListOf<DepartureRequestBody>()
        val api = mockk<DeparturesApi> {
            every { request(any(), capture(requests)) } returns Single.just(DeparturesResponse())
        }
        val repository = DeparturesRepositoryImpl(api, regionService)

        fun response(timestamp: Long) =
            repository.getTimetableEntries(region.name!!, listOf("stop"), null, timestamp, 50)
                .map { emptyList<TimetableEntry>() to Optional<ScheduledStop>(null) }

        every { fetch.executeWithPredictions(any(), any(), any(), any()) } answers { response(lastArg()) }
        every { fetch.execute(any(), any(), any(), any()) } answers { response(lastArg()) }

        viewModel.stop.accept(ScheduledStop().apply { code = "stop" })
        viewModel.serviceTripId.accept("")
        viewModel.startRealtime()
        viewModel.openNow(scroll = true)
        val firstNow = now
        assertEquals(firstNow.millis, viewModel.startTimeRelay.value)

        val customTime = now.plusDays(1).plusHours(4)
        viewModel.onDateChanged.accept(customTime.millis)
        assertEquals(customTime.millis, viewModel.startTimeRelay.value)

        updates.onNext(emptyList())
        assertEquals(0, viewModel.getFirstNowPosition())
        assertEquals(2, requests.size)
        assertEquals(customTime.millis, viewModel.startTimeRelay.value)
        assertEquals(
            listOf(
                firstNow.minusMinutes(15).millis / 1000,
                customTime.millis / 1000
            ),
            requests.map { it.timeInSecs() }
        )
        assertEquals(DateTime(2026, 12, 3, 23, 50, 0, DateTimeZone.UTC).millis / 1000, requests.first().timeInSecs())
        println("Fixture departure request timeStamp values: ${requests.map { it.timeInSecs() }}")
    }

    private fun row(
        scheduledSecondsFromNow: Int,
        predictedSecondsFromNow: Int? = null,
        frequencyBased: Boolean = false
    ): ServiceViewModel {
        val entry = TimetableEntry().apply {
            startTimeInSecs = now.millis / 1000 + scheduledSecondsFromNow
            serviceTime = startTimeInSecs
            predictedSecondsFromNow?.let { realTimeDeparture = (now.millis / 1000 + it).toInt() }
            if (frequencyBased) frequency = 10
        }
        return mockk(relaxed = true) {
            every { service } returns entry
            every { getRealTimeDeparture() } returns realTimeDeparture(entry)
        }
    }
}
