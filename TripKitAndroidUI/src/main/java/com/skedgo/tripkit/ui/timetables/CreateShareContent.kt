package com.skedgo.tripkit.ui.timetables

import android.net.Uri
import com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.ui.model.TimetableEntry
import io.reactivex.Observable
import org.joda.time.DateTimeZone
import org.joda.time.format.DateTimeFormat
import java.util.concurrent.TimeUnit
import javax.inject.Inject

open class CreateShareContent @Inject constructor(private val regionService: RegionService) {
    open fun execute(
        shareUrl: String,
        stop: ScheduledStop,
        services: List<TimetableEntry>
    ): Observable<String> {
        if (shareUrl.isBlank()) return Observable.empty()
        val stopCode = stop.code?.takeIf { it.isNotBlank() } ?: return Observable.empty()
        return regionService.getRegionByLocationAsync(stop)
            .concatMap { region ->
                val regionCode = region.name?.takeIf { it.isNotBlank() }
                    ?: return@concatMap Observable.empty()
                val rows = StringBuilder()
                var gotARealTime = false
                rows.append(stop.displayName)
                if (stop.displayAddress != stop.displayName) {
                    rows.append("\n")
                    rows.append(stop.displayAddress)
                }
                rows.append("\n\n")
                if (services.isNotEmpty()) {
                    val zone = listOfNotNull(stop.timeZone, region.timezone)
                        .firstNotNullOfOrNull { id ->
                            try {
                                DateTimeZone.forID(id)
                            } catch (_: IllegalArgumentException) {
                                null
                            }
                        }
                    if (zone != null) {
                        val formatter = DateTimeFormat.forPattern("h:mm a").withZone(zone)
                        services.asSequence()
                            .map { it to realTimeDeparture(it, it.realtimeVehicle) }
                            .filter { (_, departure) -> departure > 0 }
                            .take(10)
                            .forEach { (service, departure) ->
                                val time = formatter.print(TimeUnit.SECONDS.toMillis(departure))
                                rows.append("${service.serviceNumber} (${service.serviceName}) $time")
                                if (service.realTimeStatus == RealTimeStatus.IS_REAL_TIME) {
                                    rows.append("*")
                                    gotARealTime = true
                                }
                                rows.append("\n")
                            }
                    }
                }

                if (gotARealTime) {
                    rows.append("* real-time")
                }

                rows.append("\n$shareUrl${Uri.encode(regionCode)}/${Uri.encode(stopCode)}")

                Observable.just(rows.toString())
            }
    }
}
