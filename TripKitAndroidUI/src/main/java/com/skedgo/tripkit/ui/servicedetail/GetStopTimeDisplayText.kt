package com.skedgo.tripkit.ui.servicedetail

import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.data.regions.RegionService
import io.reactivex.Observable
import io.reactivex.functions.BiFunction
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import com.skedgo.tripkit.datetime.PrintTime
import javax.inject.Inject

open class GetStopTimeDisplayText @Inject constructor(
    val regionService: RegionService,
    val printTime: PrintTime
) {

    open fun execute(stop: ServiceStop): Observable<String> {
        return regionService.getRegionByLocationAsync(stop).flatMap { region ->
            val zone = DateTimeZone.forID(region.timezone)
            fun format(seconds: Long): Observable<String> = if (seconds <= 0) Observable.just("")
                else printTime.execute(DateTime(seconds * 1000, zone)).toObservable()
            Observable.combineLatest(format(stop.arrivalTime), format(stop.departureSecs()),
                BiFunction { arrival: String, departure: String ->
                    when {
                        arrival.isEmpty() || arrival == departure -> departure
                        departure.isEmpty() -> arrival
                        else -> "$arrival\n$departure"
                    }
                })
        }
    }
}
