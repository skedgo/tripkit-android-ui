package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.graphics.drawable.NinePatchDrawable
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.base.MockKTest
import io.mockk.*
import io.reactivex.Observable
import io.reactivex.Single
import io.reactivex.subjects.PublishSubject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceDetailItemViewModelTest: MockKTest() {

    private lateinit var viewModel: ServiceDetailItemViewModel
    private val getStopTimeDisplayText: GetStopTimeDisplayText = mockk(relaxed = true)
    private val context: Context = mockk(relaxed = true)
    private val stop: ServiceStop = mockk(relaxed = true)
    private val ninePatchDrawable: NinePatchDrawable = mockk(relaxed = true)

    @Before
    fun setup() {
        initRx()

        viewModel = ServiceDetailItemViewModel(getStopTimeDisplayText)
    }

    @After
    fun teardown() {
        tearDownRx()
    }

    @Test
    fun `setStop should update stop details and scheduledTime`() {
        every { stop.name } returns "Test Stop"
        every { getStopTimeDisplayText.execute(stop) } returns Observable.just("12:30 PM")

        viewModel.setStop(context, stop, _lineColor = 0xFF0000.toInt(), travelled = true)

        assertEquals("Test Stop", viewModel.stopName.get())
        assertEquals("12:30 PM", viewModel.scheduledTime.get())

        verify { getStopTimeDisplayText.execute(stop) }
    }

    @Test
    fun `setRealTimes shows only the real-time time on a single line`() {
        every { stop.displayTime } returns 1_796_796_780_000
        every { stop.departureSecs() } returns 1_796_796_780
        every { getStopTimeDisplayText.execute(stop, 1_796_796_900_000) } returns Observable.just("10:15")
        every { getStopTimeDisplayText.execute(stop, 1_796_796_780_000) } returns Observable.just("10:13")
        viewModel.stop = stop

        viewModel.setRealTimes(context, StopRealTimes(1_796_796_900, 1_796_796_900))

        assertEquals("10:15", viewModel.scheduledTime.get().toString())
    }

    @Test
    fun `setRealTimes without times keeps the timetable time`() {
        every { stop.name } returns "Test Stop"
        every { getStopTimeDisplayText.execute(stop) } returns Observable.just("10:13")
        viewModel.setStop(context, stop, _lineColor = 0, travelled = false)

        viewModel.setRealTimes(context, null)

        assertEquals("10:13", viewModel.scheduledTime.get())
    }

    @Test
    fun `a timetable time printed after the real-time time doesn't replace it`() {
        val timetableText = PublishSubject.create<String>()
        every { getStopTimeDisplayText.execute(stop) } returns timetableText
        every { stop.displayTime } returns 1_796_870_755_000
        every { stop.departureSecs() } returns 1_796_870_755
        every { getStopTimeDisplayText.execute(stop, 1_796_871_005_000) } returns Observable.just("13:30")
        viewModel.setStop(context, stop, _lineColor = 0, travelled = false)

        viewModel.setRealTimes(context, StopRealTimes(1_796_870_960, 1_796_871_005))
        timetableText.onNext("13:25")

        assertEquals("13:30", viewModel.scheduledTime.get().toString())
    }

    @Test
    fun `a poll without a time for the stop keeps the real-time time it shows`() {
        every { stop.displayTime } returns 1_796_870_755_000
        every { stop.departureSecs() } returns 1_796_870_755
        every { getStopTimeDisplayText.execute(stop, 1_796_871_005_000) } returns Observable.just("13:30")
        viewModel.stop = stop
        viewModel.setRealTimes(context, StopRealTimes(1_796_870_960, 1_796_871_005))

        viewModel.setRealTimes(context, null)

        assertEquals("13:30", viewModel.scheduledTime.get().toString())
    }

    @Test
    fun `an update with only an arrival keeps the real-time departure it shows`() {
        every { stop.displayTime } returns 1_796_870_755_000
        every { stop.departureSecs() } returns 1_796_870_755
        every { getStopTimeDisplayText.execute(stop, 1_796_871_005_000) } returns Observable.just("13:30")
        every { getStopTimeDisplayText.execute(stop, 1_796_870_755_000) } returns Observable.just("13:25")
        viewModel.stop = stop
        viewModel.setRealTimes(context, StopRealTimes(1_796_870_960, 1_796_871_005))

        viewModel.setRealTimes(context, StopRealTimes(1_796_871_100, null))

        assertEquals("13:30", viewModel.scheduledTime.get().toString())
    }

    @Test
    fun `an update with only an arrival keeps the timetabled departure`() {
        every { stop.name } returns "Test Stop"
        every { stop.displayTime } returns 1_796_870_755_000
        every { stop.departureSecs() } returns 1_796_870_755
        every { getStopTimeDisplayText.execute(stop) } returns Observable.just("13:25")
        viewModel.setStop(context, stop, _lineColor = 0, travelled = false)

        viewModel.setRealTimes(context, StopRealTimes(1_796_871_100, null))

        assertEquals("13:25", viewModel.scheduledTime.get().toString())
    }

    @Test
    fun `setDrawable should update lineDrawable based on LineDirection`() {
        every { ContextCompat.getDrawable(context, R.drawable.service_line_start) } returns ninePatchDrawable
        every { ContextCompat.getDrawable(context, R.drawable.service_line_middle) } returns ninePatchDrawable
        every { ContextCompat.getDrawable(context, R.drawable.service_line_end) } returns ninePatchDrawable

        // Test each direction
        viewModel.setDrawable(context, ServiceDetailItemViewModel.LineDirection.START)
        assertEquals(ninePatchDrawable, viewModel.lineDrawable.get())

        viewModel.setDrawable(context, ServiceDetailItemViewModel.LineDirection.MIDDLE)
        assertEquals(ninePatchDrawable, viewModel.lineDrawable.get())

        viewModel.setDrawable(context, ServiceDetailItemViewModel.LineDirection.END)
        assertEquals(ninePatchDrawable, viewModel.lineDrawable.get())
    }
}