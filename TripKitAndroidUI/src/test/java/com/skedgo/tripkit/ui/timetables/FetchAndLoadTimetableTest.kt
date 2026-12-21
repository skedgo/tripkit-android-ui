package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.database.timetables.ServiceAlertMapper
import com.skedgo.tripkit.data.database.timetables.ServiceAlertsDao
import com.skedgo.tripkit.ui.data.CursorToServiceConverter
import com.skedgo.tripkit.ui.model.ServiceDetailDeparture
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.provider.TimetableProvider
import com.skedgo.tripkit.ui.utils.Optional
import io.mockk.*
import io.reactivex.Observable
import io.reactivex.Single
import io.reactivex.observers.TestObserver
import org.amshove.kluent.internal.assertEquals
import org.junit.Before
import org.junit.Test
import skedgo.tripgo.data.timetables.ParentStopDao

class FetchAndLoadTimetableTest {

    private lateinit var fetchAndLoadTimetable: FetchAndLoadTimetable
    private val converter: CursorToServiceConverter = mockk()
    private val parentStopDao: ParentStopDao = mockk()
    private val serviceAlertsDao: ServiceAlertsDao = mockk()
    private val serviceAlertsMapper: ServiceAlertMapper = mockk()
    private val context: Context = mockk(relaxed = true)
    private val fetchTimetable: FetchTimetable = mockk()
    private val cursor: Cursor = mockk(relaxed = true)

    private val embarkationStopCodes = listOf("StopA")
    private val disembarkationStopCodes = listOf("StopB")
    private val region: Region = mockk()
    private val startTimeInSecs = 1234567890L

    private val expectedTimetableEntries = listOf(mockk<TimetableEntry>(relaxed = true))
    private val expectedParentStop: Optional<ScheduledStop> = Optional(mockk {
        every { code } returns "StopA"
    })

    @Before
    fun setup() {
        fetchAndLoadTimetable = FetchAndLoadTimetable(
            converter, parentStopDao, serviceAlertsDao,
            serviceAlertsMapper, context, fetchTimetable
        )

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)

        TimetableProvider.SCHEDULED_SERVICES_URI = Uri.parse("content://com.skedgo.tripkit.timetable/scheduled_services")

        every { fetchTimetable.execute(any(), any(), any(), any()) } returns
            Single.just(Pair(expectedTimetableEntries, expectedParentStop))

        every { parentStopDao.getChildrenStops(any()) } returns
            Observable.just(listOf(mockk { every { childrenStopCode } returns "StopA" }))

        every { context.contentResolver.query(any(), any(), any(), any(), any()) } returns mockk {
            every { count } returns 1
            every { moveToPosition(any()) } returns true
            every { close() } just Runs
        }

        every { expectedTimetableEntries[0].alerts = any() } just Runs

        every { serviceAlertsDao.getAlertForService(any()) } returns Single.just(emptyList())

        every { converter.apply(any()) } returns mockk(relaxed = true)
    }

    @Test
    fun `execute should fetch and load timetable successfully`() {
        val testObserver: TestObserver<Pair<List<TimetableEntry>, Optional<ScheduledStop>>> =
            fetchAndLoadTimetable.execute(embarkationStopCodes, disembarkationStopCodes, region, startTimeInSecs)
                .test()

        // Ensure at least one value is emitted
        assert(testObserver.values().isNotEmpty()) { "Expected at least one value, but got none!" }

        // Validate emitted result
        testObserver.assertComplete()
        assertEquals(true, expectedTimetableEntries.isNotEmpty())
    }
    @Test
    fun `cached timetable row keeps its existing status and carries raw inputs for service detail`() {
        val boarding = mockk<ScheduledStop> {
            every { wheelchairAccessible } returns false
        }
        val departure = ServiceDetailDeparture(true, "platform", boarding, null)
        val fetched = TimetableEntry().apply {
            serviceTripId = "trip"
            serviceTime = this@FetchAndLoadTimetableTest.startTimeInSecs
            this.serviceDetailDeparture = departure
        }
        val cached = TimetableEntry().apply {
            serviceTripId = "trip"
            serviceTime = this@FetchAndLoadTimetableTest.startTimeInSecs
            stopCode = "StopA"
            wheelchairAccessible = true
        }
        every { fetchTimetable.execute(any(), any(), any(), any()) } returns
            Single.just(listOf(fetched) to expectedParentStop)
        every { converter.apply(any()) } returns cached

        val row = fetchAndLoadTimetable.execute(
            embarkationStopCodes, disembarkationStopCodes, region, startTimeInSecs
        ).blockingGet().first.single()

        assertEquals(true, row.wheelchairAccessible)
        assertEquals(departure, row.serviceDetailDeparture)
    }

    @Test
    fun `parent alias cannot replace the selected departure platform during deduplication`() {
        val alias = TimetableEntry().apply { serviceTripId = "trip"; stopCode = "StopA" }
        val platform = TimetableEntry().apply { serviceTripId = "trip"; stopCode = "platform" }
        every { context.contentResolver.query(any(), any(), any(), any(), any()) } returns mockk {
            every { count } returns 2
            every { moveToPosition(any()) } returns true
            every { close() } just Runs
        }
        every { converter.apply(any()) } returnsMany listOf(alias, platform)
        val result = fetchAndLoadTimetable.execute(embarkationStopCodes, disembarkationStopCodes, region, startTimeInSecs)
            .blockingGet().first
        assertEquals(1, result.size)
        assertEquals("platform", result.single().stopCode)
    }

    @Test
    fun `Now keeps the API estimate on the matching concrete cached departure`() {
        val apiRow = TimetableEntry().apply {
            serviceTripId = "trip"
            stopCode = "StopA"
            startStop = ScheduledStop().apply { code = "platform" }
            startTimeInSecs = this@FetchAndLoadTimetableTest.startTimeInSecs - 300
            realTimeDeparture = (startTimeInSecs + 600).toInt()
        }
        val cachedRow = TimetableEntry().apply {
            serviceTripId = "trip"
            stopCode = "platform"
            startTimeInSecs = apiRow.startTimeInSecs
        }
        every { fetchTimetable.execute(any(), any(), any(), any()) } returns
            Single.just(listOf(apiRow) to expectedParentStop)
        every { converter.apply(any()) } returns cachedRow

        val (rows, _) = fetchAndLoadTimetable.executeWithPredictions(
            embarkationStopCodes, null, region, startTimeInSecs
        ).blockingGet()

        assertEquals("platform", rows.single().stopCode)
        assertEquals(apiRow.realTimeDeparture.toLong(), realTimeDeparture(rows.single()))
        verify {
            context.contentResolver.query(
                TimetableProvider.SCHEDULED_SERVICES_URI,
                null,
                any(),
                match { it.first() == (apiRow.startTimeInSecs - 1).toString() },
                any()
            )
        }
    }

}