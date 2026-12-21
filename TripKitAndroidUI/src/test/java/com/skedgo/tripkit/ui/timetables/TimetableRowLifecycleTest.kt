package com.skedgo.tripkit.ui.timetables

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableRowLifecycleTest : MockKTest() {
    @get:Rule val rule = InstantTaskExecutorRule()
    private val active = AtomicInteger()
    private lateinit var row: ServiceViewModelImpl

    @Before fun setup() {
        initRx()
        RxJavaPlugins.setComputationSchedulerHandler { TestScheduler() }
        RxJavaPlugins.setOnObservableAssembly { source ->
            if (source.javaClass.simpleName == "ObservableInterval")
                source.doOnSubscribe { active.incrementAndGet() }.doFinally { active.decrementAndGet() }
            else source
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        mockkObject(TripKit.Companion)
        every { TripKit.getInstance() } returns mockk(relaxed = true)
        val realtime = mockk<GetRealtimeText>()
        every { realtime.getWithIsOnTime(any(), any(), any()) } returns Triple("Scheduled", R.color.black1, false)
        row = ServiceViewModelImpl(context, OccupancyViewModel(context), ServiceAlertViewModel(context),
            mockk(relaxed = true), GetServiceTertiaryText(), realtime, mockk(relaxed = true))
    }
    @After fun tearDown() { row.onCleared(); tearDownRx(); unmockkAll() }
    private fun entry(name: String = "Randwick") = TimetableEntry().apply {
        serviceTripId = name; serviceDirection = name; startTimeInSecs = 2000000000; serviceTime = startTimeInSecs
    }
    @Test fun `refreshing same row replaces countdown subscription rather than accumulating`() {
        repeat(10) { row.setService("", entry(), DateTimeZone.UTC) }
        assertEquals(1, active.get())
        row.onCleared()
        assertEquals(0, active.get())
    }
    @Test fun `changing to frequency service releases obsolete countdown`() {
        row.setService("", entry(), DateTimeZone.UTC)
        row.setService("", entry().apply { frequency = 600 }, DateTimeZone.UTC)
        assertEquals(0, active.get())
    }
    @Test fun `displayed row and clicked service change atomically on main thread`() {
        val queue = mutableListOf<Runnable>()
        val executor = androidx.arch.core.executor.ArchTaskExecutor.getInstance()
        executor.setDelegate(object : androidx.arch.core.executor.TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) { queue.add(runnable) }
            override fun isMainThread() = true
        })
        try {
            row.setService("", entry("Randwick"), DateTimeZone.UTC)
            while (queue.isNotEmpty()) queue.removeAt(0).run()
            row.setService("", entry("Tallawong"), DateTimeZone.UTC)
            val taps = row.onItemClick.observable.test()
            row.onItemClick.perform()
            assertEquals(row.tertiaryText.value, taps.values().single().serviceDirection)
        } finally { executor.setDelegate(null) }
    }
}
