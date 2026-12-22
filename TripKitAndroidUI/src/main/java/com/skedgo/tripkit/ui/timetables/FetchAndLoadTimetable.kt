package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.database.Cursor
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.database.timetables.ServiceAlertMapper
import com.skedgo.tripkit.data.database.timetables.ServiceAlertsDao
import com.skedgo.tripkit.ui.data.CursorToServiceConverter
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.provider.TimetableProvider
import com.skedgo.tripkit.ui.timetables.domain.TimetableLoaderFactory
import com.skedgo.tripkit.ui.utils.Optional
import io.reactivex.Observable
import io.reactivex.Single
import skedgo.tripgo.data.timetables.ParentStopDao
import javax.inject.Inject

open class FetchAndLoadTimetable @Inject constructor(
    private val converter: CursorToServiceConverter,
    private val parentStopDao: ParentStopDao,
    private val serviceAlertsDao: ServiceAlertsDao,
    private val serviceAlertsMapper: ServiceAlertMapper,
    private val context: Context,
    private val fetchTimetable: FetchTimetable
) {

    open fun execute(
        embarkationStopCodes: List<String>,
        disembarkationStopCodes: List<String>?,
        region: Region,
        startTimeInSecs: Long
    ): Single<Pair<List<TimetableEntry>, Optional<ScheduledStop>>> =
        fetchAndLoad(embarkationStopCodes, disembarkationStopCodes, region, startTimeInSecs, false)

    internal fun executeWithPredictions(
        embarkationStopCodes: List<String>,
        disembarkationStopCodes: List<String>?,
        region: Region,
        startTimeInSecs: Long
    ): Single<Pair<List<TimetableEntry>, Optional<ScheduledStop>>> =
        fetchAndLoad(embarkationStopCodes, disembarkationStopCodes, region, startTimeInSecs, true)

    private fun fetchAndLoad(
        embarkationStopCodes: List<String>,
        disembarkationStopCodes: List<String>?,
        region: Region,
        startTimeInSecs: Long,
        includePredictions: Boolean
    ): Single<Pair<List<TimetableEntry>, Optional<ScheduledStop>>> {
        return fetchTimetable.execute(
            embarkationStopCodes,
            disembarkationStopCodes,
            region,
            startTimeInSecs
        ).flatMap { (fresh, parentStop) ->
            // The cache indexes scheduled time. Also load earlier rows returned by this
            // request when their estimates place them within its window.
            val earliestPredictedSchedule = if (includePredictions) {
                fresh.asSequence()
                    .filter { it.startTimeInSecs in 1..startTimeInSecs && it.realTimeDeparture.toLong() > startTimeInSecs }
                    .minOfOrNull { it.startTimeInSecs }
            } else {
                null
            }
            val cacheStart = earliestPredictedSchedule?.minus(1) ?: startTimeInSecs
            val departuresByService = fresh.groupBy {
                Triple(it.serviceTripId, it.serviceTime, it.endStopCode.orEmpty())
            }
            loadTimetable(embarkationStopCodes, cacheStart).map { cached ->
                if (includePredictions) {
                    // The legacy cache stores the schedule. Use this response's estimates for the
                    // first paint, before latest.json can update the same concrete departure.
                    val predictions = fresh.filter { it.realTimeDeparture > 0 }.associateBy {
                        PredictionKey(it.serviceTripId, it.startStop?.code ?: it.stopCode, it.startTimeInSecs)
                    }
                    cached.forEach { entry ->
                        predictions[PredictionKey(entry.serviceTripId, entry.stopCode, entry.startTimeInSecs)]
                            ?.let { entry.realTimeDeparture = it.realTimeDeparture }
                    }
                }
                cached.forEach { entry ->
                    val candidates = departuresByService[
                        Triple(entry.serviceTripId, entry.serviceTime, entry.endStopCode.orEmpty())
                    ].orEmpty()
                    // The cache may contain a row aliased to a parent stop.
                    val source = candidates.firstOrNull {
                        it.serviceDetailDeparture?.boardingStopCode == entry.startStopCode
                    } ?: candidates.singleOrNull()
                    entry.serviceDetailDeparture = source?.serviceDetailDeparture
                }
                cached to parentStop
            }
        }
    }

    private data class PredictionKey(val tripId: String?, val stopCode: String?, val scheduledTime: Long)

    private fun loadTimetable(
        embarkationStopCodes: List<String>,
        startTimeInSecs: Long
    ): Single<List<TimetableEntry>> {

        return Observable.fromIterable(embarkationStopCodes)
            .flatMap { parentStopCode ->
                parentStopDao.getChildrenStops(parentStopCode)
                    .take(1)
                    .defaultIfEmpty(emptyList())
                    .map { it.map { it.childrenStopCode }.plus(parentStopCode) }
                    .flatMap { Observable.fromIterable(it) }
            }
            .toList()
            .map { it.toSet().toList() }
            .flatMap {
                Single.fromCallable {
                    val params = TimetableLoaderFactory.buildQueryParams(it, startTimeInSecs)
                    val cursor: Cursor = context.contentResolver.query(
                        TimetableProvider.SCHEDULED_SERVICES_URI,
                        null,
                        params.selection,
                        params.selectionArgs,
                        params.sortOrder
                    )!!
                    val services = mutableListOf<TimetableEntry>()
                    for (i in 0 until cursor.count) {
                        cursor.moveToPosition(i)
                        services.add(converter.apply(cursor))
                    }

                    cursor.close()
                    services
                }
            }
            .flatMap {
                Observable.fromIterable(it)
                    .flatMapSingle { service ->
                        serviceAlertsDao.getAlertForService(service.serviceTripId.orEmpty())
                            .map { it.map { serviceAlertsMapper.toModel(it) } }
                            .map {
                                service.alerts = ArrayList(it)
                                service
                            }
                    }
                    .toList()
                    .map { services ->
                        // Deduplicate by serviceTripId to avoid showing the same service multiple times
                        // when it's stored with different stop codes in the database
                        // Parent-station aliases are also stored for legacy timetable queries.
                        // Prefer a real platform row so Service Detail can identify the selected
                        // visit in service.json, whose stops use platform codes.
                        val deduplicatedServices = services.groupBy { it.serviceTripId }.values.map { entries ->
                            entries.firstOrNull { it.stopCode !in embarkationStopCodes } ?: entries.first()
                        }
                        deduplicatedServices
                    }
            }
    }
}