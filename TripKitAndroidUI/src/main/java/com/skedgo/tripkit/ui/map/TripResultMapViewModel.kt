package com.skedgo.tripkit.ui.map

import androidx.annotation.VisibleForTesting
import com.google.android.gms.maps.CameraUpdate
import com.jakewharton.rxrelay2.BehaviorRelay
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.common.model.realtimealert.RealtimeAlert
import com.skedgo.tripkit.datetime.PrintTime
import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.ui.core.RxViewModel
import com.skedgo.tripkit.ui.core.SchedulerFactory
import com.skedgo.tripkit.ui.routing.GetStopsByTravelType
import com.skedgo.tripkit.ui.routing.SegmentCameraUpdateMapper
import com.skedgo.tripkit.ui.routing.SegmentCameraUpdateRepository
import com.skedgo.tripkit.ui.routing.getVisibleGeoPointsOnMap
import com.skedgo.tripkit.ui.routingresults.TripGroupRepository
import com.skedgo.tripkit.ui.tripresult.findSelectedTrip
import com.skedgo.tripkit.ui.tripresult.toCameraUpdate
import dagger.Lazy
import io.reactivex.Observable
import io.reactivex.Single
import io.reactivex.android.schedulers.AndroidSchedulers.mainThread
import io.reactivex.disposables.CompositeDisposable
import io.reactivex.rxkotlin.addTo
import io.reactivex.schedulers.Schedulers
import io.reactivex.subjects.PublishSubject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class TripResultMapViewModel @Inject internal constructor(
    private val printTimeLazy: Lazy<PrintTime>,
    private val tripGroupRepository: TripGroupRepository,
    private val getStopsByTravelTypeLazy: Lazy<GetStopsByTravelType>,
    private val segmentCameraUpdateRepository: SegmentCameraUpdateRepository,
    private val segmentCameraUpdateMapper: SegmentCameraUpdateMapper,
    private val schedulers: SchedulerFactory
) : RxViewModel() {

    companion object {
        const val DELAY_SELECTED_TRIP = 700L
        const val DELAY_MAP_CAMERA_UPDATE = 400L
    }

    @VisibleForTesting
    val selectedTrip: BehaviorRelay<Trip> = BehaviorRelay.create()

    private var currentTrip: Trip? = null
    private var skipNextCameraUpdate = false

    // Having a lot of observer on selectedTrip might be the cause of unable
    // to update map when users swiped on the trips overview.
    // So updated the approach to only have one observer to selectedTrip
    // then do the processing of the data for updating the map from there
    // and send updates to TripResultMapContributor via event bus (PublishSubject)
    val tripCameraUpdateStream = PublishSubject.create<CameraUpdate>()

    /**
     * Horizontal space (px) taken by time labels drawn beside trip markers, and the map size.
     * Set by the map contributor; when known, the trip camera leaves room for those labels so
     * they are not clipped at the screen edge (Redmine #19351). Zero keeps the previous framing.
     */
    var timeLabelExtentPx: Int = 0
    var mapWidthPx: Int = 0
    var mapHeightPx: Int = 0
    val segmentsStream = PublishSubject.create<List<TripSegment>>()
    val travelledStopMarkerViewModelsStream = PublishSubject.create<List<StopMarkerViewModel>>()
    val nonTravelledStopMarkerViewModelsStream = PublishSubject.create<List<StopMarkerViewModel>>()
    val alertMarkerViewModelsStream = PublishSubject.create<List<AlertMarkerViewModel>>()
    val vehicleMarkerViewModelsStream = PublishSubject.create<List<VehicleMarkerViewModel>>()
    val mapTilesStream = PublishSubject.create<List<String>>()

    private val stopMarkerViewModelsDisposable = CompositeDisposable()

    // This is to ensure the previous observable is cleared when a new tripGroup is selected
    private val tripGroupDisposable = CompositeDisposable()

    init {
        selectedTrip
            .debounce(DELAY_SELECTED_TRIP, TimeUnit.MILLISECONDS)
            .observeOn(mainThread())
            .subscribe(
                { trip ->
                    if (currentTrip != trip) {
                        currentTrip = trip
                        with(trip) {
                            processCameraUpdate()
                            processSegments()
                            processTravelledStopMarkerViewModels()
                            processMarkerViewModels()
                            processMapTiles()
                        }
                    }
                }, {
                    it.printStackTrace()
                }
            ).autoClear()
    }

    /** A map may attach after publish streams emitted; replay content after subscriptions exist. */
    internal fun replayMapContent() {
        selectedTrip.value?.apply {
            processSegments()
            processTravelledStopMarkerViewModels()
            processMarkerViewModels()
            processMapTiles()
        }
    }

    @VisibleForTesting
    fun Trip.processCameraUpdate() {
        // Check if camera update should be skipped (e.g., during restoration)
        if (skipNextCameraUpdate) {
            skipNextCameraUpdate = false
            return
        }
        
        this.segmentList?.let { tripSegments ->
            Observable.timer(DELAY_MAP_CAMERA_UPDATE, TimeUnit.MILLISECONDS, Schedulers.io())
                .subscribe({
                    // Run after the delay to make sure markers and segments will be drawn first
                    val cameraUpdate = tripSegments.getVisibleGeoPointsOnMap()
                        .toCameraUpdate(timeLabelExtentPx, mapWidthPx, mapHeightPx)
                    tripCameraUpdateStream.onNext(cameraUpdate)
                }, {
                    // Handle any potential error (although `timer` usually doesn't throw)
                    Timber.e(it, "Error while processing delayed camera update")
                })
        }
    }

    @VisibleForTesting
    fun Trip.processSegments() {
        segmentsStream.onNext(this.segmentList)
    }

    @VisibleForTesting
    fun Trip.processTravelledStopMarkerViewModels() {
        // to ensure previous observer is cleared before executing a new one
        stopMarkerViewModelsDisposable.clear()

        // Define Singles for both travelled and non-travelled StopMarkerViewModels
        val travelledSingle = toStopMarkerViewModels(this, travelled = true)
            .toList()
            .subscribeOn(Schedulers.io()) // Execute on IO scheduler for concurrency

        val nonTravelledSingle = toStopMarkerViewModels(this, travelled = false)
            .toList()
            .subscribeOn(Schedulers.io())

        Single.zip(
            travelledSingle,
            nonTravelledSingle
        ) { travelledList, nonTravelledList ->
            Pair(travelledList, nonTravelledList) // Pair both lists together
        }.subscribe({
            travelledStopMarkerViewModelsStream.onNext(it.first)
            nonTravelledStopMarkerViewModelsStream.onNext(it.second)
        }, {
            Timber.e(it)
        }).addTo(stopMarkerViewModelsDisposable)
    }

    @VisibleForTesting
    fun Trip.processMarkerViewModels() {
        val tripSegments = this.segmentList
        alertMarkerViewModelsStream.onNext(
            tripSegments.flatMap { segment ->
                (segment.alerts ?: emptyList<RealtimeAlert>())
                    .filter { it.location() != null }
                    .map { alert -> AlertMarkerViewModel(alert, segment) }
            }
        )
        vehicleMarkerViewModelsStream.onNext(
            tripSegments.filter { it.realTimeVehicle != null }.map {
                VehicleMarkerViewModel(it)
            }
        )
    }

    @VisibleForTesting
    fun Trip.processMapTiles() {
        val tripSegments = this.segmentList
        val segmentWithMapTiles = tripSegments.firstOrNull { it.mapTiles != null }
        mapTilesStream.onNext(segmentWithMapTiles?.mapTiles?.urlTemplates ?: emptyList())
    }

    /**
     * Shows a trip of the group on the map. [tripId] is often 0 for parsed trips, so [tripKey]
     * (see [com.skedgo.tripkit.ui.tripresult.stableKey]) identifies the selected trip reliably;
     * without either the group's display trip is shown.
     */
    fun setTripGroupId(
        tripGroupId: String,
        tripId: Long? = null,
        skipCamera: Boolean = false,
        tripKey: String? = null
    ) {
        skipNextCameraUpdate = skipCamera
        tripGroupDisposable.clear()
        tripGroupRepository.getTripGroup(tripGroupId)
            .subscribeWithErrorHandling { tripGroup ->
                val trip = tripGroup.findSelectedTrip(uuid = null, tripId = tripId, stableKey = tripKey)
                trip?.let { selectedTrip.accept(it) }
            }.addTo(tripGroupDisposable)
    }

    fun onTripSegmentTapped(): Observable<Pair<CameraUpdate, Long>> =
        segmentCameraUpdateRepository.getSegmentCameraUpdate()
            .flatMap {
                val x = segmentCameraUpdateMapper.toCameraUpdate(it)
                if (x.isPresent()) {
                    Observable.just(Pair(x.get(), it.tripSegmentId())) // Get the value from OptionalCompat
                } else {
                    Observable.empty() // Handle empty OptionalCompat
                }
            }
            .subscribeOn(schedulers.ioScheduler)

    /**
     * This function is to deal with some design flaws from legacy code
     * which doesn't adhere well Clean Architecture.
     */
    @Deprecated("")
    fun getSelectedTripByBlocking(): Trip = selectedTrip.blockingFirst()

    private fun toStopMarkerViewModels(
        trip: Trip,
        travelled: Boolean
    ): Observable<StopMarkerViewModel> = Observable.fromIterable(trip.segmentList)
        .flatMap { segment ->
            getStopsByTravelTypeLazy.get()
                .execute(segment, travelled)
                .flatMap { stop ->
                    // Departure first, as these markers showed while the two were swapped
                    val title = arrayOf(stop.departureDateTime, stop.arrivalDateTime)
                        .firstOrNull { it != null }
                        ?.let { printTimeLazy.get().execute(it).toObservable() }
                        ?: Observable.just("")
                    title
                        .map {
                            StopMarkerViewModel(trip, stop, it, segment, travelled)
                        }
                        .cast(StopMarkerViewModel::class.java)
                }
        }

    override fun onCleared() {
        super.onCleared()
        tripGroupDisposable.clear()
        stopMarkerViewModelsDisposable.clear()
    }
}

data class AlertMarkerViewModel(
    val alert: RealtimeAlert,
    val segment: TripSegment
)

data class VehicleMarkerViewModel(
    val segment: TripSegment
)
