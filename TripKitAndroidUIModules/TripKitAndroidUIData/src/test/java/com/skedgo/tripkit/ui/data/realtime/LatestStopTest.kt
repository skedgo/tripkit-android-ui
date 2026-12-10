package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LatestStopTest {

    @Test fun `whole service request leaves out the start stop and time`() {
        val body = ImmutableLatestRequestBody.builder()
            .region("AU_NT_Darwin")
            .addServices(
                ImmutableLatestService.builder()
                    .operator("CDC Northern Territory")
                    .serviceTripID("863918122_B033")
                    .build()
            )
            .build()

        val service = JsonParser.parseString(Gson().toJson(body))
            .asJsonObject.getAsJsonArray("services")[0].asJsonObject
        assertEquals("863918122_B033", service.get("serviceTripID").asString)
        assertFalse(service.has("startStopCode"))
        assertFalse(service.has("startTime"))
    }
}
