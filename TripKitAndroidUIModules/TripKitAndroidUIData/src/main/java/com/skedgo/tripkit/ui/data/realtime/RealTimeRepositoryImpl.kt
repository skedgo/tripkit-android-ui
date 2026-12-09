package com.skedgo.tripkit.ui.data.realtime

import com.skedgo.tripkit.common.agenda.IRealTimeElement
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.ui.realtime.RealTimeRepository
import com.skedgo.tripkit.ui.realtime.ServiceRealTime
import io.reactivex.Observable
import io.reactivex.Single
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject

private const val LATEST_ENDPOINT = "latest.json"

class RealTimeRepositoryImpl @Inject constructor(
    private val latestApi: LatestApi,
    private val regionService: RegionService
) : RealTimeRepository {

    override fun getUpdates(
        region: String,
        elements: List<IRealTimeElement>
    ): Single<List<RealTimeVehicle>> = requestUpdates(region, elements, false)

    override fun getMapUpdates(
        region: String,
        elements: List<IRealTimeElement>
    ): Single<List<RealTimeVehicle>> = requestUpdates(region, elements, true)

    override fun getServiceUpdates(
        region: String,
        serviceTripId: String,
        operator: String?
    ): Single<ServiceRealTime> {
        val service = ImmutableLatestService.builder()
            .operator(operator.orEmpty())
            .serviceTripID(serviceTripId)
            .build()

        // The response can include other trips run by the same vehicle
        return request(region, listOf(service))
            .map { latestResponse ->
                val services = latestResponse.services().filter { it.serviceTripID() == serviceTripId }
                ServiceRealTime(
                    vehicle = services.firstNotNullOfOrNull { it.toRealTimeVehicles().firstOrNull() },
                    stops = services.flatMap { it.toStopPredictions() }
                )
            }
    }

    private fun requestUpdates(
        region: String,
        elements: List<IRealTimeElement>,
        includeAlternatives: Boolean
    ): Single<List<RealTimeVehicle>> =
        // Deferred so that each poll reads the elements' current times
        Single.defer {
            val latestServices = elements.map {
                ImmutableLatestService.builder()
                    .operator(it.operator)
                    .serviceTripID(it.serviceTripId)
                    .startStopCode(it.startStopCode)
                    .endStopCode(it.endStopCode)
                    .startTime(it.startTimeInSeconds)
                    .build()
            }
            request(region, latestServices)
        }
            .map { latestResponse ->
                latestResponse.services().flatMap {
                    if (includeAlternatives) it.toMapRealTimeVehicles() else it.toRealTimeVehicles()
                }
            }

    private fun request(region: String, services: List<LatestService>): Single<LatestResponse> =
        regionService.getRegionByNameAsync(region)
            .flatMap {
                Observable.fromIterable(it.getURLs())
            }
            .map {
                it.toHttpUrlOrNull()!!
                    .newBuilder()
                    .addPathSegment(LATEST_ENDPOINT)
                    .build()
                    .toString()
            }
            .map { url ->
                val requestBody = ImmutableLatestRequestBody.builder()
                    .region(region)
                    .services(services)
                    .build()

                latestApi.request(url, requestBody)
            }
            .scan { a, b -> a.onErrorResumeNext { b } }
            .lastOrError()
            .flatMap { it }
}
