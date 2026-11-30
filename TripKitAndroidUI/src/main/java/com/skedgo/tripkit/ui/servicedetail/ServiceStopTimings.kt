package com.skedgo.tripkit.ui.servicedetail

import com.skedgo.tripkit.ui.realtime.ServiceStopPrediction

/** Current visit times. Originals stay on the row for status comparisons. */
internal data class ServiceStopTiming(val code: String, val arrival: Long?, val departure: Long?)

/** Mirrors TKRealTimeFetcher.update's full-service branch, including refresh deltas. */
internal fun updateServiceStopTimings(current: List<ServiceStopTiming>, predictions: List<ServiceStopPrediction>): List<ServiceStopTiming> {
    val arrivals = mutableMapOf<String, Long>()
    val departures = mutableMapOf<String, Long>()
    predictions.forEach {
        if (it.arrival != null) arrivals[it.stopCode] = it.arrival!! else arrivals.remove(it.stopCode)
        if (it.departure != null) departures[it.stopCode] = it.departure!! else departures.remove(it.stopCode)
    }
    var delay = 0L
    return current.map { visit ->
        val newArrival = arrivals[visit.code]
        val newDeparture = departures[visit.code]
        if (newArrival != null && visit.arrival != null) delay = newArrival - visit.arrival
        if (newDeparture != null && visit.departure != null) delay = newDeparture - visit.departure
        ServiceStopTiming(visit.code,
            newArrival ?: visit.arrival?.let { if (kotlin.math.abs(delay) > 1) it + delay else it },
            newDeparture ?: visit.departure?.let { if (kotlin.math.abs(delay) > 1) it + delay else it })
    }
}
