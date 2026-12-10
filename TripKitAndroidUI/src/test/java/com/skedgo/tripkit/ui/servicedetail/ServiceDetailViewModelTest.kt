package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.content.SharedPreferences
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import android.graphics.Color
import android.graphics.drawable.Drawable
import com.google.gson.Gson
import androidx.core.content.ContextCompat
import com.skedgo.TripKit
import com.skedgo.tripkit.ServiceResponse
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.routing.ModeInfo
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.routing.ServiceColor
import com.skedgo.tripkit.servicedetail.ServiceDetailRepository
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.realtime.RealTimeChoreographer
import com.skedgo.tripkit.ui.realtime.ServiceRealTime
import com.skedgo.tripkit.ui.realtime.StopPrediction
import com.skedgo.tripkit.ui.timetables.GetRealtimeText
import com.skedgo.tripkit.ui.timetables.GetServiceTertiaryText
import com.skedgo.tripkit.ui.trip.details.viewmodel.OccupancyViewModel
import io.mockk.*
import io.reactivex.Observable
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.joda.time.DateTimeZone
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Provider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceDetailViewModelTest: MockKTest() {
    @get:org.junit.Rule
    val instantExecutorRule = InstantTaskExecutorRule()
    private var wheelchairInformation = true
    private var bikeVisible = true
    private val preferences: SharedPreferences = mockk(relaxed = true)


    private lateinit var viewModel: ServiceDetailViewModel

    private val context: Context = mockk(relaxed = true)
    private val tripKit: TripKit = mockk(relaxed = true)
    private val regionService: RegionService = mockk()
    private val serviceDetailRepository: ServiceDetailRepository = mockk()
    private val occupancyViewModel: OccupancyViewModel = mockk(relaxed = true)
    private val serviceViewModelProvider: Provider<ServiceDetailItemViewModel> = mockk()
    private val getServiceTertiaryText: GetServiceTertiaryText = mockk()
    private val getRealtimeText: GetRealtimeText = mockk()
    private val realTimeChoreographer: RealTimeChoreographer = mockk()

    private val stop: ScheduledStop = mockk()
    private val entry: TimetableEntry = mockk()
    private val modeInfo: ModeInfo = mockk()
    private val serviceColor: ServiceColor = mockk()
    private val realTimeVehicle: RealTimeVehicle = mockk()
    private val drawable: Drawable = mockk()

    @Before
    fun setup() {
        initRx()
        every { context.getSharedPreferences(any(), any()) } returns preferences
        every { preferences.getBoolean(any(), any()) } answers {
            if (firstArg<String>() == "isWheelchairPreferred") wheelchairInformation else bikeVisible
        }
        every { preferences.all } answers { mapOf("cy_bic" to bikeVisible) }

        mockkObject(TripKit.Companion)
        every { TripKit.getInstance() } returns tripKit

        every { context.getString(R.string.wheelchair_accessible) } returns "Wheelchair Accessible"
        every { context.getString(R.string.not_wheelchair_accessible) } returns "Not Wheelchair Accessible"
        every { ContextCompat.getDrawable(context, R.drawable.ic_wheelchair) } returns drawable
        every { ContextCompat.getDrawable(context, R.drawable.ic_wheelchair_not_accessible) } returns drawable
        every {
            serviceDetailRepository.getService(any<String>(), any<String>(), any(), any(), any(), any(), any())
        } returns Observable.just(mockk(relaxed = true))
        every {
            serviceDetailRepository.getService(any<List<String>>(), any(), any(), any(), any(), any(), any(), any())
        } returns Observable.just(mockk(relaxed = true))

        viewModel = ServiceDetailViewModel(
            context,
            regionService,
            serviceDetailRepository,
            occupancyViewModel,
            serviceViewModelProvider,
            getServiceTertiaryText,
            getRealtimeText,
            realTimeChoreographer
        )
    }

    @After
    fun teardown() {
        tearDownRx()
    }

    private fun setupAccessibility(wheelchair: Boolean?, bicycle: Boolean?) {
        viewModel.setup(
            region = "AU_ACT_Canberra", serviceId = "service", serviceName = null,
            serviceNumber = null, serviceColor = null, operator = null,
            startStopCode = null, endStopCode = null, embarkation = 0,
            realTimeVehicle = null, wheelchairAccessible = wheelchair,
            bicycleAccessible = bicycle
        )
    }

    @Test
    fun `wheelchair information controls positive and unknown but never hides inaccessible`() {
        for (information in listOf(false, true)) {
            wheelchairInformation = information
            for (status in listOf(true, false, null)) {
                setupAccessibility(status, false)
                assertEquals("information=$information status=$status",
                    status == false || information, viewModel.showWheelchairAccessible.get())
            }
        }
    }

    @Test
    fun `reused service clears wheelchair icon and bicycle when preferences hide them`() {
        setupAccessibility(true, true)
        assertTrue(viewModel.showWheelchairAccessible.get())
        assertTrue(viewModel.showBicycleAccessible.value == true)
        wheelchairInformation = false
        bikeVisible = false
        setupAccessibility(null, true)
        assertFalse(viewModel.showWheelchairAccessible.get())
        assertNull(viewModel.wheelchairIcon.get())
        assertFalse(viewModel.showBicycleAccessible.value == true)
        assertFalse(viewModel.showExpandableMenu.get())
    }

    @Test
    fun `setup should set values correctly`() {
        every { serviceColor.color } returns Color.BLUE

        viewModel.setup(
            region = "Region1",
            serviceId = "Service1",
            serviceName = "Bus Service",
            serviceNumber = "123",
            serviceColor = serviceColor,
            operator = "Operator",
            startStopCode = "StartStop",
            endStopCode = "EndStop",
            embarkation = 123456789,
            realTimeVehicle = null,
            wheelchairAccessible = true,
            bicycleAccessible = false
        )

        assertEquals("Bus Service", viewModel.stationName.get())
        assertEquals("123", viewModel.serviceNumber.get())
        assertEquals(Color.BLUE, viewModel.serviceColor.get())
    }

    @Test
    fun `setup from timetable should request complete service and use region timezone`() {
        val region: Region = mockk()
        val regionUrls = arrayListOf("https://api.example.com/")
        val timetableEntry = TimetableEntry().apply {
            serviceTripId = "service-trip-id"
            serviceName = "Haymarket Bus Station"
            serviceDirection = "Haymarket Bus Station"
            serviceNumber = "44"
            operator = "First Leicester"
            startStopCode = "lecdpmtw"
            startTimeInSecs = 1_786_551_900
        }

        every { regionService.getRegionByLocationAsync(stop) } returns Observable.just(region)
        every { region.name } returns "GB_ENG_Leicester"
        every { region.getURLs() } returns regionUrls
        every { region.timezone } returns "UTC"
        every { stop.timeZone } returns "+08:00"
        every {
            getRealtimeText.execute(
                DateTimeZone.UTC,
                timetableEntry,
                null
            )
        } returns Pair("Scheduled", R.color.black1)
        every {
            serviceDetailRepository.getService(
                baseUrls = regionUrls,
                region = "GB_ENG_Leicester",
                serviceTripId = "service-trip-id",
                operator = "First Leicester",
                startStopCode = null,
                endStopCode = null,
                embarkationTimeInSecs = 1_786_551_900,
                encode = true
            )
        } returns Observable.just(mockk(relaxed = true))

        viewModel.setup(stop, timetableEntry)

        verify(exactly = 1) {
            getRealtimeText.execute(
                DateTimeZone.UTC,
                timetableEntry,
                null
            )
        }
        verify(exactly = 1) {
            serviceDetailRepository.getService(
                baseUrls = regionUrls,
                region = "GB_ENG_Leicester",
                serviceTripId = "service-trip-id",
                operator = "First Leicester",
                startStopCode = null,
                endStopCode = null,
                embarkationTimeInSecs = 1_786_551_900,
                encode = true
            )
        }
    }

    @Test
    fun `processResponse should update items`() {
        val response: ServiceResponse = mockk()
        val serviceItemViewModel: ServiceDetailItemViewModel = mockk(relaxed = true)

        every { response.shapes() } returns listOf(mockk {
            every { stops } returns listOf(mockk {
                every { name } returns "Stop1"
            })
            every { serviceColor.color } returns Color.GREEN
            every { isTravelled } returns false
        })
        every { serviceViewModelProvider.get() } returns serviceItemViewModel

        viewModel.processResponse(response)

        assertNotNull(viewModel.items.get())
        assertFalse(viewModel.items.get()!!.isEmpty())
        verify { serviceItemViewModel.setStop(context, any(), Color.GREEN, true) }
        verify { serviceItemViewModel.setDrawable(context, ServiceDetailItemViewModel.LineDirection.MIDDLE) }
    }

    @Test
    fun `processResponse should mark stops before timetable stop as travelled`() {
        val response: ServiceResponse = mockk()
        val passedStop: ServiceStop = mockk {
            every { code } returns "passed"
        }
        val selectedStop: ServiceStop = mockk {
            every { code } returns "selected"
        }
        val upcomingStop: ServiceStop = mockk {
            every { code } returns "upcoming"
        }
        val passedItem: ServiceDetailItemViewModel = mockk(relaxed = true)
        val selectedItem: ServiceDetailItemViewModel = mockk(relaxed = true)
        val upcomingItem: ServiceDetailItemViewModel = mockk(relaxed = true)

        every { response.shapes() } returns listOf(mockk {
            every { stops } returns listOf(passedStop, selectedStop, upcomingStop)
            every { serviceColor.color } returns Color.GREEN
            every { isTravelled } returns true
        })
        every { serviceViewModelProvider.get() } returnsMany listOf(
            passedItem,
            selectedItem,
            upcomingItem
        )

        viewModel.processResponse(response, travelledBoundaryStopCode = "selected")

        verify { passedItem.setStop(context, passedStop, Color.GREEN, true) }
        verify { selectedItem.setStop(context, selectedStop, Color.GREEN, false) }
        verify { upcomingItem.setStop(context, upcomingStop, Color.GREEN, false) }
    }

    private fun setupService(
        realTimeStatus: String,
        stop: ServiceStop,
        item: ServiceDetailItemViewModel,
        vehicle: RealTimeVehicle? = null
    ) = setupService(realTimeStatus, listOf(stop), listOf(item), vehicle)

    private fun setupService(
        realTimeStatus: String,
        serviceStops: List<ServiceStop>,
        items: List<ServiceDetailItemViewModel>,
        vehicle: RealTimeVehicle? = null
    ) {
        val response: ServiceResponse = mockk()
        every { response.realTimeStatus() } returns realTimeStatus
        every { response.shapes() } returns listOf(mockk {
            every { stops } returns serviceStops
            every { serviceColor.color } returns Color.GREEN
            every { isTravelled } returns false
        })
        every { serviceViewModelProvider.get() } returnsMany items
        every {
            serviceDetailRepository.getService(any<String>(), any<String>(), any(), any(), any(), any(), any())
        } returns Observable.just(response)

        viewModel.setup(
            region = "AU_NT_Darwin", serviceId = "863918122_B033", serviceName = null,
            serviceNumber = null, serviceColor = null, operator = "CDC Northern Territory",
            startStopCode = null, endStopCode = null, embarkation = 0,
            realTimeVehicle = vehicle, wheelchairAccessible = null, bicycleAccessible = null
        )
    }

    private fun vehicle(lastUpdate: Long): RealTimeVehicle = mockk(relaxed = true) {
        every { lastUpdateTime } returns lastUpdate
    }

    private fun pollVehicle(current: RealTimeVehicle, polled: RealTimeVehicle) {
        val stop = ServiceStop().apply { code = "046" }
        val item: ServiceDetailItemViewModel = mockk(relaxed = true)
        every { item.stop } returns stop
        every {
            realTimeChoreographer.getServiceRealTimeResults(any(), any(), any())
        } returns Observable.just(ServiceRealTime(polled, emptyList()))
        setupService("IS_REAL_TIME", stop, item, current)

        viewModel.realTimeUpdates().test().dispose()
    }

    @Test
    fun `real-time updates show the whole-service vehicle when it is newer`() {
        val current = vehicle(lastUpdate = 1_796_796_600)
        val polled = vehicle(lastUpdate = 1_796_796_650)

        pollVehicle(current, polled)

        verify { occupancyViewModel.setOccupancy(polled, false) }
    }

    @Test
    fun `real-time updates keep the vehicle the screen has when it is newer`() {
        val current = vehicle(lastUpdate = 1_796_796_700)
        val polled = vehicle(lastUpdate = 1_796_796_650)

        pollVehicle(current, polled)

        verify(exactly = 0) { occupancyViewModel.setOccupancy(polled, any()) }
    }

    @Test
    fun `real-time updates show whole-service predictions in the rows`() {
        val stop = ServiceStop().apply {
            code = "046"
            stopSequence = "17"
            arrivalTime = 1_796_796_780
            setDepartureSecs(1_796_796_780)
        }
        val item: ServiceDetailItemViewModel = mockk(relaxed = true)
        every { item.stop } returns stop
        every {
            realTimeChoreographer.getServiceRealTimeResults(
                "AU_NT_Darwin", "863918122_B033", "CDC Northern Territory"
            )
        } returns Observable.just(
            ServiceRealTime(null, listOf(StopPrediction("046", "17", 1_796_796_751, 1_796_796_769)))
        )
        setupService("IS_REAL_TIME", stop, item)

        viewModel.realTimeUpdates().test().dispose()

        verify { item.setRealTimes(context, StopRealTimes(1_796_796_751, 1_796_796_769)) }
    }

    @Test
    fun `setup shows the real-time stop times of service json before the first poll`() {
        val stop = ServiceStop().apply {
            code = "2000448"
            stopSequence = "7"
            arrivalTime = 1_796_870_710
            setDepartureSecs(1_796_870_755)
            realTimeArrival = 1_796_870_960
            realTimeDeparture = 1_796_871_005
        }
        val item: ServiceDetailItemViewModel = mockk(relaxed = true)
        every { item.stop } returns stop
        setupService("IS_REAL_TIME", stop, item)

        verify { item.setRealTimes(context, StopRealTimes(1_796_870_960, 1_796_871_005)) }
        verify(exactly = 0) { realTimeChoreographer.getServiceRealTimeResults(any(), any(), any()) }
    }

    @Test
    fun `a stop without real-time in service json keeps its timetable`() {
        // Sydney light rail L2 captured from beta, about four minutes late, without the real-time
        // of its last stop, Circular Quay. The server projects delays, so it isn't shifted here.
        val stops = javaClass.getResourceAsStream("/service-sydney-lightrail-realTimeStops.json")!!
            .bufferedReader().use { Gson().fromJson(it.readText(), ServiceResponse::class.java) }
            .shapes().flatMap { it.stops.orEmpty() }
        stops.last().realTimeArrival = null
        val items = stops.map { stop ->
            mockk<ServiceDetailItemViewModel>(relaxed = true).also { every { it.stop } returns stop }
        }
        setupService("IS_REAL_TIME", stops, items)

        verify { items[6].setRealTimes(context, StopRealTimes(1_796_870_960, 1_796_871_005)) }
        verify(exactly = 0) { items.last().setRealTimes(any(), isNull(inverse = true)) }
    }

    @Test
    fun `real-time updates skip services without real-time`() {
        val stop = ServiceStop().apply { code = "046" }
        val item: ServiceDetailItemViewModel = mockk(relaxed = true)
        every { item.stop } returns stop
        setupService("INCAPABLE", stop, item)

        viewModel.realTimeUpdates().test().dispose()

        verify(exactly = 0) { realTimeChoreographer.getServiceRealTimeResults(any(), any(), any()) }
    }
}
