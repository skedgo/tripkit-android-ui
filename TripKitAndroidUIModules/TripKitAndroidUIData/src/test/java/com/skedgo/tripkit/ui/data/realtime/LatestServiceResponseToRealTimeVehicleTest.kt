package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class LatestServiceResponseToRealTimeVehicleTest {
    private fun response(trip: String, actual: Boolean = false, prediction: Boolean = false): LatestServiceResponse = Gson().fromJson(
        """{
          "serviceTripID": "$trip", "startStopCode": "3052", "startTime": ${if (actual || prediction) 1786555000 else 0},
          ${if (actual) "\"realtimeVehicle\": {\"label\": \"own-$trip\", \"occupancy\": \"MANY_SEATS_AVAILABLE\", \"location\": {\"lat\": -35.28, \"lng\": 149.13}}," else ""}
          "realtimeVehicleAlternatives": [
            {"label": "other-bus", "occupancy": "FULL", "lastUpdate": 1786554900,
             "location": {"lat": -35.29, "lng": 149.14}}
          ],
          "realtimeAlternativeVehicle": [
            {"label": "legacy-bus", "lastUpdate": 1786554901,
             "location": {"lat": -35.30, "lng": 149.15}}
          ]
        }""", LatestServiceResponse::class.java)

    @Test fun `scheduled departure with only alternatives has no service vehicle`() {
        assertTrue(response("scheduled").toRealTimeVehicles().isEmpty())
    }

    @Test fun `actual vehicle retains its service ownership occupancy and arrival mapping`() {
        val vehicle = response("assigned", true).toRealTimeVehicles().single()
        assertEquals("own-assigned", vehicle.label)
        assertEquals("assigned", vehicle.serviceTripId)
        assertNotNull(vehicle.occupancy)
        assertEquals("3052", vehicle.startStopCode)
        assertEquals(1786555000L, vehicle.arriveAtStartStopTime)
    }

    @Test fun `same route services never acquire each others alternatives`() {
        val scheduled = response("scheduled")
        val assigned = response("assigned", true)
        val updates = listOf(scheduled, assigned).flatMap { it.toRealTimeVehicles() }
        assertEquals(listOf("assigned"), updates.map { it.serviceTripId })
        assertEquals(listOf("own-assigned"), updates.map { it.label })
    }
    @Test fun `maps retain modern and legacy alternatives without rewriting their ownership`() {
        val response = response("assigned", true)
        val alternative = response.realtimeVehicleAlternatives()!!.single()
        alternative.serviceTripId = "another-trip"
        alternative.startStopCode = "another-stop"
        val mapVehicles = response.toMapRealTimeVehicles()
        assertEquals(listOf("own-assigned", "other-bus", "legacy-bus"), mapVehicles.map { it.label })
        assertEquals("another-trip", alternative.serviceTripId)
        assertEquals("another-stop", alternative.startStopCode)
        assertNull(response.realtimeAlternativeVehicle()!!.single().serviceTripId)
        assertEquals(listOf("assigned"), response.toRealTimeVehicles().map { it.serviceTripId })
    }

    @Test fun `explicit stop prediction survives without an assigned vehicle`() {
        val vehicle = response("predicted", prediction = true).toRealTimeVehicles().single()
        assertEquals("predicted", vehicle.serviceTripId)
        assertEquals("3052", vehicle.startStopCode)
        assertEquals(1786555000L, vehicle.arriveAtStartStopTime)
        assertNull(vehicle.location)
        assertNull(vehicle.occupancy)
        assertEquals(0L, vehicle.lastUpdateTime)
        assertTrue(vehicle.components.isNullOrEmpty())
    }
    @Test fun `explicit arrival survives without a departure or vehicle`() {
        val value = Gson().fromJson("""{"serviceTripID":"arrival","endStopCode":"dest","endTime":1786555600}""", LatestServiceResponse::class.java)
        val vehicle = value.toRealTimeVehicles().single()
        assertEquals("dest", vehicle.endStopCode)
        assertEquals(1786555600L, vehicle.arriveAtEndStopTime)
        assertNull(vehicle.location)
    }

}
