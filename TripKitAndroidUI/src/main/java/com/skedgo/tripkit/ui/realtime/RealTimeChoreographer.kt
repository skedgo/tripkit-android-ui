package com.skedgo.tripkit.ui.realtime

import com.skedgo.tripkit.common.agenda.IRealTimeElement
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.util.TimeUtils
import com.skedgo.tripkit.routing.RealTimeVehicle
import io.reactivex.Observable
import java.util.concurrent.TimeUnit
import javax.inject.Inject

private const val UPDATE_INTERVAL = TimeUtils.InMillis.SECOND * 15

open class RealTimeChoreographer @Inject constructor(
    private val realTimeRepository: RealTimeRepository
) {

    open fun getRealTimeResults(
        region: Region,
        elements: List<IRealTimeElement>
    ): Observable<List<RealTimeVehicle>> {
        return realTimeRepository.getUpdates(region.name!!, elements)
            .toObservable()
            .onErrorResumeNext(Observable.empty<List<RealTimeVehicle>>())
            .repeatWhen { observable -> observable.delay(UPDATE_INTERVAL, TimeUnit.MILLISECONDS) }
    }

    open fun getRealTimeResultsFromCleanElements(
        region: Region, elements: List<IRealTimeElement?>
    ): Observable<List<RealTimeVehicle>> {
        return getRealTimeResults(region, cleanSegments(elements))
    }

    /** Poll all map locations without treating alternative vehicles as service assignments. */
    open fun getMapRealTimeResults(
        region: Region, elements: List<IRealTimeElement?>
    ): Observable<List<RealTimeVehicle>> =
        realTimeRepository.getMapUpdates(region.name!!, cleanSegments(elements))
            .toObservable()
            .onErrorResumeNext(Observable.empty<List<RealTimeVehicle>>())
            .repeatWhen { observable -> observable.delay(UPDATE_INTERVAL, TimeUnit.MILLISECONDS) }

    /** Polls predictions for every stop of a service, at the same cadence as the timetable. */
    open fun getServiceRealTimeResults(
        region: String, serviceTripId: String, operator: String?
    ): Observable<List<StopPrediction>> =
        realTimeRepository.getServiceUpdates(region, serviceTripId, operator)
            .toObservable()
            .onErrorResumeNext(Observable.empty<List<StopPrediction>>())
            .repeatWhen { observable -> observable.delay(UPDATE_INTERVAL, TimeUnit.MILLISECONDS) }

    private fun cleanSegments(elements: List<IRealTimeElement?>?): List<IRealTimeElement> {
        return elements.orEmpty()
            .filter { it != null }
            .map { it!! }
            .distinctBy { Triple(it.serviceTripId, it.startStopCode, it.endStopCode) }
    }
}