package com.skedgo.tripkit.ui.realtime

import com.skedgo.tripkit.routing.RealTimeVehicle

/** Full-service latest.json snapshot; stop predictions do not require a located vehicle. */
data class ServiceRealtimeUpdate(
    val serviceTripID: String,
    val stops: List<ServiceStopPrediction>? = emptyList(),
    val realtimeVehicle: RealTimeVehicle? = null,
    val realtimeVehicleAlternatives: List<RealTimeVehicle>? = emptyList()
)

/** Explicit API estimates, in epoch seconds. Missing values remain absent. */
data class ServiceStopPrediction(
    val stopCode: String,
    val arrival: Long? = null,
    val departure: Long? = null,
    val stopSequence: String? = null
)
