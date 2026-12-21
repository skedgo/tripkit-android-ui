package com.skedgo.tripkit.ui.timetables

import android.util.Log
import com.jakewharton.rxrelay2.PublishRelay
import com.skedgo.tripkit.ui.model.TimetableEntry
import org.joda.time.DateTimeZone
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Provider

/** Identity of a concrete scheduled visit, independent of realtime changes or list position. */
internal data class TimetableDepartureKey(
    val trip: String?, val stop: String?, val scheduled: Long,
    val route: String? = null, val direction: String? = null
)
internal fun TimetableEntry.departureKey() = TimetableDepartureKey(
    serviceTripId, startStopCode, serviceTime.takeIf { it > 0 } ?: startTimeInSecs,
    if (serviceTripId.isNullOrBlank()) serviceNumber ?: serviceName else null,
    if (serviceTripId.isNullOrBlank()) serviceDirection else null
)

/** Bounded lifecycle counters, with no user/account data, for timetable stability diagnostics. */
internal object TimetableRowMetrics {
    val rows = AtomicInteger()
    val countdowns = AtomicInteger()
    val accessibility = AtomicInteger()
}

/** Owns every row it creates, including rows removed by filtering. UI lists only borrow rows. */
internal class TimetableRowOwner(
    private val provider: Provider<ServiceViewModel>,
    private val chosen: PublishRelay<TimetableEntry>
) {
    private var rows = linkedMapOf<TimetableDepartureKey, ServiceViewModel>()
    private var active = true
    private var created = 0
    private var released = 0

    fun update(entries: List<TimetableEntry>, currentTrip: String, zone: DateTimeZone,
               selectedTime: Boolean, now: Long, query: String): List<ServiceViewModel> {
        val eligible = entries.filter {
            it.matchesTimetableSearch(query) && !it.shouldHideServiceViewModelInCurrentTimeMode(selectedTime, now)
        }.distinctBy { it.departureKey() }
        val next = linkedMapOf<TimetableDepartureKey, ServiceViewModel>()
        eligible.forEach { entry ->
            val key = entry.departureKey()
            val row = rows[key] ?: createVisibleServiceViewModels(
                listOf(entry), currentTrip, zone, selectedTime, now, provider, chosen
            ).single().also { created++ }
            (row as? ServiceViewModelImpl)?.setCountdownActive(active)
            // Newly created rows were already bound by the factory.
            if (rows[key] === row) row.setService(currentTrip, entry, zone)
            next[key] = row
        }
        rows.filterKeys { it !in next }.values.forEach { it.onCleared(); released++ }
        rows = next
        report()
        return rows.values.sortedBy { it.getRealTimeDeparture() }
    }

    fun setActive(value: Boolean) {
        active = value
        rows.values.filterIsInstance<ServiceViewModelImpl>().forEach { it.setCountdownActive(value) }
        report()
    }

    fun clear() {
        rows.values.forEach { it.onCleared(); released++ }
        rows.clear()
        report()
    }

    private fun report() {
        Log.i("TripGoTimetable", "owned=${rows.size} created=$created released=$released " +
            "activeRows=${TimetableRowMetrics.rows.get()} countdowns=${TimetableRowMetrics.countdowns.get()} " +
            "accessibility=${TimetableRowMetrics.accessibility.get()} foreground=$active")
    }
}

/** A parent-station response can contain predictions for several platforms of one service. */
internal fun TimetableEntry.matchingRealtimeVehicle(vehicles: List<com.skedgo.tripkit.routing.RealTimeVehicle>) =
    vehicles.firstOrNull { it.serviceTripId == serviceTripId && it.startStopCode == startStopCode }
        ?: vehicles.firstOrNull { it.serviceTripId == serviceTripId && it.startStopCode == null }
