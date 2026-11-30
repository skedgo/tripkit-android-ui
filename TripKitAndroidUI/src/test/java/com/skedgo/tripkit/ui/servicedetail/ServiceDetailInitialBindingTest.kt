package com.skedgo.tripkit.ui.servicedetail

import android.view.LayoutInflater
import android.view.View
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.fragment.app.FragmentActivity
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.databinding.ServiceDetailFragmentListItemBinding
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceDetailInitialBindingTest : MockKTest() {
    @Before fun setup() { initRx() }
    @After fun cleanup() { ArchTaskExecutor.getInstance().setDelegate(null); tearDownRx() }

    @Test fun `initial row geometry does not grow when queued accessibility work drains`() {
        val queue = mutableListOf<Runnable>()
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) { queue.add(runnable) }
            override fun isMainThread() = true
        })
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight)
        com.skedgo.tripkit.DefaultTripPreferences(
            activity.getSharedPreferences("TripPreferences", android.content.Context.MODE_PRIVATE)
        ).setWheelchairPreferred(true)
        val formatter = mockk<GetStopTimeDisplayText>()
        every { formatter.execute(any()) } returns Observable.just("20:39")
        val row = ServiceDetailItemViewModel(formatter)
        row.setStop(activity, ServiceStop().apply {
            name = "Central Station"; code = "2000345"; setDepartureSecs(1795772340)
            setWheelchairAccessible(true)
        }, android.graphics.Color.BLUE, false)
        val binding = ServiceDetailFragmentListItemBinding.inflate(LayoutInflater.from(activity))
        binding.lifecycleOwner = activity
        binding.viewModel = row
        activity.setContentView(binding.root)
        fun height(): Int {
            binding.executePendingBindings()
            binding.root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            binding.root.layout(0, 0, 1080, binding.root.measuredHeight)
            return binding.root.height
        }
        val initial = height()
        queue.toList().forEach { it.run() }
        val settled = height()
        assertEquals("Late icon binding must not invalidate initial scroll geometry", settled, initial)
        assertNotNull(row.wheelchairIcon.value)
        row.onCleared()
    }
}
