package com.skedgo.tripkit.ui.timetables

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import com.jakewharton.rxrelay2.PublishRelay
import com.skedgo.TripKit
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.trip.details.viewmodel.OccupancyViewModel
import com.skedgo.tripkit.ui.trip.details.viewmodel.ServiceAlertViewModel
import io.mockk.*
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.TestScheduler
import org.joda.time.DateTimeZone
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Provider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableRowOwnershipTest : MockKTest() {
    @get:Rule val rule = InstantTaskExecutorRule()
    private val chosen = PublishRelay.create<TimetableEntry>()
    private lateinit var owner: TimetableRowOwner
    private var created = 0
    private var rowBase = 0
    private var timerBase = 0
    private var accessBase = 0

    @Before fun setup() {
        initRx()
        RxJavaPlugins.setComputationSchedulerHandler { TestScheduler() }
        mockkObject(TripKit.Companion)
        every { TripKit.getInstance() } returns mockk(relaxed = true)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val realtime = mockk<GetRealtimeText>()
        every { realtime.getWithIsOnTime(any(), any(), any()) } returns Triple("Scheduled", R.color.black1, false)
        rowBase = TimetableRowMetrics.rows.get()
        timerBase = TimetableRowMetrics.countdowns.get()
        accessBase = TimetableRowMetrics.accessibility.get()
        owner = TimetableRowOwner(Provider {
            created++
            ServiceViewModelImpl(context, OccupancyViewModel(context), ServiceAlertViewModel(context),
                mockk(relaxed = true), GetServiceTertiaryText(), realtime, mockk(relaxed = true))
        }, chosen)
    }
    @After fun tearDown() {
        owner.clear()
        assertEquals(rowBase, TimetableRowMetrics.rows.get())
        assertEquals(timerBase, TimetableRowMetrics.countdowns.get())
        assertEquals(accessBase, TimetableRowMetrics.accessibility.get())
        tearDownRx(); unmockkAll()
    }
    private fun entry(id: String, code: String = "central", time: Long = 2000000000) = TimetableEntry().apply {
        serviceTripId = id; stopCode = code; serviceDirection = id; serviceTime = time; startTimeInSecs = time
        searchString = if (id == "Randwick") "Moore Park" else "Martin Place"
    }
    private fun update(query: String = "", vararg entries: TimetableEntry) =
        owner.update(entries.toList(), "", DateTimeZone.UTC, true, 0, query)

    @Test fun `filtered rows are never created and repeated filters release every obsolete subscription`() {
        repeat(10) {
            update("Moore", entry("Randwick"), entry("Tallawong"))
            assertEquals(rowBase + 1, TimetableRowMetrics.rows.get())
            assertEquals(timerBase + 1, TimetableRowMetrics.countdowns.get())
            assertEquals(accessBase + 1, TimetableRowMetrics.accessibility.get())
            update("Martin", entry("Randwick"), entry("Tallawong"))
            assertEquals(rowBase + 1, TimetableRowMetrics.rows.get())
            update("no match", entry("Randwick"), entry("Tallawong"))
            assertEquals(rowBase, TimetableRowMetrics.rows.get())
            assertEquals(timerBase, TimetableRowMetrics.countdowns.get())
            assertEquals(accessBase, TimetableRowMetrics.accessibility.get())
        }
        assertEquals(20, created)
    }
    @Test fun `realtime refresh and resume reuse concrete rows without increasing subscriptions`() {
        val first = update("", entry("Randwick"), entry("Tallawong"))
        repeat(10) {
            owner.setActive(false)
            assertEquals(timerBase, TimetableRowMetrics.countdowns.get())
            owner.setActive(true)
            val next = update("", entry("Randwick"), entry("Tallawong"))
            assertSame(first[0], next[0]); assertSame(first[1], next[1])
            assertEquals(timerBase + 2, TimetableRowMetrics.countdowns.get())
            assertEquals(accessBase + 2, TimetableRowMetrics.accessibility.get())
        }
        assertEquals(2, created)
    }
    @Test fun `list reorder keeps click sender aligned with displayed direction`() {
        val taps = chosen.test()
        update("", entry("Randwick"), entry("Tallawong"))
        val next = update("", entry("Tallawong"), entry("Randwick"))
        next.forEach { row ->
            row.onItemClick.perform()
            assertEquals(row.tertiaryText.value, taps.values().last().serviceDirection)
            assertEquals(row.service.serviceTripId, taps.values().last().serviceTripId)
        }
    }
    @Test fun `parent platforms and repeated visits retain distinct identities while prediction changes do not change keys`() {
        val a = entry("T4", "central24", 2000000000)
        val b = entry("T4", "central25", 2000000000)
        val c = entry("T4", "central24", 2000000300)
        assertEquals(3, update("", a, b, c).size)
        val key = a.departureKey()
        a.startTimeInSecs += 120
        assertEquals(key, a.departureKey())
    }
    @Test fun `a parent station prediction must match the concrete departure platform`() {
        val selected = entry("T4", "central24")
        val wrong = com.skedgo.tripkit.routing.RealTimeVehicle().apply { serviceTripId = "T4"; startStopCode = "central25" }
        val generic = com.skedgo.tripkit.routing.RealTimeVehicle().apply { serviceTripId = "T4" }
        val exact = com.skedgo.tripkit.routing.RealTimeVehicle().apply { serviceTripId = "T4"; startStopCode = "central24" }
        assertSame(exact, selected.matchingRealtimeVehicle(listOf(wrong, generic, exact)))
        assertNull(selected.matchingRealtimeVehicle(listOf(wrong)))
    }
    @Test fun `missing trip ids cannot merge Randwick and Tallawong at the same station and time`() {
        val randwick = entry("Randwick").apply { serviceTripId = null; serviceNumber = "L2" }
        val tallawong = entry("Tallawong").apply { serviceTripId = null; serviceNumber = "M1" }
        assertEquals(2, update("", randwick, tallawong).size)
    }

}
