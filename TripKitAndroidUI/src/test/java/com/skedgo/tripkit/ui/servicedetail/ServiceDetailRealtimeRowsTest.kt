package com.skedgo.tripkit.ui.servicedetail

import android.provider.Settings
import com.skedgo.tripkit.ui.R
import com.skedgo.TripKit
import com.skedgo.tripkit.ServiceResponse
import com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.datetime.PrintTime
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.servicedetail.ServiceDetailRepository
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.timetables.GetRealtimeText
import io.mockk.*
import io.reactivex.Observable
import com.google.android.gms.maps.model.MarkerOptions
import com.skedgo.tripkit.common.model.stop.StopType
import com.skedgo.tripkit.ui.map.servicestop.ServiceStopMapViewModel
import com.skedgo.tripkit.ui.map.servicestop.ServiceStopMarkerCreator
import com.skedgo.tripkit.ui.model.StopInfo
import com.skedgo.tripkit.ui.realtime.RealTimeChoreographerViewModel
import com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate
import com.skedgo.tripkit.ui.realtime.ServiceStopPrediction
import io.reactivex.Single
import io.reactivex.schedulers.TestScheduler
import io.reactivex.android.plugins.RxAndroidPlugins
import io.reactivex.Flowable
import io.reactivex.subjects.PublishSubject
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import javax.inject.Provider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceDetailRealtimeRowsTest : MockKTest() {
    private val context get() = RuntimeEnvironment.getApplication()
    private val timezone = DateTimeZone.UTC
    private val scheduled = DateTime.now(timezone).plusDays(1).withTime(12, 45, 0, 0).millis / 1000
    private val updates = PublishSubject.create<Pair<TimetableEntry, List<RealTimeVehicle>>>()
    private val regions: RegionService = mockk()
    private val repository: ServiceDetailRepository = mockk()
    private lateinit var viewModel: ServiceDetailViewModel
    private lateinit var selected: TimetableEntry

    @Before fun setUp() {
        initRx()
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        mockkObject(TripKit.Companion)
        every { TripKit.getInstance() } returns mockk(relaxed = true)
        val region: Region = mockk(relaxed = true)
        every { region.timezone } returns timezone.id
        every { regions.getRegionByLocationAsync(any()) } returns Observable.just(region)
        every { repository.getService(any<List<String>>(), any(), any(), any(), any(), any(), any(), any()) } returns Observable.never()
        val printer: PrintTime = mockk()
        every { printer.execute(any()) } answers { Flowable.just(firstArg<DateTime>().toString("HH:mm")) }
        val formatter = GetStopTimeDisplayText(regions, printer)
        viewModel = ServiceDetailViewModel(context, regions, repository, com.skedgo.tripkit.ui.trip.details.viewmodel.OccupancyViewModel(context),
            Provider { ServiceDetailItemViewModel(formatter) }, mockk(relaxed = true),
            GetRealtimeText(context, mockk(relaxed = true)))
        selected = entry()
        viewModel.setup(ScheduledStop().apply { code = "209592" }, selected)
        viewModel.bindRealtimeHeader(updates)
    }

    @After fun tearDown() { viewModel.onCleared(); tearDownRx(); unmockkAll() }

    private fun entry(id: String = "2146889") = TimetableEntry().apply {
        serviceTripId = id; serviceName = "Manly via North Head"; serviceDirection = serviceName
        stopCode = "209592"; startTimeInSecs = scheduled; serviceTime = scheduled
        realTimeStatus = RealTimeStatus.IS_REAL_TIME
    }
    private fun stop(code: String = "209592", time: Long = scheduled) = ServiceStop().apply {
        this.code = code; name = "Stuart St opp Cove Ave"; setDepartureSecs(time)
    }
    private fun rows(vararg stops: ServiceStop) {
        val response: ServiceResponse = mockk()
        every { response.shapes() } returns listOf(mockk {
            every { this@mockk.stops } returns stops.toList()
            every { serviceColor.color } returns android.graphics.Color.BLUE
            every { isTravelled } returns true
        })
        viewModel.processResponse(response, "209592")
    }
    private fun vehicle(time: Long = scheduled, code: String? = "209592", id: String = selected.serviceTripId!!) = RealTimeVehicle().apply {
        serviceTripId = id; startStopCode = code; arriveAtStartStopTime = time
    }
    private fun emit(vararg vehicles: RealTimeVehicle) { updates.onNext(selected to vehicles.toList()) }
    private fun row(index: Int = 0) = viewModel.items.get()!![index]

    @Test fun `route 161 row follows 1245 to 1247 to 1248 without reopening`() {
        val original = stop()
        rows(original)
        emit(vehicle())
        assertEquals("12:45", row().scheduledTime.get())
        emit(vehicle(scheduled + 120))
        assertEquals("12:47", row().scheduledTime.get())
        emit(vehicle(scheduled + 180))
        assertEquals("12:48", row().scheduledTime.get())
        assertEquals(scheduled, original.departureSecs())
        assertEquals(scheduled, selected.startTimeInSecs)
    }
    @Test fun `scheduled only preserves original arrival and departure`() {
        val original = stop().apply { arrivalTime = scheduled - 30 }
        rows(original)
        emit()
        assertEquals("12:44\n12:45", row().scheduledTime.get())
        assertEquals(scheduled, row().originalDepartureSecs)
        assertEquals(scheduled - 30, row().originalArrivalSecs)
        assertNull(row().predictedTimeSecs)
    }
    @Test fun `early prediction displays effective time`() {
        rows(stop()); emit(vehicle(scheduled - 120))
        assertEquals("12:43", row().scheduledTime.get())
    }
    @Test fun `on time prediction is retained separately`() {
        rows(stop()); emit(vehicle(scheduled + 24))
        assertEquals("12:45", row().scheduledTime.get())
        assertEquals(scheduled + 24, row().predictedTimeSecs)
    }
    private fun invalid(time: Long?) {
        rows(stop()); emit(vehicle(scheduled + 120))
        assertEquals("12:47", row().scheduledTime.get())
        if (time == null) emit() else emit(vehicle(time))
        assertEquals("12:45", row().scheduledTime.get())
        assertNull(row().predictedTimeSecs)
    }
    @Test fun `null prediction falls back after realtime`() = invalid(null)
    @Test fun `zero prediction falls back after realtime`() = invalid(0)
    @Test fun `sentinel prediction falls back after realtime`() = invalid(-1)
    @Test fun `location only carrier stays scheduled`() {
        rows(stop()); emit(vehicle(-1).apply { location = com.skedgo.tripkit.common.model.location.Location() })
        assertEquals("12:45", row().scheduledTime.get())
    }
    @Test fun `wrong stop and wrong service cannot supply prediction`() {
        rows(stop()); emit(vehicle(scheduled + 120, "other"), vehicle(scheduled + 180, id = "old"))
        assertEquals("12:45", row().scheduledTime.get())
    }
    @Test fun `duplicate names and intermediate rows do not inherit selected delay`() {
        rows(stop(), stop("different", scheduled + 60))
        val originalRows = viewModel.items.get()
        emit(vehicle(scheduled + 120))
        assertEquals("12:47", row().scheduledTime.get())
        assertEquals("12:46", row(1).scheduledTime.get())
        assertSame(originalRows, viewModel.items.get())
    }
    @Test fun `parent and child codes are not aliases`() {
        rows(stop("parent"), stop("209592"))
        emit(vehicle(scheduled + 120))
        assertEquals("12:45", row().scheduledTime.get())
        assertEquals("12:47", row(1).scheduledTime.get())
        emit(vehicle(scheduled + 180, "parent"))
        assertEquals("12:45", row().scheduledTime.get())
        assertEquals("12:45", row(1).scheduledTime.get())
    }
    @Test fun `repeated stop code selects only original scheduled visit`() {
        rows(stop(time = scheduled - 600), stop(), stop(time = scheduled + 600))
        emit(vehicle(scheduled + 120))
        assertEquals("12:35", row().scheduledTime.get())
        assertEquals("12:47", row(1).scheduledTime.get())
        assertEquals("12:55", row(2).scheduledTime.get())
    }
    @Test fun `ambiguous repeated visit is left scheduled`() {
        rows(stop(), stop())
        emit(vehicle(scheduled + 120))
        assertEquals("12:45", row().scheduledTime.get())
        assertEquals("12:45", row(1).scheduledTime.get())
    }
    @Test fun `service switch rejects old emission and retains new prediction`() {
        val old = selected
        rows(stop()); emit(vehicle(scheduled + 120))
        selected = entry("new-service")
        viewModel.setup(ScheduledStop().apply { code = "209592" }, selected)
        rows(stop())
        updates.onNext(old to listOf(vehicle(scheduled + 180, id = old.serviceTripId!!)))
        assertEquals("12:45", row().scheduledTime.get())
        emit(vehicle(scheduled - 120))
        assertEquals("12:43", row().scheduledTime.get())
    }
    @Test fun `realtime arriving before service rows is applied when rows load`() {
        emit(vehicle(scheduled + 180)); rows(stop())
        assertEquals("12:48", row().scheduledTime.get())
    }
    @Test fun `entry departure prediction has same precedence as header`() {
        rows(stop()); selected.realTimeDeparture = (scheduled + 120).toInt()
        emit(vehicle(0))
        assertEquals("12:47", row().scheduledTime.get())
        assertTrue(viewModel.secondaryText.get()!!.contains("12:47"))
        emit(vehicle(scheduled + 180))
        assertEquals("12:48", row().scheduledTime.get())
        assertTrue(viewModel.secondaryText.get()!!.contains("12:48"))
        selected.realTimeDeparture = -1; emit()
        assertEquals("12:45", row().scheduledTime.get())
    }
    @Test fun `identified endpoint arrival updates independently without propagating delay`() {
        selected.endStopCode = "destination"; selected.endTimeInSecs = scheduled + 600
        val destination = stop("destination", 0).apply { arrivalTime = scheduled + 600 }
        rows(stop(), stop("intermediate", scheduled + 300), destination)
        emit(vehicle(scheduled + 120).apply { endStopCode = "destination"; arriveAtEndStopTime = scheduled + 660 })
        assertEquals("12:47", row().scheduledTime.get())
        assertEquals("12:50", row(1).scheduledTime.get())
        assertEquals("12:56", row(2).scheduledTime.get())
        assertEquals(scheduled + 600, destination.arrivalTime)
        emit(vehicle(scheduled + 180).apply { endStopCode = "wrong-end"; arriveAtEndStopTime = scheduled + 780 })
        assertEquals("12:48", row().scheduledTime.get())
        assertEquals("12:55", row(2).scheduledTime.get())
    }
    @Test fun `arrival row does not consume a departure prediction`() {
        rows(stop(time = 0).apply { arrivalTime = scheduled })
        emit(vehicle(scheduled + 120))
        assertEquals("12:45", row().scheduledTime.get())
    }
    @Test fun `end prediction does not replace a row displaying departure`() {
        selected.endStopCode = "destination"; selected.endTimeInSecs = scheduled + 600
        rows(stop("destination", scheduled + 630).apply { arrivalTime = scheduled + 600 })
        emit(vehicle().apply { endStopCode = "destination"; arriveAtEndStopTime = scheduled + 720 })
        assertEquals("12:55", row().scheduledTime.get())
    }
    @Test fun `raw identified end arrival falls back when removed`() {
        selected.endStopCode = "destination"; selected.endTimeInSecs = scheduled + 600
        rows(stop("destination", 0).apply { arrivalTime = scheduled + 600 })
        selected.realTimeArrival = (scheduled + 660).toInt(); emit()
        assertEquals("12:56", row().scheduledTime.get())
        selected.realTimeArrival = -1; emit()
        assertEquals("12:55", row().scheduledTime.get())
    }
    @Test fun `unbind rebind and clear keep one shared observer and stop row changes`() {
        rows(stop())
        var active = 0
        val counted = updates.doOnSubscribe { active++ }.doFinally { active-- }
        viewModel.bindRealtimeHeader(counted); viewModel.bindRealtimeHeader(counted)
        assertEquals(1, active)
        emit(vehicle(scheduled + 120))
        viewModel.unbindRealtimeHeader(); assertEquals(0, active)
        emit(vehicle(scheduled + 180)); assertEquals("12:47", row().scheduledTime.get())
        viewModel.bindRealtimeHeader(counted); assertEquals(1, active)
        emit(vehicle(scheduled + 180)); assertEquals("12:48", row().scheduledTime.get())
        viewModel.onCleared(); assertEquals(0, active)
        emit(vehicle(scheduled - 120)); assertEquals("12:48", row().scheduledTime.get())
    }
    @Test fun `delayed old service response cannot replace new service rows`() {
        val oldResponse = PublishSubject.create<ServiceResponse>()
        every { repository.getService(any<List<String>>(), any(), any(), any(), any(), any(), any(), any()) } returns oldResponse
        viewModel.setup(ScheduledStop().apply { code = "209592" }, selected)
        assertTrue(oldResponse.hasObservers())
        every { repository.getService(any<List<String>>(), any(), any(), any(), any(), any(), any(), any()) } returns Observable.never()
        selected = entry("new-service")
        viewModel.setup(ScheduledStop().apply { code = "209592" }, selected)
        assertFalse(oldResponse.hasObservers())
        rows(stop()); emit(vehicle(scheduled + 180))
        val old: ServiceResponse = mockk(relaxed = true)
        oldResponse.onNext(old)
        assertEquals("12:48", row().scheduledTime.get())
    }

    @Test fun `header pin and row share one producer and agree through updates and fallback`() {
        val original = stop().apply { type = StopType.BUS }
        rows(original)
        val source = PublishSubject.create<List<RealTimeVehicle>>()
        val fetch: FetchAndLoadServices = mockk()
        val text: GetStopDisplayText = mockk()
        val realtime: RealTimeChoreographerViewModel = mockk()
        val creator: ServiceStopMarkerCreator = mockk()
        var pinTime = 0L
        every { fetch.load(any(), any()) } returns Single.just(listOf(StopInfo(1, null, false, original, 0, false)) to emptyList())
        every { text.execute(any()) } answers { Observable.just(firstArg<ServiceStop>().departureSecs().toString()) }
        every { realtime.getServiceUpdates(any(), any()) } returns source.map { vehicles ->
            com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(selected.serviceTripId!!,
                vehicles.map { com.skedgo.tripkit.ui.realtime.ServiceStopPrediction(it.startStopCode ?: selected.startStopCode!!, departure = it.arriveAtStartStopTime) },
                vehicles.firstOrNull())
        }
        every { creator.toMarkerOptions(any(), any(), any()) } answers {
            pinTime = firstArg<StopInfo>().stop.departureSecs()
            mockk<MarkerOptions>()
        }
        val map = ServiceStopMapViewModel(mockk(), fetch, regions, text)
        map.realtimeViewModel = realtime
        map.serviceStopMarkerCreator = creator
        val draw = map.drawStops.test()
        viewModel.bindRealtimeHeader(map.realtimeServiceUpdates)
        map.service.accept(selected)
        map.stop.accept(ScheduledStop().apply { code = "209592"; type = StopType.BUS })
        try {
            for ((delta, display) in listOf(0L to "12:45", 120L to "12:47", 180L to "12:48", -120L to "12:43")) {
                source.onNext(listOf(vehicle(scheduled + delta)))
                assertEquals(scheduled + delta, pinTime)
                assertEquals(display, row().scheduledTime.get())
                assertTrue(viewModel.secondaryText.get()!!.contains(display))
            }
            source.onNext(emptyList())
            assertEquals(scheduled, pinTime)
            assertEquals("12:45", row().scheduledTime.get())
            assertTrue(viewModel.secondaryText.get()!!.contains("12:45"))
            verify(exactly = 1) { realtime.getServiceUpdates(any(), any()) }
            draw.assertNoErrors()
        } finally { draw.dispose(); map.onCleared() }
    }
    @Test fun `queued update is ignored after service switch and row updates on main scheduler`() {
        rows(stop())
        val main = TestScheduler()
        RxAndroidPlugins.setMainThreadSchedulerHandler { main }
        viewModel.bindRealtimeHeader(updates)
        val oldRow = row()
        emit(vehicle(scheduled + 120))
        assertEquals("12:45", oldRow.scheduledTime.get())
        selected = entry("new-service")
        viewModel.setup(ScheduledStop().apply { code = "209592" }, selected)
        main.triggerActions()
        rows(stop()); main.triggerActions()
        assertEquals("12:45", oldRow.scheduledTime.get())
        assertEquals("12:45", row().scheduledTime.get())
        emit(vehicle(scheduled + 180))
        assertEquals("12:45", row().scheduledTime.get())
        main.triggerActions()
        assertEquals("12:48", row().scheduledTime.get())
    }
    @Test fun `row uses existing region timezone for prediction and fallback`() {
        val region: Region = mockk(relaxed = true)
        every { region.timezone } returns "+11:00"
        every { regions.getRegionByLocationAsync(any()) } returns Observable.just(region)
        rows(stop())
        assertEquals("23:45", row().scheduledTime.get())
        emit(vehicle(scheduled + 120))
        assertEquals("23:47", row().scheduledTime.get())
        emit()
        assertEquals("23:45", row().scheduledTime.get())
    }

    @Test fun `stop times use iOS rounded minute tolerance and service realtime availability`() {
        rows(stop(), stop("intermediate", scheduled + 300))
        val nameColor = row().stopNameColor.get()
        for (delta in listOf(-119L, -60L, 0L, 59L, 119L, 120L, 180L, -120L)) {
            emit(vehicle(scheduled + delta))
            val minuteDelta = (scheduled + delta) / 60 - scheduled / 60
            val expected = if (kotlin.math.abs(minuteDelta) <= 1) R.color.tripKitSuccess else R.color.tripKitWarning
            assertEquals("delta=$delta", androidx.core.content.ContextCompat.getColor(context, expected), row().scheduledTimeTextColor.get())
            assertEquals(nameColor, row().stopNameColor.get())
            assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitSuccess), row(1).scheduledTimeTextColor.get())
            assertEquals("12:50", row(1).scheduledTime.get())
        }
        emit()
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitSuccess), row().scheduledTimeTextColor.get())
        selected.realTimeStatus = RealTimeStatus.CAPABLE
        emit()
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.black1), row().scheduledTimeTextColor.get())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.black1), row(1).scheduledTimeTextColor.get())
    }

    @Test fun `incoming stop stays muted even with an identified prediction`() {
        rows(stop("before", scheduled - 300), stop())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.black1), row().scheduledTimeTextColor.get())
        emit(vehicle(scheduled + 120))
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.black1), row().scheduledTimeTextColor.get())
    }

    @Test fun `information is always expanded and cannot be collapsed`() {
        assertTrue(viewModel.isExpandableMenuExpanded.get())
        viewModel.onExpandMenuClick.perform()
        assertTrue(viewModel.isExpandableMenuExpanded.get())
    }

    @Test fun `vehicle timestamp is shown without location or occupancy and clears with missing data`() {
        emit(vehicle().apply { lastUpdateTime = System.currentTimeMillis() / 1000 - 55 })
        assertTrue(viewModel.showExpandableMenu.get())
        assertTrue(viewModel.lastUpdatedText.get().orEmpty().contains("55"))
        emit()
        assertTrue(viewModel.lastUpdatedText.get().isNullOrEmpty())
    }

    @Test fun `age ticks once while active resets on fresh data and resumes from clock`() {
        val scheduler = TestScheduler()
        var now = 1_700_000_000_000L
        viewModel.startInformationAge(scheduler) { now }
        viewModel.startInformationAge(scheduler) { now }
        emit(vehicle().apply { lastUpdateTime = now / 1000 - 55 })
        scheduler.triggerActions()
        assertTrue(viewModel.lastUpdatedText.get()!!.contains("55 seconds ago"))
        now += 1000
        scheduler.advanceTimeBy(1, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(viewModel.lastUpdatedText.get()!!.contains("56 seconds ago"))
        emit(vehicle().apply { lastUpdateTime = now / 1000 - 2 })
        scheduler.triggerActions()
        assertTrue(viewModel.lastUpdatedText.get()!!.contains("2 seconds ago"))
        viewModel.stopInformationAge()
        now += 10_000
        scheduler.advanceTimeBy(10, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(viewModel.lastUpdatedText.get()!!.contains("2 seconds ago"))
        viewModel.startInformationAge(scheduler) { now }
        scheduler.triggerActions()
        assertTrue(viewModel.lastUpdatedText.get()!!.contains("12 seconds ago"))
        emit()
        scheduler.triggerActions()
        assertEquals("", viewModel.lastUpdatedText.get())
        viewModel.onCleared()
        now += 1000
        scheduler.advanceTimeBy(1, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("", viewModel.lastUpdatedText.get())
    }

    @Test fun `age formatting handles missing future timestamp units and locale`() {
        val now = 1_700_000_000_000L
        assertEquals("", ServiceInformationAge.format(context, 0, now))
        assertEquals("", ServiceInformationAge.format(context, -1, now))
        assertTrue(ServiceInformationAge.format(context, now / 1000 + 10, now).contains("0 seconds ago"))
        assertEquals(ServiceInformationAge.format(context, now / 1000 - 55, now), ServiceInformationAge.format(context, now - 55_000, now))
        assertTrue(ServiceInformationAge.format(context, now / 1000 - 60, now).contains("1 minute ago"))
        assertTrue(ServiceInformationAge.format(context, now / 1000 - 3600, now).contains("1 hour ago"))
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(java.util.Locale.FRENCH)
        val french = context.createConfigurationContext(config)
        assertTrue(ServiceInformationAge.format(french, now / 1000 - 55, now).contains("il y a 55 secondes"))
    }

    @Test fun `cancelled stop time is error colour while incoming stays muted`() {
        rows(stop("before", scheduled - 300), stop())
        selected.isCancelled = true
        emit(vehicle())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitError), row(1).scheduledTimeTextColor.get())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.black1), row().scheduledTimeTextColor.get())
    }

    @Test fun `rendered information has no empty container and displays timestamp without occupancy`() {
        val themed = android.view.ContextThemeWrapper(context, R.style.AppTheme)
        val binding = com.skedgo.tripkit.ui.databinding.ServiceDetailFragmentContentBinding.inflate(android.view.LayoutInflater.from(themed))
        binding.viewModel = viewModel
        binding.executePendingBindings()
        assertEquals(android.view.View.GONE, binding.motionLayout.visibility)
        emit(vehicle().apply { lastUpdateTime = System.currentTimeMillis() / 1000 - 55 })
        binding.executePendingBindings()
        assertEquals(android.view.View.VISIBLE, binding.motionLayout.visibility)
        assertEquals(android.view.View.VISIBLE, binding.expandedDetailsColumn.visibility)
        assertEquals(android.view.View.VISIBLE, binding.tvLastUpdatedLabel.visibility)
        emit()
        binding.executePendingBindings()
        assertEquals(android.view.View.GONE, binding.motionLayout.visibility)
        assertEquals(android.view.View.GONE, binding.tvLastUpdatedLabel.visibility)
    }

    @Test fun `standalone information stays above the full-height stop viewport`() {
        mockkObject(com.skedgo.tripkit.ui.TripKitUI.Companion)
        every { com.skedgo.tripkit.ui.TripKitUI.getInstance() } returns mockk(relaxed = true)
        val themed = android.view.ContextThemeWrapper(context, R.style.AppTheme)
        val binding = com.skedgo.tripkit.ui.databinding.ServiceDetailFragmentBinding.inflate(
            android.view.LayoutInflater.from(themed)
        )
        binding.viewModel = viewModel
        binding.placeInformationAboveStops()
        binding.content.occupancyList.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            context, androidx.recyclerview.widget.RecyclerView.HORIZONTAL, false
        )

        fun viewportHeight(sheetHeight: Int): Int {
            binding.executePendingBindings()
            val exact = android.view.View.MeasureSpec.EXACTLY
            binding.root.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(400, exact),
                android.view.View.MeasureSpec.makeMeasureSpec(sheetHeight, exact)
            )
            binding.root.layout(0, 0, 400, sheetHeight)
            assertEquals(sheetHeight, binding.content.root.bottom)
            assertEquals(binding.serviceInformation.bottom, binding.content.root.top)
            return binding.content.root.height
        }

        val withoutInfo = viewportHeight(420)
        assertEquals(0, binding.serviceInformation.height)
        assertEquals(android.view.View.GONE, binding.content.details.visibility)
        val accessibleEntry = selected.apply {
            wheelchairAccessible = false
            startPlatform = "1"
            serviceDirection = "Central"
        }
        viewModel.setup(ScheduledStop().apply { code = "209592" }, accessibleEntry)
        emit(vehicle().apply {
            lastUpdateTime = System.currentTimeMillis() / 1000 - 55
            components = listOf(listOf(com.skedgo.tripkit.routing.ImmutableVehicleComponent.builder()
                .occupancy("MANY_SEATS_AVAILABLE").build()))
        })
        val partial = viewportHeight(420)
        assertEquals(binding.serviceInformation, binding.content.motionLayout.parent)
        assertEquals("1 ⋅ Central", binding.stopName.text.toString())
        assertEquals(android.view.View.GONE, binding.content.details.visibility)
        assertEquals(android.view.View.VISIBLE, binding.content.wheelchairLabel.visibility)
        assertEquals(android.view.View.VISIBLE, binding.content.occupancyLabel.visibility)
        assertEquals(android.view.View.VISIBLE, binding.content.tvLastUpdatedLabel.visibility)
        assertTrue(binding.content.occupancyLabel.text.isNotBlank())
        assertEquals(binding.serviceInformation.height, withoutInfo - partial)
        assertEquals(400, viewportHeight(820) - partial)
    }

    @Test fun `fresh realtime occupancy replaces previous data and missing vehicle clears it`() {
        emit(vehicle().apply { components = listOf(listOf(com.skedgo.tripkit.routing.ImmutableVehicleComponent.builder().occupancy("MANY_SEATS_AVAILABLE").build())) })
        assertTrue(viewModel.showOccupancyInfo.get())
        val before = viewModel.occupancyViewModel.occupancyText.get()
        emit(vehicle().apply { components = listOf(listOf(com.skedgo.tripkit.routing.ImmutableVehicleComponent.builder().occupancy("STANDING_ROOM_ONLY").build())) })
        assertTrue(viewModel.showOccupancyInfo.get())
        assertNotEquals(before, viewModel.occupancyViewModel.occupancyText.get())
        emit()
        assertFalse(viewModel.showOccupancyInfo.get())
        assertNull(viewModel.occupancyViewModel.occupancyText.get())
    }

    @Test
    @Config(sdk = [23])
    fun `vehicle age remains supported at the published UI SDK minimum API`() {
        val now = 1_700_000_000_000L
        assertTrue(ServiceInformationAge.format(context, now / 1000 - 55, now).contains("55 seconds ago"))
        assertEquals("", ServiceInformationAge.format(context, 0, now))
    }

    @Test fun `concrete platform prediction wins over a generic carrier in header and selected row`() {
        rows(stop())
        emit(vehicle(scheduled + 180, null), vehicle(scheduled + 120))
        assertEquals(scheduled + 120, row().predictedTimeSecs)
        assertTrue(viewModel.secondaryText.get().orEmpty().contains("12:47"))
    }

    @Test fun `different arrival and departure display both as on iOS`() {
        rows(stop().apply { arrivalTime = scheduled - 60 })
        assertEquals("12:44\n12:45", row().scheduledTime.get())
    }
    @Test fun `same arrival and departure minute displays a single time`() {
        rows(stop().apply { arrivalTime = scheduled })
        assertEquals("12:45", row().scheduledTime.get())
        row().setRealTimes(StopRealTimes(scheduled + 120, scheduled + 150))
        assertEquals("12:47", row().scheduledTime.get())
    }
    @Test fun `late timetable and detail header use warning semantic colour`() {
        val formatter = GetRealtimeText(context, mockk(relaxed = true))
        for (minutes in listOf(4L, 6L)) {
            val vehicle = vehicle(scheduled + minutes * 60)
            assertEquals(R.color.tripKitWarning, formatter.execute(timezone, selected, vehicle).second)
            assertEquals(R.color.tripKitWarning, formatter.getWithIsOnTime(timezone, selected, vehicle).second)
        }
    }

    @Test fun `full service late estimates propagate downstream and refresh without compounding`() {
        val stream = PublishSubject.create<Pair<TimetableEntry, com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        rows(stop("before", scheduled - 180), stop(), stop("next", scheduled + 180).apply { arrivalTime = scheduled + 120 })
        fun update(delta: Long) = stream.onNext(selected to com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(
            selected.serviceTripId!!, listOf(com.skedgo.tripkit.ui.realtime.ServiceStopPrediction("209592", departure = scheduled + delta))))
        update(360)
        assertEquals("12:51", row(1).scheduledTime.get())
        assertEquals("12:53\n12:54", row(2).scheduledTime.get())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitWarning), row(2).scheduledTimeTextColor.get())
        assertEquals("12:42", row().scheduledTime.get())
        update(420)
        assertEquals("12:54\n12:55", row(2).scheduledTime.get())
        assertTrue(viewModel.secondaryText.get().orEmpty().contains("12:52"))
        assertEquals(scheduled + 180, row(2).stop!!.departureSecs())
    }

    @Test fun `queued full snapshots preserve each emission coherently`() {
        rows(stop(), stop("next", scheduled + 300))
        val main = TestScheduler()
        RxAndroidPlugins.setMainThreadSchedulerHandler { main }
        val stream = PublishSubject.create<Pair<TimetableEntry, com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        val rendered = mutableListOf<String>()
        viewModel.secondaryText.addOnPropertyChangedCallback(object : androidx.databinding.Observable.OnPropertyChangedCallback() {
            override fun onPropertyChanged(sender: androidx.databinding.Observable?, propertyId: Int) { rendered.add(viewModel.secondaryText.get().orEmpty()) }
        })
        for (delay in listOf(360L, 420L)) stream.onNext(selected to com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(
            selected.serviceTripId!!, listOf(com.skedgo.tripkit.ui.realtime.ServiceStopPrediction("209592", departure = scheduled + delay))))
        main.triggerActions()
        assertTrue(rendered.toString(), rendered.any { it.startsWith("6 mins late") })
        assertTrue(rendered.toString(), rendered.last().startsWith("7 mins late"))
        assertEquals(scheduled + 720, row(1).effectiveDepartureSecs)
    }

    @Test fun `trip preview segment initializes shared realtime presentation and stops lifecycle binding`() {
        val choreographer = mockk<com.skedgo.tripkit.ui.realtime.RealTimeChoreographer>()
        val source = PublishSubject.create<com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>()
        every { choreographer.getServiceResults(any(), any()) } returns source
        viewModel.setup(com.skedgo.tripkit.routing.TripSegment().apply {
            from = com.skedgo.tripkit.common.model.location.Location(-33.89, 151.2)
            serviceTripId = "preview"; startStopCode = "209592"; endStopCode = "next"
            serviceName = "Juniors Kingsford"; timetableStartTime = scheduled
            startTimeInSecs = scheduled + 360; endTimeInSecs = scheduled + 900
            isRealTime = true
        })
        rows(stop(), stop("next", scheduled + 300))
        viewModel.bindSegmentRealtime(choreographer)
        source.onNext(com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate("preview",
            listOf(com.skedgo.tripkit.ui.realtime.ServiceStopPrediction("209592", departure = scheduled + 360))))
        assertEquals("12:56", row(1).scheduledTime.get())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitWarning), row(1).scheduledTimeTextColor.get())
        assertTrue(source.hasObservers())
        viewModel.unbindRealtimeHeader()
        assertFalse(source.hasObservers())
    }

    @Test fun `full snapshot without stop estimates preserves service realtime availability`() {
        val stream = PublishSubject.create<Pair<TimetableEntry, com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        stream.onNext(selected to com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(selected.serviceTripId!!))
        rows(stop(), stop("next", scheduled + 300))
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitSuccess), row(1).scheduledTimeTextColor.get())
        assertEquals("12:50", row(1).scheduledTime.get())
    }

    @Test fun `empty full snapshot does not invent realtime for scheduled service`() {
        selected.realTimeStatus = RealTimeStatus.CAPABLE
        val stream = PublishSubject.create<Pair<TimetableEntry, com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        stream.onNext(selected to com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(selected.serviceTripId!!))
        rows(stop(), stop("next", scheduled + 300))
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.black1), row(1).scheduledTimeTextColor.get())
        assertEquals("Scheduled • 12:45", viewModel.secondaryText.get())
    }
    @Test fun `empty full refresh retains prior stop estimates and realtime status`() {
        selected.realTimeStatus = RealTimeStatus.CAPABLE
        val stream = PublishSubject.create<Pair<TimetableEntry, com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        rows(stop(), stop("next", scheduled + 300))
        stream.onNext(selected to com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(selected.serviceTripId!!,
            listOf(com.skedgo.tripkit.ui.realtime.ServiceStopPrediction("209592", departure = scheduled + 360))))
        stream.onNext(selected to com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate(selected.serviceTripId!!))
        assertEquals("12:56", row(1).scheduledTime.get())
        assertEquals(androidx.core.content.ContextCompat.getColor(context, R.color.tripKitWarning), row(1).scheduledTimeTextColor.get())
        assertTrue(viewModel.secondaryText.get().orEmpty().startsWith("6 mins late"))
    }

    @Test fun `initial service estimates and two keyed snapshots keep each loop visit independent`() {
        val first = stop().apply { stopSequence = "1" }
        val second = stop(time = scheduled + 600).apply {
            stopSequence = "17"
            arrivalTime = scheduled + 540
            realTimeArrival = scheduled + 660
            realTimeDeparture = scheduled + 720
        }
        val downstream = stop("next", scheduled + 900).apply { stopSequence = "18" }
        rows(first, second, downstream)
        assertEquals("12:45", row().scheduledTime.get())
        assertEquals("12:56\n12:57", row(1).scheduledTime.get())
        assertEquals("13:00", row(2).scheduledTime.get())
        val stream = PublishSubject.create<Pair<TimetableEntry, ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        stream.onNext(selected to ServiceRealtimeUpdate(selected.serviceTripId!!,
            listOf(ServiceStopPrediction("209592", departure = scheduled + 780, stopSequence = "17"))))
        stream.onNext(selected to ServiceRealtimeUpdate(selected.serviceTripId!!,
            listOf(ServiceStopPrediction("209592", arrival = scheduled + 720, stopSequence = "17"))))
        assertEquals("12:45", row().scheduledTime.get())
        assertEquals("12:57\n12:58", row(1).scheduledTime.get())
        assertEquals("13:00", row(2).scheduledTime.get())
    }

    @Test fun `older full-service vehicle does not replace newer occupancy`() {
        val stream = PublishSubject.create<Pair<TimetableEntry, ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        rows(stop())
        fun snapshot(timestamp: Long) = ServiceRealtimeUpdate(
            selected.serviceTripId!!,
            realtimeVehicle = vehicle().apply { lastUpdateTime = timestamp }
        )
        val now = System.currentTimeMillis() / 1000
        stream.onNext(selected to snapshot(now - 60))
        val newest = viewModel.lastUpdatedText.get()
        assertFalse(newest.isNullOrEmpty())
        stream.onNext(selected to snapshot(now - 600))
        assertEquals(newest, viewModel.lastUpdatedText.get())
    }

    @Test fun `newer full-service vehicle replaces older occupancy`() {
        val stream = PublishSubject.create<Pair<TimetableEntry, ServiceRealtimeUpdate>>()
        viewModel.bindFullServiceRealtime(stream)
        rows(stop())
        fun snapshot(timestamp: Long, occupancy: String) = ServiceRealtimeUpdate(
            selected.serviceTripId!!,
            realtimeVehicle = vehicle().apply {
                lastUpdateTime = timestamp
                components = listOf(listOf(com.skedgo.tripkit.routing.ImmutableVehicleComponent.builder().occupancy(occupancy).build()))
            }
        )
        val now = System.currentTimeMillis() / 1000
        stream.onNext(selected to snapshot(now - 600, "MANY_SEATS_AVAILABLE"))
        val olderText = viewModel.lastUpdatedText.get()
        val olderOccupancy = viewModel.occupancyViewModel.occupancyText.get()
        assertFalse(olderText.isNullOrEmpty())
        stream.onNext(selected to snapshot(now - 60, "STANDING_ROOM_ONLY"))
        assertNotEquals(olderText, viewModel.lastUpdatedText.get())
        assertNotEquals(olderOccupancy, viewModel.occupancyViewModel.occupancyText.get())
    }

}
