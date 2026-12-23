package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.*
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate
import com.skedgo.tripkit.ui.realtime.ServiceStopPrediction
import org.joda.time.DateTime
import java.lang.reflect.Type

/** LatestStop accepts seconds or ISO8601, as TKAPI.OptionalISO8601OrSecondsSince1970 does. */
class ServiceRealtimeResponseAdapter : JsonDeserializer<ServiceRealtimeResponse> {
    override fun deserialize(json: JsonElement, type: Type, context: JsonDeserializationContext): ServiceRealtimeResponse {
        fun JsonObject.time(key: String): Long? = get(key)?.takeUnless { it.isJsonNull }?.let {
            if (it.asJsonPrimitive.isNumber) it.asLong else DateTime.parse(it.asString).millis / 1000
        }
        return ServiceRealtimeResponse(json.asJsonObject.getAsJsonArray("services").map { value ->
            val service = value.asJsonObject
            val stops = service.getAsJsonArray("stops")?.map { stop ->
                val item = stop.asJsonObject
                ServiceStopPrediction(
                    stopCode = item["stopCode"].asString,
                    arrival = item.time("arrival"),
                    departure = item.time("departure"),
                    stopSequence = item["stopSequence"]?.takeUnless { it.isJsonNull }?.asString
                )
            }.orEmpty()
            ServiceRealtimeUpdate(service["serviceTripID"].asString, stops,
                service["realtimeVehicle"]?.takeUnless { it.isJsonNull }?.let { context.deserialize<RealTimeVehicle>(it, RealTimeVehicle::class.java) },
                service.getAsJsonArray("realtimeVehicleAlternatives")?.map { context.deserialize<RealTimeVehicle>(it, RealTimeVehicle::class.java) }.orEmpty())
        })
    }
}

/** A full-service request must not send a selected-stop code or scheduled visit time. */
internal fun fullServiceRequest(region: String, trip: String, operator: String): Map<String, Any> = mapOf(
    "region" to region, "block" to false,
    "services" to listOf(mapOf("serviceTripID" to trip, "operator" to operator, "operatorID" to ""))
)
