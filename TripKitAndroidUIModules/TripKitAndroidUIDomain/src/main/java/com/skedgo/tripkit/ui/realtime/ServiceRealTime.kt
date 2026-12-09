package com.skedgo.tripkit.ui.realtime

import com.skedgo.tripkit.routing.RealTimeVehicle

/** A whole-service `latest.json`: the service's vehicle, if tracked, and predictions for its stops. */
data class ServiceRealTime(
    val vehicle: RealTimeVehicle?,
    val stops: List<StopPrediction>
)
