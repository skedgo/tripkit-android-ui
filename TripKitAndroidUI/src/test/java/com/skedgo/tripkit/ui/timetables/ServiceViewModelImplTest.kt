package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.graphics.Color
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import com.skedgo.TripKit
import com.skedgo.tripkit.DefaultTripPreferences
import com.skedgo.tripkit.common.model.TransportMode
import com.skedgo.tripkit.ui.tripresults.PrefsBasedTransportViewFilter
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.routing.ServiceColor
import com.skedgo.tripkit.ui.trip.details.viewmodel.OccupancyViewModel
import com.google.gson.Gson
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.trip.details.viewmodel.ServiceAlertViewModel
import com.skedgo.tripkit.ui.utils.PREF_KEY_TRANSPORT_MODE
import io.mockk.*
import org.joda.time.DateTimeZone
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceViewModelImplTest : MockKTest() {
    @get:Rule val rule = InstantTaskExecutorRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = DefaultTripPreferences(context.getSharedPreferences("TripPreferences", 0))
    private lateinit var viewModel: ServiceViewModelImpl

    @Before fun setup() {
        initRx()
        context.getSharedPreferences("TripPreferences", 0).edit().clear().commit()
        context.getSharedPreferences(PREF_KEY_TRANSPORT_MODE, 0).edit().clear().commit()
        mockkObject(TripKit.Companion)
        every { TripKit.getInstance() } returns mockk(relaxed = true)
        val realtime = mockk<GetRealtimeText>()
        every { realtime.getWithIsOnTime(any(), any(), any()) } returns Triple("Scheduled", R.color.black1, false)
        viewModel = ServiceViewModelImpl(context, OccupancyViewModel(context),
            ServiceAlertViewModel(context), mockk(relaxed = true), mockk(relaxed = true),
            realtime, mockk(relaxed = true))
    }

    @After fun teardown() {
        viewModel.onCleared()
        unmockkAll()
        tearDownRx()
    }

    private fun bind(accessible: Boolean?, bicycle: Boolean? = true) {
        viewModel.setService("", TimetableEntry().apply {
            wheelchairAccessible = accessible
            bicycleAccessible = bicycle
            frequency = 600
        }, DateTimeZone.UTC)
    }

    @Test fun `refresh and recycled rows clear occupancy when own vehicle disappears`() {
        val entry = TimetableEntry().apply {
            frequency = 600
            realtimeVehicle = Gson().fromJson(
                """{"components":[[{"occupancy":"MANY_SEATS_AVAILABLE"}]]}""",
                RealTimeVehicle::class.java)
        }
        viewModel.setService("", entry, DateTimeZone.UTC)
        Assert.assertEquals(true, viewModel.showOccupancyInfo.value)
        entry.realtimeVehicle = null
        viewModel.setService("", entry, DateTimeZone.UTC)
        Assert.assertEquals(false, viewModel.showOccupancyInfo.value)
        Assert.assertFalse(viewModel.occupancyViewModel.hasInformation())
        bind(null)
        Assert.assertEquals(false, viewModel.showOccupancyInfo.value)
    }

    @Test fun `recycled timetable rows obey all wheelchair information states`() {
        for (information in listOf(true, false)) {
            preferences.setWheelchairPreferred(information)
            for (status in listOf(true, false, null)) {
                bind(status)
                Assert.assertEquals("information=$information status=$status",
                    status == false || information, viewModel.wheelchairIcon.value != null)
            }
        }
    }

    @Test fun `active unknown timetable row follows wheelchair mode without losing bicycle information`() {
        val filter = PrefsBasedTransportViewFilter(context)
        bind(null)
        Assert.assertNull(viewModel.wheelchairIcon.value)
        filter.setSelected(TransportMode.ID_WHEEL_CHAIR, true)
        Assert.assertNotNull(viewModel.wheelchairIcon.value)
        Assert.assertEquals(true, viewModel.showBicycleAccessible.value)
        Assert.assertTrue(preferences.isWheelchairPreferred())
        filter.setSelected(TransportMode.ID_WHEEL_CHAIR, false)
        Assert.assertNull(viewModel.wheelchairIcon.value)
        Assert.assertEquals(true, viewModel.showBicycleAccessible.value)
        bind(false)
        Assert.assertNotNull(viewModel.wheelchairIcon.value)
    }

    @Test fun `active timetable row refreshes icons on preference changes`() {
        bind(null)
        Assert.assertNull(viewModel.wheelchairIcon.value)
        Assert.assertEquals(true, viewModel.showBicycleAccessible.value)
        preferences.setWheelchairPreferred(true)
        Assert.assertNotNull(viewModel.wheelchairIcon.value)
        context.getSharedPreferences(PREF_KEY_TRANSPORT_MODE, 0).edit().putBoolean("cy_bic", false).commit()
        Assert.assertEquals(false, viewModel.showBicycleAccessible.value)
        preferences.setWheelchairPreferred(false)
        Assert.assertNull(viewModel.wheelchairIcon.value)
        bind(false, false)
        Assert.assertNotNull(viewModel.wheelchairIcon.value)
        Assert.assertEquals(false, viewModel.showBicycleAccessible.value)
    }

    private fun bindBadge(color: ServiceColor?, textColor: ServiceColor?) {
        viewModel.setService("", TimetableEntry().apply {
            frequency = 600
            serviceColor = color
            serviceTextColor = textColor
        }, DateTimeZone.UTC)
    }

    @Test fun `badge uses the backend's text colour on the service colour`() {
        bindBadge(ServiceColor(255, 255, 255), ServiceColor(0, 0, 0))
        Assert.assertEquals(Color.WHITE, viewModel.serviceColor.value)
        Assert.assertEquals(Color.BLACK, viewModel.serviceTextColor.value)
    }

    @Test fun `recycled rows without a text colour get white numbers again`() {
        bindBadge(ServiceColor(255, 234, 0), ServiceColor(0, 0, 0))
        bindBadge(ServiceColor(0, 105, 180), null)
        Assert.assertEquals(Color.rgb(0, 105, 180), viewModel.serviceColor.value)
        Assert.assertEquals(Color.WHITE, viewModel.serviceTextColor.value)
    }

    @Test fun `header uses the service name and badge colours before row LiveData is dispatched`() {
        val pendingUpdates = ArrayDeque<Runnable>()
        val executor = ArchTaskExecutor.getInstance()
        executor.setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) {
                pendingUpdates.addLast(runnable)
            }
            override fun isMainThread() = true
        })

        try {
            val entry = TimetableEntry().apply {
                frequency = 600
                serviceNumber = ""
                serviceName = "Airport Express"
                serviceColor = ServiceColor(255, 255, 255)
                serviceTextColor = ServiceColor(0, 0, 128)
            }
            java.util.concurrent.FutureTask {
                viewModel.setService("", entry, DateTimeZone.UTC)
            }.also { task ->
                Thread(task).start()
                task.get(5, java.util.concurrent.TimeUnit.SECONDS)
            }

            Assert.assertNull(viewModel.serviceNumber.value)
            Assert.assertNull(viewModel.serviceColor.value)
            val header = viewModel.toTimetableHeaderLineItem()
            Assert.assertEquals("Airport Express", header.serviceNumber)
            Assert.assertEquals(Color.WHITE, header.serviceColor)
            Assert.assertEquals(Color.rgb(0, 0, 128), header.serviceTextColor)
        } finally {
            while (pendingUpdates.isNotEmpty()) pendingUpdates.removeFirst().run()
            executor.setDelegate(null)
        }
        Assert.assertEquals("Airport Express", viewModel.serviceNumber.value)
    }
}
