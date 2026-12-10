package com.skedgo.tripkit.ui.data.realtime

import com.google.gson.annotations.JsonAdapter
import com.skedgo.tripkit.ui.realtime.StopPrediction
import org.immutables.gson.Gson
import org.immutables.value.Value

/** A stop of a whole-service `latest.json`, i.e. one requested without a `startStopCode`. */
@Value.Immutable
@Gson.TypeAdapters
@Value.Style(passAnnotations = [JsonAdapter::class])
@JsonAdapter(GsonAdaptersLatestStop::class)
interface LatestStop {
    fun stopCode(): String
    fun stopSequence(): String?
    fun arrival(): Long?
    fun departure(): Long?
}

fun LatestServiceResponse.toStopPredictions(): List<StopPrediction> =
    stops().orEmpty().map {
        StopPrediction(
            stopCode = it.stopCode(),
            stopSequence = it.stopSequence(),
            arrival = it.arrival(),
            departure = it.departure()
        )
    }
