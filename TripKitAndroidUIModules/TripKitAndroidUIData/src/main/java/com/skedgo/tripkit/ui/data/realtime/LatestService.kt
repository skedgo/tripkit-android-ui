package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.annotations.JsonAdapter
import org.immutables.gson.Gson
import org.immutables.value.Value

@Value.Immutable
@Gson.TypeAdapters
@Value.Style(passAnnotations = [JsonAdapter::class])
@JsonAdapter(GsonAdaptersLatestService::class)
interface LatestService {
    fun operator(): String
    fun serviceTripID(): String
    /** Leave out, with [startTime], to get predictions for all of the service's stops. */
    fun startStopCode(): String?
    fun startTime(): Long?
    fun endStopCode(): String?
}