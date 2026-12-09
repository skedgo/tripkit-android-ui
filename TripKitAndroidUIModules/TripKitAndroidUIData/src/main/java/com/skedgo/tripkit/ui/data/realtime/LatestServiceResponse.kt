package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.annotations.JsonAdapter
import com.skedgo.tripkit.common.model.realtimealert.RealtimeAlert
import com.skedgo.tripkit.routing.RealTimeVehicle
import org.immutables.gson.Gson
import org.immutables.value.Value

@Value.Immutable
@Gson.TypeAdapters
@Value.Style(passAnnotations = [JsonAdapter::class])
@JsonAdapter(GsonAdaptersLatestServiceResponse::class)
interface LatestServiceResponse {
    fun serviceTripID(): String
    fun startStopCode(): String?
    fun endStopCode(): String?

    fun startTime(): Long? = 0
    fun endTime(): Long? = 0
    fun lastUpdate(): Long?
    fun realtimeVehicle(): RealTimeVehicle?
    fun realtimeVehicleAlternatives(): List<RealTimeVehicle>?
    fun realtimeAlternativeVehicle(): List<RealTimeVehicle>?
    fun alerts(): List<RealtimeAlert>?
    fun stops(): List<LatestStop>?
}
