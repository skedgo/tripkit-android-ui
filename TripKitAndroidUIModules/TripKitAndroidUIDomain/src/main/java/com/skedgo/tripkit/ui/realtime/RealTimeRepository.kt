package com.skedgo.tripkit.ui.realtime

import com.skedgo.tripkit.common.agenda.IRealTimeElement
import com.skedgo.tripkit.routing.RealTimeVehicle
import io.reactivex.Single

interface RealTimeRepository {

    fun getUpdates(region: String, elements: List<IRealTimeElement>): Single<List<RealTimeVehicle>>

    /** Full-service predictions, rather than the selected stop-only response. */
    fun getServiceUpdates(region: String, service: IRealTimeElement): Single<ServiceRealtimeUpdate> =
        getUpdates(region, listOf(service)).map { vehicles ->
            ServiceRealtimeUpdate(service.serviceTripId.orEmpty(), realtimeVehicle = vehicles.firstOrNull())
        }

    /** Map locations may include alternatives that are not assigned to the requested services. */
    fun getMapUpdates(region: String, elements: List<IRealTimeElement>): Single<List<RealTimeVehicle>> =
        getUpdates(region, elements)
}