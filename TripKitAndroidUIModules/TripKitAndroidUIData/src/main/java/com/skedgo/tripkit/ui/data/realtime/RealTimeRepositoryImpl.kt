package com.skedgo.tripkit.ui.data.realtime

import com.skedgo.tripkit.common.agenda.IRealTimeElement
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.routing.RealTimeVehicle
import com.skedgo.tripkit.ui.realtime.RealTimeRepository
import io.reactivex.Observable
import io.reactivex.Single
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject

private const val LATEST_ENDPOINT = "latest.json"

class RealTimeRepositoryImpl @Inject constructor(
    private val latestApi: LatestApi,
    private val regionService: RegionService
) : RealTimeRepository {

    override fun getServiceUpdates(region: String, service: IRealTimeElement): Single<com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate> =
        regionService.getRegionByNameAsync(region).firstOrError().flatMap { regionInfo ->
            val requests = regionInfo.getURLs().orEmpty().map { base ->
                val url = base.toHttpUrlOrNull()!!.newBuilder().addPathSegment(LATEST_ENDPOINT).build().toString()
                // iOS TKRealTimeFetcher.updateables(for: services) deliberately omits stop/time.
                latestApi.requestService(url, fullServiceRequest(region, service.serviceTripId.orEmpty(), service.operator.orEmpty())).map { response -> response.services.first { it.serviceTripID == service.serviceTripId } }
            }
            if (requests.isEmpty()) Single.error(IllegalStateException("No region servers"))
            else requests.reduce { previous, next -> previous.onErrorResumeNext { next } }
        }

    override fun getUpdates(
        region: String,
        elements: List<IRealTimeElement>
    ): Single<List<RealTimeVehicle>> = requestUpdates(region, elements, false)

    override fun getMapUpdates(
        region: String,
        elements: List<IRealTimeElement>
    ): Single<List<RealTimeVehicle>> = requestUpdates(region, elements, true)

    private fun requestUpdates(
        region: String,
        elements: List<IRealTimeElement>,
        includeAlternatives: Boolean
    ): Single<List<RealTimeVehicle>> =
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
                val latestServices = elements.map {
                    ImmutableLatestService.builder()
                        .operator(it.operator)
                        .serviceTripID(it.serviceTripId)
                        .startStopCode(it.startStopCode)
                        .endStopCode(it.endStopCode)
                        .startTime(it.startTimeInSeconds)
                        .build()
                }

                val requestBody = ImmutableLatestRequestBody.builder()
                    .region(region)
                    .services(latestServices)
                    .build()

                latestApi.request(url, requestBody)
            }
            .scan { a, b -> a.onErrorResumeNext { b } }
            .lastOrError()
            .flatMap { it }
            .map { latestResponse ->
                latestResponse.services().flatMap {
                    if (includeAlternatives) it.toMapRealTimeVehicles() else it.toRealTimeVehicles()
                }
            }
}
