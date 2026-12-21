package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.content.SharedPreferences
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.skedgo.TripKit
import com.skedgo.tripkit.ServiceResponse
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.common.model.location.Location
import com.skedgo.tripkit.routing.ModeInfo
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.routing.ServiceColor
import com.skedgo.tripkit.servicedetail.ServiceDetailRepository
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.model.DeparturesResponse
import com.skedgo.tripkit.ui.model.TimetableEntry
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

        every { getRealtimeText.execute(any(), any(), any()) } returns Pair("Scheduled", R.color.black1)
        viewModel = ServiceDetailViewModel(
            context,
            regionService,
            serviceDetailRepository,
            occupancyViewModel,
            serviceViewModelProvider,
            getServiceTertiaryText,
            getRealtimeText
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

    private fun serviceDetailEntry(): TimetableEntry {
        val region: Region = mockk()
        every { regionService.getRegionByLocationAsync(stop) } returns Observable.just(region)
        every { region.name } returns "AU_ACT_Canberra"
        every { region.getURLs() } returns arrayListOf("https://api.example.com/")
        every { region.timezone } returns "UTC"
        every { getRealtimeText.execute(DateTimeZone.UTC, any(), null) } returns Pair("Scheduled", R.color.black1)
        every { context.resources.getBoolean(R.bool.trip_kit_show_known_service_accessibility) } returns true
        return TimetableEntry().apply {
            serviceName = "Bus Service"
            serviceDirection = serviceName
        }
    }

    @Test
    fun `configured service detail shows known wheelchair status with either preference value`() {
        val service = serviceDetailEntry()
        for (information in listOf(false, true)) {
            wheelchairInformation = information
            service.wheelchairAccessible = true
            viewModel.setup(stop, service)
            assertTrue(viewModel.showWheelchairAccessible.get())
            assertEquals("Wheelchair Accessible", viewModel.wheelchairAccessibleText.get())

            service.wheelchairAccessible = false
            viewModel.setup(stop, service)
            assertTrue(viewModel.showWheelchairAccessible.get())
            assertEquals("Not Wheelchair Accessible", viewModel.wheelchairAccessibleText.get())

            service.wheelchairAccessible = null
            viewModel.setup(stop, service)
            assertFalse(viewModel.showWheelchairAccessible.get())
            assertNull(viewModel.wheelchairIcon.get())
        }
    }

    @Test
    fun `configured service detail shows confirmed bike racks alongside wheelchair status regardless of modes`() {
        val service = serviceDetailEntry().apply { wheelchairAccessible = true }
        wheelchairInformation = false
        for (modes in listOf(
            mapOf("cy_bic" to false),
            mapOf("cy_bic" to true),
            mapOf("cy_bic" to false, "me_mic_e-sco" to true)
        )) {
            every { preferences.all } returns modes
            every { preferences.getBoolean("cy_bic", any()) } returns modes.getValue("cy_bic")
            service.bicycleAccessible = true
            viewModel.setup(stop, service)
            assertTrue(viewModel.showBicycleAccessible.value == true)
            assertTrue(viewModel.showWheelchairAccessible.get())
            assertTrue(viewModel.showExpandableMenu.get())

            for (status in listOf(false, null)) {
                service.bicycleAccessible = status
                viewModel.setup(stop, service)
                assertFalse(viewModel.showBicycleAccessible.value == true)
            }
        }
        verify(exactly = 0) { context.getSharedPreferences(any(), any()) }
    }

    private fun mappedDeparture(
        service: Boolean?,
        wrapper: Boolean?,
        boarding: Boolean?,
        alighting: Boolean? = null,
        boardingFromParent: Boolean = false
    ): TimetableEntry {
        serviceDetailEntry()
        val stopJson = """{"code":"start","wheelchairAccessible":$boarding}"""
        val stopRecords = if (boardingFromParent) {
            """"parentStops":[{"code":"parent","children":[$stopJson]}],"stops":["""
        } else {
            """"stops":[$stopJson,"""
        }
        return Gson().fromJson(
            """
            {
              "embarkationStops": [{
                "stopCode":"start",
                "wheelchairAccessible":$wrapper,
                "services":[{
                  "serviceTripID":"trip",
                  "serviceName":"Bus Service",
                  "serviceDirection":"Bus Service",
                  "wheelchairAccessible":$service,
                  "endStopCode":"end"
                }]
              }],
              $stopRecords{"code":"end","wheelchairAccessible":$alighting}]
            }
            """.trimIndent(),
            DeparturesResponse::class.java
        ).apply { processEmbarkationStopList() }.serviceList!!.single().apply {
            if (alighting != null) pairIdentifier = "start-end"
        }
    }

    @Test
    fun `configured header reads the actual boarding and alighting stops instead of the wrapper`() {
        val cases = listOf(
            mappedDeparture(true, null, false) to "Not Wheelchair Accessible",
            mappedDeparture(null, true, null) to null,
            mappedDeparture(true, null, true, false) to "Not Wheelchair Accessible",
            mappedDeparture(null, false, true) to "Wheelchair Accessible",
            mappedDeparture(true, null, false, boardingFromParent = true) to "Not Wheelchair Accessible"
        )
        for ((entry, expected) in cases) {
            viewModel.setup(stop, entry)
            assertEquals(expected, viewModel.wheelchairAccessibleText.get())
        }
    }

    @Test
    fun `loaded shape replaces departure wheelchair and rack data in the configured header`() {
        val updates = io.reactivex.subjects.PublishSubject.create<ServiceResponse>()
        every {
            serviceDetailRepository.getService(any<List<String>>(), any(), any(), any(), any(), any(), any(), any())
        } returns updates
        wheelchairInformation = false
        bikeVisible = false
        val entry = mappedDeparture(true, null, null).apply { bicycleAccessible = true }
        viewModel.setup(stop, entry)
        assertEquals("Wheelchair Accessible", viewModel.wheelchairAccessibleText.get())
        assertEquals(true, viewModel.showBicycleAccessible.value)

        fun emitShape(flags: String) {
            updates.onNext(Gson().fromJson(
                """{"shapes":[{"serviceTripID":"trip","encodedWaypoints":"path"$flags}]}""",
                ServiceResponse::class.java
            ))
        }

        emitShape("")
        assertNull(viewModel.wheelchairAccessibleText.get())
        assertEquals(false, viewModel.showBicycleAccessible.value)

        emitShape(""","wheelchairAccessible":false,"bicycleAccessible":true""")
        assertEquals("Not Wheelchair Accessible", viewModel.wheelchairAccessibleText.get())
        assertEquals(true, viewModel.showBicycleAccessible.value)

        emitShape(""","wheelchairAccessible":true,"bicycleAccessible":false""")
        assertEquals("Wheelchair Accessible", viewModel.wheelchairAccessibleText.get())
        assertEquals(false, viewModel.showBicycleAccessible.value)
    }

    @Test
    fun `unconfigured standalone service detail still filters by preferences`() {
        val service = serviceDetailEntry().apply {
            wheelchairAccessible = true
            bicycleAccessible = true
        }
        every { context.resources.getBoolean(R.bool.trip_kit_show_known_service_accessibility) } returns false
        wheelchairInformation = false
        bikeVisible = false

        viewModel.setup(stop, service)

        assertFalse(viewModel.showWheelchairAccessible.get())
        assertFalse(viewModel.showBicycleAccessible.value == true)
    }

    @Test
    fun `shared setup outside standalone service detail still filters by preferences in configured apps`() {
        every { context.resources.getBoolean(R.bool.trip_kit_show_known_service_accessibility) } returns true
        wheelchairInformation = false
        bikeVisible = false

        setupAccessibility(true, true)

        assertFalse(viewModel.showWheelchairAccessible.get())
        assertFalse(viewModel.showBicycleAccessible.value == true)
    }

    @Test
    fun `preview retains supplied service name when optional direction is absent or blank`() {
        val region = mockk<Region>()
        every { region.name } returns "AU_NSW_Sydney"
        every { region.timezone } returns "UTC"
        every { region.getURLs() } returns arrayListOf("https://api.example.test/")
        every { regionService.getRegionByLocationAsync(any()) } returns Observable.just(region)
        for (direction in listOf(null, "", "   ", "City Circular Quay")) {
            viewModel.setup(TripSegment().apply {
                from = Location(-33.89, 151.27)
                serviceTripId = "333-service"
                serviceNumber = "333"
                serviceName = "North Bondi to City Circular Quay via Bondi Junction"
                serviceDirection = direction
            })
            assertEquals("direction=$direction",
                if (direction == "City Circular Quay") "City Circular Quay"
                else "North Bondi to City Circular Quay via Bondi Junction",
                viewModel.stationName.get())
            assertEquals("333", viewModel.serviceNumber.get())
        }
    }

    @Test
    fun `timetable service retains supplied name without a direction`() {
        val region = mockk<Region>()
        every { region.name } returns "AU_NSW_Sydney"
        every { region.timezone } returns "UTC"
        every { region.getURLs() } returns arrayListOf("https://api.example.test/")
        every { region.timezone } returns "UTC"
        every { regionService.getRegionByLocationAsync(stop) } returns Observable.just(region)
        every { getRealtimeText.execute(any(), any(), any()) } returns Pair("Scheduled", R.color.black1)
        for (direction in listOf(null, "", "   ", "Town Hall")) {
            viewModel.setup(stop, TimetableEntry().apply {
                serviceTripId = "333-service"
                serviceName = "Bondi Beach to City"
                serviceDirection = direction
                serviceNumber = "333"
            })
            assertEquals(if (direction == "Town Hall") "Town Hall" else "Bondi Beach to City",
                viewModel.stationName.get())
        }
    }

    @Test
    fun `standalone title prefixes the platform and keeps only an enabled operator in the caption`() {
        val region = mockk<Region>()
        every { region.name } returns "AU_NSW_Sydney"
        every { region.timezone } returns "UTC"
        every { region.getURLs() } returns arrayListOf("https://api.example.test/")
        every { regionService.getRegionByLocationAsync(stop) } returns Observable.just(region)
        val configs = tripKit.configs()
        every { configs.showOperatorNames() } returns false
        every { getServiceTertiaryText.execute(any()) } returns "Platform 3 • Newcastle"

        val departure = TimetableEntry().apply {
            serviceTripId = "T9-service"
            serviceName = "Northern Line"
            serviceDirection = "Central"
            operator = "Sydney Trains"
            startPlatform = "1"
            startStopShortName = "2"
        }

        viewModel.setup(stop, departure)
        assertEquals("1 ⋅ Central", viewModel.stationName.get())
        assertEquals(null, viewModel.tertiaryText.get())

        departure.apply {
            startPlatform = "Platform 3"
            serviceDirection = "Newcastle"
            serviceName = null
        }
        every { configs.showOperatorNames() } returns true
        viewModel.setup(stop, departure)
        assertEquals("Platform 3 ⋅ Newcastle", viewModel.stationName.get())
        assertEquals("Sydney Trains", viewModel.tertiaryText.get())

        departure.apply {
            startPlatform = " "
            serviceDirection = "Central"
            serviceName = "Northern Line"
        }
        viewModel.setup(stop, departure)
        assertEquals("2 ⋅ Central", viewModel.stationName.get())
        assertEquals("Sydney Trains", viewModel.tertiaryText.get())

        every { configs.showOperatorNames() } returns false
        departure.startStopShortName = null
        viewModel.setup(stop, departure)
        assertEquals("Central", viewModel.stationName.get())
        assertEquals(null, viewModel.tertiaryText.get())
    }

    @Test
    fun `preview does not invent a title when neither service name nor direction is supplied`() {
        val region = mockk<Region>()
        every { region.name } returns "AU_NSW_Sydney"
        every { region.timezone } returns "UTC"
        every { region.getURLs() } returns arrayListOf("https://api.example.test/")
        every { regionService.getRegionByLocationAsync(any()) } returns Observable.just(region)
        viewModel.setup(TripSegment().apply {
            from = Location(-33.89, 151.27)
            serviceTripId = "333-service"
            serviceNumber = "333"
        })
        assertNull(viewModel.stationName.get())
        assertEquals("333", viewModel.serviceNumber.get())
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

        every { context.getString(R.string.service_share_host) } returns "https://www.choosehowyoumove.co.uk"

        viewModel.setup(stop, timetableEntry)
        assertEquals(
            "https://www.choosehowyoumove.co.uk/service/GB_ENG_Leicester/lecdpmtw/service-trip-id",
            viewModel.serviceShareUrl.value
        )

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
}
