package com.skedgo.tripkit.ui.data.realtime

import io.reactivex.Single
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Url

interface LatestApi {
    @POST
    fun request(
        @Url url: String,
        @Body latestRequestBody: LatestRequestBody
    ): Single<LatestResponse>
    @POST
    fun requestService(@Url url: String, @Body body: Map<String, @JvmSuppressWildcards Any>): Single<ServiceRealtimeResponse>
}

/** Separate response preserves stops, including estimates without a realtimeVehicle. */
@com.google.gson.annotations.JsonAdapter(ServiceRealtimeResponseAdapter::class)
data class ServiceRealtimeResponse(val services: List<com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>)
