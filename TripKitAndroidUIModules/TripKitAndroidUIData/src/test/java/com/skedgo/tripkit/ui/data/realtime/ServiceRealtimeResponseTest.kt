package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class ServiceRealtimeResponseTest {
    @Test fun `full service request omits stop constraints while timetable request remains separate`() {
        val body = fullServiceRequest("AU_NSW_Sydney", "L3-fixture", "operator")
        val service = (body["services"] as List<*>).single() as Map<*, *>
        assertEquals(setOf("serviceTripID", "operator", "operatorID"), service.keys)
        assertEquals("L3-fixture", service["serviceTripID"])
        assertEquals(false, body["block"])
    }
    @Test fun `full service payload keeps distinct arrival departure without requiring a vehicle`() {
        val response = Gson().fromJson("""{"services":[{"serviceTripID":"L3-fixture","stops":[
          {"stopCode":"central","departure":1700000360},
          {"stopCode":"surry","arrival":"2023-11-14T22:23:20Z","departure":1700000660}]}]}""", ServiceRealtimeResponse::class.java)
        val service = response.services.single()
        assertEquals("L3-fixture", service.serviceTripID)
        assertNull(service.realtimeVehicle)
        assertNull(service.stops!![0].arrival)
        assertEquals(1700000360L, service.stops!![0].departure)
        assertEquals(1700000600L, service.stops!![1].arrival)
        assertEquals(1700000660L, service.stops!![1].departure)
    }
    @Test fun `missing stops retain vehicle metadata independently`() {
        val service = Gson().fromJson("""{"services":[{"serviceTripID":"trip","realtimeVehicle":{"lastUpdate":1700000000,"occupancy":"MANY_SEATS_AVAILABLE"}}]}""", ServiceRealtimeResponse::class.java).services.single()
        assertTrue(service.stops!!.isEmpty())
        assertEquals(1700000000L, service.realtimeVehicle!!.lastUpdateTime)
        assertNotNull(service.realtimeVehicle!!.occupancy)
    }
}
