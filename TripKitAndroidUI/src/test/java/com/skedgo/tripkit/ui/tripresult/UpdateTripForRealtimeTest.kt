package com.skedgo.tripkit.ui.tripresult

import com.skedgo.tripkit.TripUpdater
import com.skedgo.tripkit.WheelchairTripRevalidator
import com.skedgo.tripkit.common.model.TransportMode
import com.skedgo.tripkit.common.model.location.Location
import com.skedgo.tripkit.logging.ErrorLogger
import com.skedgo.tripkit.routing.ModeInfo
import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripGroup
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.ui.routingresults.FetchingRealtimeStatusRepository
import com.skedgo.tripkit.ui.routingresults.TripGroupRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.reactivex.Completable
import io.reactivex.Observable
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.Schedulers
import io.reactivex.schedulers.TestScheduler
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

class UpdateTripForRealtimeTest {
    private val scheduler = TestScheduler()
    private val repository = mockk<TripGroupRepository>()
    private val updater = mockk<TripUpdater>(moreInterfaces = arrayOf(WheelchairTripRevalidator::class))
    private val revalidator = updater as WheelchairTripRevalidator
    private lateinit var subject: UpdateTripForRealtime

    @Before fun setup() {
        RxJavaPlugins.setComputationSchedulerHandler { scheduler }
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        subject = UpdateTripForRealtime(repository, mockk<ErrorLogger>(relaxed = true), mockk<FetchingRealtimeStatusRepository>(relaxed = true), updater)
    }
    @After fun teardown() { subject.stop(); RxJavaPlugins.reset() }

    private fun assertReplacement(booking: Boolean) {
        val original = Trip().apply { uuid = "persisted-favorite"; tripId = 17; updateURL = "https://example.test/update"; startTimeInSecs = 100 }
        val updated = Trip().apply { uuid = "new-response-instance"; tripId = 42; startTimeInSecs = 160; updateURL = "https://example.test/next" }
        val group = TripGroup().apply { uuid("group"); setTrips(arrayListOf(original)); displayTripId = original.tripId }
        val replacement = slot<Trip>()
        every { updater.getUpdateAsync(original.updateURL!!) } returns Observable.just(updated)
        every { repository.updateTrip("group", original.uuid, capture(replacement)) } returns Completable.complete()
        if (booking) subject.startForBooking(Observable.just(group)) else subject.start(Observable.just(group))
        scheduler.triggerActions()
        verify(exactly = 1) { repository.updateTrip("group", "persisted-favorite", any()) }
        assertThat(replacement.captured.uuid).isEqualTo("persisted-favorite")
        assertThat(replacement.captured.tripId).isEqualTo(17L)
        assertThat(replacement.captured.startTimeInSecs).isEqualTo(160L)
        assertThat(replacement.captured.updateURL).isEqualTo("https://example.test/next")
    }
    @Test fun `scheduled trip refresh keeps persisted Favorite and navigation identities while updating live data`() = assertReplacement(false)
    @Test fun `booking refresh keeps persisted trip identity as well`() = assertReplacement(true)

    @Test
    fun `refresh accepts an updated wheelchair path and bus timing`() {
        val original = itinerary(TransportMode.ID_WHEEL_CHAIR, "Original wheelchair directions")
        val refreshed = itinerary(TransportMode.ID_WHEEL_CHAIR, "Use the accessible boarding point")
        val updatedBoardingStop = Location(-35.292, 149.133)
        refreshed.segmentList[0].to = updatedBoardingStop
        refreshed.segmentList[1].from = updatedBoardingStop
        refreshed.segmentList[1].startTimeInSecs = 200L
        val committed = slot<Trip>()
        every { repository.updateTrip("group", original.uuid, capture(committed)) } returns Completable.complete()

        startRefresh(original, refreshed)

        val segments = committed.captured.segmentList
        assertThat(segments.map { it.transportModeId }).containsExactly(
            TransportMode.ID_WHEEL_CHAIR, TransportMode.ID_PUBLIC_TRANSPORT, TransportMode.ID_WHEEL_CHAIR
        )
        assertThat(segments[0].to).isSameAs(updatedBoardingStop)
        assertThat(segments[0].notes).isEqualTo("Use the accessible boarding point")
        assertThat(segments[1].startTimeInSecs).isEqualTo(200L)
    }

    @Test
    fun `matching endpoints do not override refreshed mode or accessibility`() {
        val original = itinerary(TransportMode.ID_WHEEL_CHAIR, "Roll")
        original.segmentList.first().wheelchairAccessible = true
        val refreshed = itinerary(TransportMode.ID_WALK, "Walk")
        refreshed.segmentList.first().wheelchairAccessible = false
        val committed = slot<Trip>()
        every { repository.updateTrip("group", original.uuid, capture(committed)) } returns Completable.complete()

        startRefresh(original, refreshed)

        val access = committed.captured.segmentList.first()
        assertThat(access.transportModeId).isEqualTo(TransportMode.ID_WALK)
        assertThat(access.modeInfo?.localIconName).isEqualTo("walk")
        assertThat(access.wheelchairAccessible).isFalse()
        assertThat(access.notes).isEqualTo("Walk")
        assertThat(committed.captured.wheelchairAccessUnconfirmed).isTrue()
        verify(exactly = 0) { revalidator.revalidateWheelchairRoute(any(), any()) }
    }

    @Test
    fun `refresh keeps walking for a walking itinerary`() {
        val original = itinerary(TransportMode.ID_WALK, "Walk")
        val refreshed = itinerary(TransportMode.ID_WALK, "Walk")
        val committed = slot<Trip>()
        every { repository.updateTrip("group", original.uuid, capture(committed)) } returns Completable.complete()

        startRefresh(original, refreshed)

        assertThat(committed.captured.segmentList.first().transportModeId).isEqualTo(TransportMode.ID_WALK)
    }

    @Test
    fun `captured Canberra Walking update is replaced by a separately validated wheelchair route`() {
        val original = itinerary(TransportMode.ID_WHEEL_CHAIR, "Original wheelchair access")
        original.wheelchairRoutingUrl = "https://example.test/v1/routing.json?modes=pt_pub&wheelchair=1&ws=1"
        val walking = itinerary(TransportMode.ID_WALK, "Walk")
        walking.segmentList[1].startTimeInSecs = 1796929380
        walking.segmentList[1].endTimeInSecs = 1796929860
        val validated = itinerary(TransportMode.ID_WHEEL_CHAIR, "Validated wheelchair access")
        validated.segmentList[1].startTimeInSecs = walking.segmentList[1].startTimeInSecs
        validated.segmentList[1].endTimeInSecs = walking.segmentList[1].endTimeInSecs
        val committed = slot<Trip>()
        every { revalidator.revalidateWheelchairRoute(original, walking) } returns Observable.just(validated)
        every { repository.updateTrip("group", original.uuid, capture(committed)) } returns Completable.complete()

        startRefresh(original, walking)

        assertThat(committed.captured).isSameAs(validated)
        assertThat(committed.captured.wheelchairRoutingUrl).isEqualTo(original.wheelchairRoutingUrl)
        assertThat(committed.captured.wheelchairAccessUnconfirmed).isFalse()
        assertThat(committed.captured.segmentList[1].startTimeInSecs).isEqualTo(1796929380L)
    }

    @Test
    fun `unverified Walking update is persisted with an accessibility warning and original requirements`() {
        val original = itinerary(TransportMode.ID_WHEEL_CHAIR, "Roll")
        original.wheelchairRoutingUrl = "https://example.test/v1/routing.json?wheelchair=1"
        val walking = itinerary(TransportMode.ID_WALK, "Walk")
        val committed = slot<Trip>()
        every { revalidator.revalidateWheelchairRoute(original, walking) } returns Observable.empty()
        every { repository.updateTrip("group", original.uuid, capture(committed)) } returns Completable.complete()

        startRefresh(original, walking)

        assertThat(committed.captured).isSameAs(walking)
        assertThat(committed.captured.wheelchairAccessUnconfirmed).isTrue()
        assertThat(committed.captured.wheelchairRoutingUrl).isEqualTo(original.wheelchairRoutingUrl)
    }

    private fun startRefresh(original: Trip, refreshed: Trip) {
        val group = TripGroup().apply {
            uuid("group")
            setTrips(arrayListOf(original))
            displayTripId = original.tripId
        }
        every { updater.getUpdateAsync(original.updateURL!!) } returns Observable.just(refreshed)
        subject.start(Observable.just(group))
        scheduler.triggerActions()
    }

    private fun itinerary(accessMode: String, instruction: String): Trip {
        val origin = Location(-35.300, 149.136)
        val boardingStop = Location(-35.297, 149.132)
        val alightingStop = Location(-35.282, 149.131)
        val destination = Location(-35.279, 149.134)
        fun leg(id: Long, mode: String, start: Location, end: Location) = TripSegment().apply {
            segmentId = id
            transportModeId = mode
            from = start
            to = end
            notes = instruction
            modeInfo = ModeInfo().apply {
                this.id = mode
                localIconName = if (mode == TransportMode.ID_WHEEL_CHAIR) "wheelchair" else "walk"
            }
        }
        return Trip().apply {
            uuid = "canberra"
            tripId = 35
            updateURL = "https://example.test/update"
            segmentList = mutableListOf(
                leg(1, accessMode, origin, boardingStop),
                leg(2, TransportMode.ID_PUBLIC_TRANSPORT, boardingStop, alightingStop),
                leg(3, accessMode, alightingStop, destination)
            )
        }
    }
}
