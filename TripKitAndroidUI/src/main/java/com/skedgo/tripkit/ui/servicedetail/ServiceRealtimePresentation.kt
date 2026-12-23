package com.skedgo.tripkit.ui.servicedetail

import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate

/** Copies assigned vehicle metadata and attaches the selected stop's explicit estimate. */
internal fun ServiceRealtimeUpdate.vehiclesFor(entry: TimetableEntry): List<RealTimeVehicle> {
    val prediction = stops.orEmpty().lastOrNull { it.stopCode == entry.startStopCode }
    val primary = realtimeVehicle
    val assigned = if (primary != null || prediction != null) RealTimeVehicle().apply {
        serviceTripId = serviceTripID
        startStopCode = entry.startStopCode
        endStopCode = entry.endStopCode
        arriveAtStartStopTime = prediction?.departure ?: prediction?.arrival ?: 0
        arriveAtEndStopTime = stops.orEmpty().lastOrNull { it.stopCode == entry.endStopCode }?.arrival ?: 0
        if (primary != null) {
            location = primary.location; label = primary.label; lastUpdateTime = primary.lastUpdateTime
            setOccupancy(primary.occupancy?.value); components = primary.components; icon = primary.icon
            alerts = primary.alerts
        }
    } else null
    return listOfNotNull(assigned) + realtimeVehicleAlternatives.orEmpty()
}
