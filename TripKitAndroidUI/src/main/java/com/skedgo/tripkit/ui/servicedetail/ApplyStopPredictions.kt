package com.skedgo.tripkit.ui.servicedetail

import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.realtime.StopPrediction
import kotlin.math.abs

/** Real-time times of a service stop, in seconds; 0 where the stop has no such time, as in [ServiceStop]. */
data class StopRealTimes(val arrival: Long, val departure: Long)

/**
 * The real-time that `service.json` has for these stops, as predictions like a whole-service
 * `latest.json`'s, so that a later poll simply replaces them.
 */
fun List<ServiceStop>.realTimePredictions(): List<StopPrediction> = mapNotNull { stop ->
    val code = stop.code ?: return@mapNotNull null
    if (stop.realTimeArrival == null && stop.realTimeDeparture == null) return@mapNotNull null
    StopPrediction(code, stop.stopSequence, stop.realTimeArrival, stop.realTimeDeparture)
}

/**
 * Applies a whole-service `latest.json` to the [stops] of a service, mirroring TripKit iOS.
 *
 * Returns an entry per stop, null where it keeps its timetable: the stops before the first
 * prediction. A stop without a prediction after one is shifted by the latest delay.
 */
fun applyStopPredictions(
    stops: List<ServiceStop>,
    predictions: List<StopPrediction>
): List<StopRealTimes?> {
    // A stop code isn't enough for services that stop somewhere more than once, such as loops,
    // so match on the stop sequence where both the server and the stop have one.
    val bySequence = predictions.filter { it.stopSequence != null }.associateBy { it.stopSequence }
    val byStopCode = predictions.associateBy { it.stopCode }

    var hasPrediction = false
    var delay = 0L
    return stops.map { stop ->
        val code = stop.code ?: return@map null
        val sequence = stop.stopSequence
        val prediction = if (bySequence.isNotEmpty() && sequence != null) {
            bySequence[sequence]
        } else {
            byStopCode[code]
        }

        var arrival = stop.arrivalTime
        var departure = stop.departureSecs()
        prediction?.arrival?.let {
            if (arrival != 0L) delay = it - arrival
            arrival = it
        }
        prediction?.departure?.let {
            if (departure != 0L) delay = it - departure
            departure = it
        }
        if (prediction?.arrival == null && arrival != 0L && abs(delay) > 1) {
            arrival += delay
        }
        if (prediction?.departure == null && departure != 0L && abs(delay) > 1) {
            departure += delay
        }

        hasPrediction = hasPrediction || prediction != null
        if (hasPrediction) StopRealTimes(arrival, departure) else null
    }
}
