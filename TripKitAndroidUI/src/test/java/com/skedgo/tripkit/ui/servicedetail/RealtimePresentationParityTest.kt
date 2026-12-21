package com.skedgo.tripkit.ui.servicedetail

import android.content.res.Configuration
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import com.google.gson.JsonParser
import com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.base.MockKTest
import com.skedgo.tripkit.ui.databinding.ServiceDetailFragmentListItemBinding
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.timetables.GetRealtimeText
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import org.joda.time.DateTimeZone
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RealtimePresentationParityTest : MockKTest() {
    @Before fun setup() { initRx() }
    @After fun cleanup() { tearDownRx() }
    private fun fixture(name: String) = JsonParser.parseReader(javaClass.getResourceAsStream("/parity/$name")!!.reader()).asJsonArray

    @Test fun `actual iOS status fixture matches both themes and all presentation entrypoints`() {
        val inputs = fixture("status-input.json")
        val expected = fixture("status-ios.json")
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val app = RuntimeEnvironment.getApplication()
            val configuration = Configuration(app.resources.configuration).apply { uiMode = Configuration.UI_MODE_TYPE_NORMAL or night }
            val context = android.view.ContextThemeWrapper(app.createConfigurationContext(configuration), R.style.AppTheme)
            inputs.forEachIndexed { i, item ->
                val input = item.asJsonObject
                val original = input["original"].asLong
                val predicted = input["predicted"].asLong
                val realtime = input["realtime"].asBoolean
                val cancelled = input["cancelled"].asBoolean
                val capable = input["capable"].asBoolean
                val resource = when (expected[i].asJsonObject["color"].asString) {
                    "warning" -> R.color.tripKitWarning
                    "error" -> R.color.tripKitError
                    "success" -> R.color.tripKitSuccess
                    else -> R.color.black1
                }
                val entry = TimetableEntry().apply {
                    serviceTime = original; startTimeInSecs = original
                    realTimeDeparture = if (realtime) predicted.toInt() else 0
                    realTimeStatus = if (!capable) RealTimeStatus.INCAPABLE else if (realtime) RealTimeStatus.IS_REAL_TIME else RealTimeStatus.CAPABLE
                    isCancelled = cancelled
                }
                val formatter = GetRealtimeText(context, mockk(relaxed = true))
                val header = formatter.execute(DateTimeZone.UTC, entry)
                val table = formatter.getWithIsOnTime(DateTimeZone.UTC, entry)
                assertEquals(input["name"].asString, resource, header.second)
                assertEquals(header.first, table.first)
                assertEquals(resource, table.second)
                val delay = expected[i].asJsonObject["delay"].asInt
                if (delay != 0) assertTrue(header.first, header.first.startsWith(kotlin.math.abs(delay).toString()))
                val stopText = mockk<GetStopTimeDisplayText>()
                every { stopText.execute(any()) } returns Observable.just("22:07\n22:08")
                val row = ServiceDetailItemViewModel(stopText)
                row.setStop(context, ServiceStop().apply { code = "central"; setDepartureSecs(original) }, 0, false)
                row.updateRealtimeStatus(realtime && capable, cancelled)
                row.updateTimes(null, predicted)
                val binding = ServiceDetailFragmentListItemBinding.inflate(LayoutInflater.from(context))
                binding.viewModel = row
                binding.executePendingBindings()
                assertEquals(ContextCompat.getColor(context, resource), binding.time.currentTextColor)
                assertEquals("22:07\n22:08", binding.time.text.toString())
                row.onCleared()
            }
        }
    }

    @Test fun `incoming row stays muted for both displayed times`() {
        val context = RuntimeEnvironment.getApplication()
        val formatter = mockk<GetStopTimeDisplayText>()
        every { formatter.execute(any()) } returns Observable.just("22:07\n22:08")
        val row = ServiceDetailItemViewModel(formatter)
        row.setStop(context, ServiceStop().apply { code = "before"; setDepartureSecs(1700000000) }, 0, true)
        row.updateRealtimeStatus(true, false)
        row.updateTimes(1700000300, 1700000360)
        assertEquals(ContextCompat.getColor(context, R.color.black1), row.scheduledTimeTextColor.get())
        row.onCleared()
    }
}
