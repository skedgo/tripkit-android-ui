package com.skedgo.tripkit.ui.servicedetail

import com.google.gson.Gson
import com.skedgo.tripkit.ServiceResponse
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.data.realtime.LatestResponse
import com.skedgo.tripkit.ui.data.realtime.toStopPredictions
import com.skedgo.tripkit.ui.realtime.StopPrediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Uses service.json and latest.json captured from beta for Darwin's route 24, which calls at
 * stop 046 at the start of its loop and again near the end.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ApplyStopPredictionsTest {

    private fun json(name: String): String =
        javaClass.getResourceAsStream("/$name.json")!!.bufferedReader().use { it.readText() }

    private val stops: List<ServiceStop> by lazy {
        Gson().fromJson(json("service-darwin-loop-stopSequence"), ServiceResponse::class.java)
            .shapes().flatMap { it.stops.orEmpty() }
    }

    private val predictions: List<StopPrediction> by lazy {
        Gson().fromJson(json("latest-darwin-loop-stopSequence"), LatestResponse::class.java)
            .services().first { it.serviceTripID() == "863918122_B033" }
            .toStopPredictions()
    }

    @Test
    fun `fixtures cover a loop`() {
        assertEquals(
            listOf("046", "047", "023", "024", "025", "643", "644", "841", "844", "655", "980",
                "979", "843", "421", "143", "144", "046", "047", "900"),
            stops.map { it.code }
        )
        assertEquals(listOf("16", "17", "18", "19"), predictions.map { it.stopSequence })
    }

    @Test
    fun `loop back visit gets the prediction while the first visit keeps its timetable`() {
        val realTimes = applyStopPredictions(stops, predictions)

        // The bus is long past the start of the run
        (0..14).forEach { assertNull("stop $it", realTimes[it]) }

        assertEquals(StopRealTimes(1_796_796_647, 1_796_796_650), realTimes[15])
        assertEquals(StopRealTimes(1_796_796_751, 1_796_796_769), realTimes[16])
        assertEquals(StopRealTimes(1_796_796_801, 1_796_796_817), realTimes[17])
        assertEquals(StopRealTimes(1_796_796_857, 1_796_796_887), realTimes[18])
    }

    @Test
    fun `stop without a prediction keeps its time`() {
        val withoutLoopBack047 = predictions.filterNot { it.stopSequence == "18" }

        val realTimes = applyStopPredictions(stops, withoutLoopBack047)

        // The loop back 046 departs 11 s early, but the backend projects delays, not the app
        assertEquals(StopRealTimes(1_796_796_751, 1_796_796_769), realTimes[16])
        assertNull(realTimes[17])
        assertEquals(StopRealTimes(1_796_796_857, 1_796_796_887), realTimes[18])
    }

    @Test
    fun `a prediction with only an arrival leaves the departure to the stop`() {
        val arrivalOnly = predictions.map { if (it.stopSequence == "17") it.copy(departure = null) else it }

        val realTimes = applyStopPredictions(stops, arrivalOnly)

        assertEquals(StopRealTimes(1_796_796_751, null), realTimes[16])
    }

    @Test
    fun `without keys in the response stops match by stop code`() {
        val realTimes = applyStopPredictions(stops, predictions.map { it.copy(stopSequence = null) })

        assertMatchedByStopCode(realTimes)
    }

    @Test
    fun `stops without keys match by stop code`() {
        stops.forEach { it.stopSequence = null }

        val realTimes = applyStopPredictions(stops, predictions)

        assertMatchedByStopCode(realTimes)
    }

    private fun assertMatchedByStopCode(realTimes: List<StopRealTimes?>) {
        assertEquals(StopRealTimes(1_796_796_647, 1_796_796_650), realTimes[15])
        assertEquals(StopRealTimes(1_796_796_751, 1_796_796_769), realTimes[16])
        assertEquals(StopRealTimes(1_796_796_857, 1_796_796_887), realTimes[18])

        // A stop code can't tell the visits of a loop apart, so the first 046 gets the loop back's
        assertEquals(StopRealTimes(1_796_796_751, 1_796_796_769), realTimes[0])
    }

    @Test
    fun `real-time stop times in service json are each stop's own`() {
        // Sydney light rail L2 captured from beta, about four minutes late (RM26721)
        val sydneyStops = Gson()
            .fromJson(json("service-sydney-lightrail-realTimeStops"), ServiceResponse::class.java)
            .shapes().flatMap { it.stops.orEmpty() }

        val realTimes = sydneyStops.map { it.serviceRealTimes() }

        // Central Chalmers Street, timetabled to leave at 1_796_870_755
        assertEquals(StopRealTimes(1_796_870_960, 1_796_871_005), realTimes[6])
        // The first stop only departs and the last only arrives
        assertEquals(StopRealTimes(null, 1_796_869_740), realTimes[0])
        assertEquals(StopRealTimes(1_796_872_042, null), realTimes[13])
    }

    @Test
    fun `stops without real-time stop times keep their timetable`() {
        stops.forEach { assertNull(it.code, it.serviceRealTimes()) }
    }
}
