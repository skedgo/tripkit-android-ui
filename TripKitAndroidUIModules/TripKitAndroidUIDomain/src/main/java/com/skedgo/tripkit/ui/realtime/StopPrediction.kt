package com.skedgo.tripkit.ui.realtime

/** A real-time prediction for one stop of a service, from a whole-service `latest.json`. Times are in seconds. */
data class StopPrediction(
    val stopCode: String,
    /** Tells apart the visits of a stop that a service makes more than once. Only compare it for equality. */
    val stopSequence: String?,
    val arrival: Long?,
    val departure: Long?
)
