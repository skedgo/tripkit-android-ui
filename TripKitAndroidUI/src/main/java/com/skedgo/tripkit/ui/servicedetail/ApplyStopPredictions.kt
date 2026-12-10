package com.skedgo.tripkit.ui.servicedetail

import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.realtime.StopPrediction

/** Real-time times of a service stop, in seconds; 0 where the stop has no such time, as in [ServiceStop]. */
data class StopRealTimes(val arrival: Long, val departure: Long)

/**
 * The real-time that `service.json` has for this stop, null where it has none, so that it keeps its
 * timetable.
 */
fun ServiceStop.serviceRealTimes(): StopRealTimes? {
    val arrival = realTimeArrival
    val departure = realTimeDeparture
    if (arrival == null && departure == null) return null
    return StopRealTimes(arrival ?: arrivalTime, departure ?: departureSecs())
}

/**
 * Applies a whole-service `latest.json` to the [stops] of a service.
 *
 * Returns an entry per stop, null where the response has no prediction for it, so that it keeps
 * what it shows. The server projects delays, so a stop isn't shifted by another stop's delay.
 */
fun applyStopPredictions(
    stops: List<ServiceStop>,
    predictions: List<StopPrediction>
): List<StopRealTimes?> {
    // A stop code isn't enough for services that stop somewhere more than once, such as loops,
    // so match on the stop sequence where both the server and the stop have one.
    val bySequence = predictions.filter { it.stopSequence != null }.associateBy { it.stopSequence }
    val byStopCode = predictions.associateBy { it.stopCode }

    return stops.map { stop ->
        val code = stop.code ?: return@map null
        val sequence = stop.stopSequence
        val prediction = if (bySequence.isNotEmpty() && sequence != null) {
            bySequence[sequence]
        } else {
            byStopCode[code]
        } ?: return@map null
        StopRealTimes(prediction.arrival ?: stop.arrivalTime, prediction.departure ?: stop.departureSecs())
    }
}
