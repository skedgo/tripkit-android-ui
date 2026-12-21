package com.skedgo.tripkit.ui.servicedetail

import com.google.gson.JsonParser
import com.skedgo.tripkit.ui.realtime.ServiceStopPrediction
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceStopTimingsTest {
    private fun json(name: String) = JsonParser.parseReader(javaClass.getResourceAsStream("/parity/$name")!!.reader()).asJsonArray
    @Test fun `same fixture matches actual pinned iOS updater including every downstream time and refresh`() {
        val input = json("fixtures-input.json")
        val expected = json("fixtures-ios.json")
        input.forEachIndexed { index, fixture ->
            val value = fixture.asJsonObject
            fun timings(array: com.google.gson.JsonArray) = array.map {
                val row = it.asJsonObject
                fun time(key: String) = row.get(key)?.takeUnless { it.isJsonNull }?.asLong
                ServiceStopTiming(row["stopCode"].asString, time("arrival"), time("departure"))
            }
            var current = timings(value["visits"].asJsonArray)
            value["updates"].asJsonArray.forEachIndexed { refresh, update ->
                val predictions = timings(update.asJsonArray).map { ServiceStopPrediction(it.code, it.arrival, it.departure) }
                current = updateServiceStopTimings(current, predictions)
                val wanted = timings(expected[index].asJsonObject["states"].asJsonArray[refresh].asJsonArray)
                assertEquals("${value["name"]} refresh=$refresh", wanted, current)
            }
        }
    }
    @Test fun `absent explicit estimates leave schedules unchanged rather than inventing delay`() {
        val original = listOf(ServiceStopTiming("a", null, 1000), ServiceStopTiming("b", 1200, null))
        assertEquals(original, updateServiceStopTimings(original, emptyList()))
    }
}
