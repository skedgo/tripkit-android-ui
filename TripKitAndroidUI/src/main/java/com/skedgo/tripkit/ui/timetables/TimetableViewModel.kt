package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.DiffUtil
import com.jakewharton.rxrelay2.BehaviorRelay
import com.jakewharton.rxrelay2.PublishRelay
import com.skedgo.TripKit
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.common.model.realtimealert.RealtimeAlert
import com.skedgo.tripkit.common.model.region.Region
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripGroup
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.routing.toSeconds
import com.skedgo.tripkit.time.GetNow
import com.skedgo.tripkit.ui.BR
import com.skedgo.tripkit.ui.BuildConfig
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.core.RxViewModel
import com.skedgo.tripkit.ui.core.isExecuting
import com.skedgo.tripkit.ui.core.rxproperty.asObservable
import com.skedgo.tripkit.ui.favorites.GetTripFromWaypoints
import com.skedgo.tripkit.ui.favorites.waypoints.Waypoint
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.model.TimetableHeaderLineItem
import com.skedgo.tripkit.ui.realtime.RealTimeChoreographer
import com.skedgo.tripkit.ui.routing.GetRoutingConfig
import com.skedgo.tripkit.ui.routingresults.TripGroupRepository
import com.skedgo.tripkit.ui.trippreview.ExternalAction
import com.skedgo.tripkit.ui.utils.Optional
import com.skedgo.tripkit.ui.utils.ServiceBadgeColors
import com.skedgo.tripkit.ui.utils.ignoreNetworkErrors
import com.skedgo.tripkit.ui.views.MultiStateView
import io.reactivex.BackpressureStrategy
import io.reactivex.Flowable
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.functions.BiFunction
import io.reactivex.rxkotlin.Observables
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.awaitFirstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.tatarka.bindingcollectionadapter2.ItemBinding
import me.tatarka.bindingcollectionadapter2.collections.DiffObservableList
import org.joda.time.DateTimeZone
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider
import kotlin.math.max

data class ShowTimetableEntry(
    val tripGroup: TripGroup,
    val trip: Trip,
    val tripSegment: TripSegment
)

private val NOW_LOOKBACK_MILLIS = TimeUnit.MINUTES.toMillis(15)
private val NOW_SCROLL_GRACE_MILLIS = TimeUnit.SECONDS.toMillis(30)

internal class TimetableTimeSelection(
    time: Long,
    val isCustomTime: Boolean = false,
    val isNow: Boolean = false,
    private var scrollPending: Boolean = false
) {
    var time: Long = time
        private set

    fun prepareStopChange(now: Long) {
        time = now
        scrollPending = true
    }

    fun requestTimeInSecs(forTrip: Boolean): Long = when {
        isNow -> TimeUnit.MILLISECONDS.toSeconds(time - NOW_LOOKBACK_MILLIS)
        forTrip -> time
        else -> TimeUnit.MILLISECONDS.toSeconds(time)
    }

    fun takeInitialScrollPosition(findPosition: () -> Int): Int? {
        if (!scrollPending) return null
        val position = findPosition()
        if (position < 0) return null
        scrollPending = false
        return position
    }

    fun cancelInitialScroll() {
        scrollPending = false
    }
}

private data class TimetableRequest(
    val sinceTimeInSecs: Long,
    val region: Region,
    val stop: ScheduledStop,
    val timeSelection: TimetableTimeSelection
)

private data class TimetableServicesResult(
    val services: List<TimetableEntry>,
    val parentStop: Optional<ScheduledStop>,
    val timeSelection: TimetableTimeSelection
)

internal fun ServiceViewModel.toTimetableHeaderLineItem(): TimetableHeaderLineItem {
    val entry = service
    val badge = ServiceBadgeColors.of(entry.serviceColor, entry.serviceTextColor)
    val label = if (entry.serviceNumber.isNullOrBlank()) entry.serviceName else entry.serviceNumber
    return TimetableHeaderLineItem(
        label.orEmpty(),
        badge?.background ?: Color.TRANSPARENT,
        badge?.text
    )
}

internal fun TimetableEntry.departureCountDownTimeInMins(nowInMillis: Long): Long {
    val secsToDepart = TimeUnit.SECONDS.toMillis(realTimeDeparture(this, realtimeVehicle)) - nowInMillis
    return TimeUnit.MILLISECONDS.toMinutes(secsToDepart)
}

internal fun TimetableEntry.isInNowWindow(nowInMillis: Long): Boolean =
    !isCancelled &&
        TimeUnit.SECONDS.toMillis(realTimeDeparture(this, realtimeVehicle)) > nowInMillis - NOW_LOOKBACK_MILLIS

internal fun TimetableEntry.shouldHideServiceViewModelInCurrentTimeMode(
    isSelectedTime: Boolean,
    nowInMillis: Long
): Boolean {
    if (isSelectedTime) return false

    val hasDepartedCountdown = !isFrequencyBased && departureCountDownTimeInMins(nowInMillis) < 0
    return hasDepartedCountdown || isCancelled
}

internal fun createVisibleServiceViewModels(
    services: List<TimetableEntry>,
    currentTripId: String,
    timeZone: DateTimeZone,
    isSelectedTime: Boolean,
    nowInMillis: Long,
    serviceViewModelProvider: Provider<ServiceViewModel>,
    timetableEntryChosen: PublishRelay<TimetableEntry>
): List<ServiceViewModel> {
    return services
        .filterNot {
            it.shouldHideServiceViewModelInCurrentTimeMode(isSelectedTime, nowInMillis)
        }
        .map {
            serviceViewModelProvider.get().apply {
                this.setService(currentTripId, it, timeZone)
                this.onItemClick.observable.observeOn(AndroidSchedulers.mainThread())
                    .subscribeWithErrorHandling { entry ->
                        android.util.Log.i("TripGoTimetable", "selected trip=${entry.serviceTripId} stop=${entry.startStopCode} " +
                            "scheduled=${entry.serviceTime} predicted=${realTimeDeparture(entry, entry.realtimeVehicle)} " +
                            "updated=${entry.realtimeVehicle?.lastUpdateTime} direction=${entry.serviceDirection}")
                        timetableEntryChosen.accept(entry)
                    }
                    .autoClear()
            }
        }
}

class TimetableViewModel @Inject constructor(
    private val realTimeChoreographer: RealTimeChoreographer,
    private val fetchAndLoadTimetable: FetchAndLoadTimetable,
    private val serviceViewModelProvider: Provider<ServiceViewModel>,
    private val regionService: RegionService,
    private val createShareContent: CreateShareContent,
    private val getNow: GetNow,
    private val resources: Resources,
    private val getRoutingConfig: GetRoutingConfig,
    private val getTripFromWaypoints: GetTripFromWaypoints,
    private val tripGroupRepository: TripGroupRepository
) : RxViewModel() {
    /**
     * Serializes adapter list mutations so we do not interleave diff dispatches while RecyclerView
     * is still applying a previous update.
     */
    private val servicesUpdateMutex = Mutex()
    private var servicesUpdateJob: Job? = null
    private val timetableEntryChosenRelay = PublishRelay.create<TimetableEntry>()
    private val rowOwner = TimetableRowOwner(serviceViewModelProvider, timetableEntryChosenRelay)
    private val realtimeActive = BehaviorRelay.createDefault(false)

    var stop: BehaviorRelay<ScheduledStop> = BehaviorRelay.create()
    var serviceTripId: BehaviorRelay<String> = BehaviorRelay.create()

    val stationName = MutableLiveData<String>()
    val stationType = MutableLiveData<String>()
    val itemBinding by lazy {
        ItemBinding.of<ServiceViewModel>(BR.viewModel, R.layout.timetable_fragment_list_item)
    }

    val serviceItemBinding by lazy {
        ItemBinding.of<TimetableHeaderLineItem>(BR.data, R.layout.timetable_header_line_item)
    }

    private val _showTimetableEntry = MutableLiveData<ShowTimetableEntry>()
    val showTimeTableEntry: LiveData<ShowTimetableEntry> = _showTimetableEntry

    private val _showUpdateLoader = MutableLiveData<Boolean>()
    val showUpdateLoader: LiveData<Boolean> = _showUpdateLoader

    object ServicesDiffCallback : DiffUtil.ItemCallback<ServiceViewModel>() {
        override fun areItemsTheSame(
            oldItem: ServiceViewModel,
            newItem: ServiceViewModel
        ): Boolean =
            oldItem.service.serviceTripId == newItem.service.serviceTripId
                && oldItem.service.startTimeInSecs == newItem.service.startTimeInSecs


        override fun areContentsTheSame(
            oldItem: ServiceViewModel,
            newItem: ServiceViewModel
        ): Boolean {
            if (oldItem !== newItem) return false
            return oldItem.serviceNumber.value == newItem.serviceNumber.value
                && oldItem.secondaryText.value == newItem.secondaryText.value
                && oldItem.tertiaryText.value == newItem.tertiaryText.value
                && oldItem.countDownTimeText.value == newItem.countDownTimeText.value
        }


    }

    val services = DiffObservableList<ServiceViewModel>(ServicesDiffCallback)

    val serviceNumbers: MutableLiveData<List<TimetableHeaderLineItem>> =
        MutableLiveData(emptyList())
    val showLoading = MutableLiveData(false)
    val showCloseButton = MutableLiveData(false)
    val showSearch = MutableLiveData(true)

    val downloadTimetable: PublishRelay<Long> = PublishRelay.create<Long>()
    val onDateChanged: PublishRelay<Long> = PublishRelay.create<Long>()

    val stateChange = PublishRelay.create<MultiStateView.ViewState>()
    val onError = PublishRelay.create<String>()

    val filter: BehaviorRelay<String> = BehaviorRelay.createDefault<String>("")

    private val loadMore = PublishRelay.create<Unit>()

    private val regionObservable = stop.flatMap {
        regionService.getRegionByLocationAsync(it)
    }

    private val currentServiceTripId = serviceTripId.distinctUntilChanged()
    private var _currentServiceTripId: String? = null

    private val nowSelection = PublishRelay.create<TimetableTimeSelection>()
    private var activeNowSelection: TimetableTimeSelection? = null
    private val timeSelection = Observable.merge(
        downloadTimetable.map { TimetableTimeSelection(it) },
        onDateChanged.map {
            cancelInitialNowScroll()
            activeNowSelection = null
            TimetableTimeSelection(it, isCustomTime = true)
        },
        nowSelection
    )

    val minStartTime = timeSelection.map { it.time }

    internal fun openNow(scroll: Boolean) {
        cancelInitialNowScroll()
        val selection = TimetableTimeSelection(getNow.execute().millis, isNow = true, scrollPending = scroll)
        activeNowSelection = selection
        nowSelection.accept(selection)
    }

    internal fun prepareNowStopChange(): Boolean {
        val selection = activeNowSelection ?: return false
        servicesUpdateJob?.cancel()
        selection.prepareStopChange(getNow.execute().millis)
        return true
    }

    internal fun cancelInitialNowScroll() {
        activeNowSelection?.cancelInitialScroll()
    }

    private val servicesAndParentStop = Observables
        .combineLatest(timeSelection, currentServiceTripId, regionObservable, stop)
        { selection, currentServiceTripId, region, stop ->
            val time = selection.requestTimeInSecs(forTrip = currentServiceTripId.isNotEmpty())
            TimetableRequest(time, region, stop, selection)
        }
        .switchMap { request ->
            Flowable.create<TimetableServicesResult>({ emitter ->
                val timeInSecs = AtomicLong(request.sinceTimeInSecs)
                val subscription = loadMore
                    .startWith(Unit)
                    .switchMap {
                        val (embarkation, disembarkation) = request.stop.let {
                            it.embarkationStopCode to it.disembarkationStopCode
                        }
                        val pageStart = timeInSecs.get()
                        val page = if (request.timeSelection.isNow) {
                            fetchAndLoadTimetable.executeWithPredictions(embarkation, disembarkation, request.region, pageStart)
                        } else {
                            fetchAndLoadTimetable.execute(embarkation, disembarkation, request.region, pageStart)
                        }
                        page.toObservable()
                            .ignoreNetworkErrors()
                            .isExecuting { showLoading.postValue(it) }
                    }
                    .subscribe({
                        emitter.onNext(
                            TimetableServicesResult(
                                it.first,
                                it.second,
                                request.timeSelection
                            )
                        )
                        it.first.lastOrNull()?.let { lastService ->
                            timeInSecs.set(lastService.startTimeInSecs + 1)
                        }
                    }, {
                        it.printStackTrace()
                        emitter.onError(it)
                    })
                emitter.setCancellable { subscription.dispose() }
            }, BackpressureStrategy.LATEST).toObservable()
                .doOnError { throwable: Throwable ->
                    throwable.printStackTrace()
                    Timber.e("An error occurred", throwable)
                }
                .scan { a, b ->
                    TimetableServicesResult(
                        a.services + b.services,
                        b.parentStop,
                        b.timeSelection
                    )
                }
        }
        .doOnError { throwable: Throwable ->
            throwable.printStackTrace()
            Timber.e("An error occurred", throwable)
        }
        .replay(1)
        .refCount()

    private val parentStop = servicesAndParentStop
        .map { it.parentStop }
        .ignoreNetworkErrors()
        .withLatestFrom(
            stop,
            BiFunction<Optional<ScheduledStop>, ScheduledStop, ScheduledStop> { parentStop: Optional<ScheduledStop>, stop: ScheduledStop ->
                if (parentStop.value != null && parentStop.value.code == stop.code) {
                    parentStop.value
                } else {
                    stop
                }
            })

    private val servicesVMs = Observables.combineLatest(
        servicesAndParentStop, regionObservable, currentServiceTripId
    ) { result, region, currentTrip -> Triple(result, region, currentTrip) }
        .switchMap { (result, region, currentTrip) ->
            realtimeActive.distinctUntilChanged().switchMap { active ->
                if (!active) Observable.empty() else
                    realTimeChoreographer.getRealTimeResultsFromCleanElements(region, result.services)
                        .map { vehicles ->
                            result.services.forEach { entry ->
                                entry.realtimeVehicle = entry.matchingRealtimeVehicle(vehicles)
                            }
                            Triple(result, region, currentTrip)
                        }
                        .startWith(Triple(result, region, currentTrip))
            }
        }
        .let { source -> Observables.combineLatest(source, filter.hide()) { data, query -> data to query } }
        .observeOn(AndroidSchedulers.mainThread())
        .map { (data, query) ->
            val (result, region, currentTrip) = data
            val selection = result.timeSelection
            val now = getNow.execute().millis
            val departures = if (selection.isNow) {
                result.services.filter { it.isInNowWindow(now) }
            } else {
                result.services
            }
            val rows = rowOwner.update(
                departures, currentTrip, DateTimeZone.forID(region.timezone),
                selection.isCustomTime || selection.isNow, now, query
            )
            rows to selection
        }.replay(1).refCount()


    val onAlertClicks: Observable<List<RealtimeAlert>> = services
        .asObservable()
        .switchMap {
            it.map { it.onAlertsClick.observable }
                .let {
                    Observable.merge(it)
                }
        }

    // Observable for services list changes that can be observed from the Fragment
    val servicesObservable: Observable<List<ServiceViewModel>> = services.asObservable().map { it.toList() }

    val stopRelay = BehaviorRelay.create<ScheduledStop>()
    val startTimeRelay = BehaviorRelay.create<Long>()

    val scrollToNow: PublishRelay<Int> = PublishRelay.create<Int>()
    internal val initialNowScroll: PublishRelay<Unit> = PublishRelay.create()

    val enableButton = MutableLiveData(true)
    val showButton = MutableLiveData(false)
    val buttonText = MutableLiveData<String>()
    val actionChosen = PublishRelay.create<String>()
    val timetableEntryChosen = timetableEntryChosenRelay
    var action = ""

    init {

        parentStop.subscribe(stopRelay::accept) { onError.accept(it.message) }.autoClear()
        minStartTime.subscribe(startTimeRelay::accept) { onError.accept(it.message) }.autoClear()
        servicesVMs
            .ignoreNetworkErrors()
            .subscribe({ (rows, selection) ->
                servicesUpdateJob?.cancel()
                servicesUpdateJob = viewModelScope.launch {
                    applyServicesUpdateSafely(rows)
                    stateChange.accept(if (rows.isEmpty()) MultiStateView.ViewState.EMPTY else MultiStateView.ViewState.CONTENT)
                    selection.takeInitialScrollPosition(::getStopNowPosition)?.let {
                        initialNowScroll.accept(Unit)
                    }
                }
                serviceNumbers.postValue(
                    rows.map { service -> service.toTimetableHeaderLineItem() }
                        .distinctBy { item -> item.serviceNumber }
                        .sortedBy { item -> item.serviceNumber }
                )
            }, {
                if(BuildConfig.DEBUG) it.printStackTrace()
                Timber.e(it)
                onError.accept(
                    it.message
                        ?: resources.getString(R.string.an_unexpected_network_error_has_occurred_dot_please_retry_dot)
                )
            })
            .autoClear()
    }

    fun withBookingActions(bookingActions: ArrayList<String>?, segment: TripSegment?) {
        if (!TripKit.getInstance().configs().showSegmentExternalActions()) {
            return
        }

        bookingActions?.let { actions ->
            when {
                actions.contains(ExternalAction.SHOW_TICKET.action) -> {
                    action = ExternalAction.SHOW_TICKET.action
                    buttonText.postValue("Show Ticket")
                }
                actions.contains(ExternalAction.BOOK.action) -> {
                    action = ExternalAction.BOOK.action
                    buttonText.postValue( "Book")
                }
            }
        }

        showButton.postValue(
            action.isNotEmpty() && (segment?.booking?.quickBookingsUrl.isNullOrEmpty()
                || !segment?.booking?.confirmation?.purchasedTickets().isNullOrEmpty())
        )
    }

    fun downloadMoreTimetableAsync() {
        loadMore.accept(Unit)
    }

    fun getFirstNowPosition(): Int = getFirstNowPosition(services)

    internal fun getStopNowPosition(): Int {
        val threshold = getNow.execute().millis - NOW_SCROLL_GRACE_MILLIS
        return services.indexOfFirst { row ->
            !row.service.isFrequencyBased &&
                TimeUnit.SECONDS.toMillis(row.getRealTimeDeparture()) > threshold
        }
    }

    internal fun startRealtime() {
        rowOwner.setActive(true)
        realtimeActive.accept(true)
    }

    fun stopRealtime() {
        rowOwner.setActive(false)
        realtimeActive.accept(false)
    }

    private fun getFirstNowPosition(services: List<ServiceViewModel>): Int {
        return services.indexOfFirst {
            val condition = it.getRealTimeDeparture() - getNow.execute().toSeconds() >= -1L
            condition
        }.let { max(it, 0) }
    }

    override fun onCleared() {
        super.onCleared()
        rowOwner.clear()
    }

    fun setText(context: Context) {
        this.stop.value?.let {
            stationName.value = this.stop.value?.name
            stationType.value = this.stop.value?.type.toString()
        }
    }

    fun getShareUrl(shareUrl: String, stop: ScheduledStop) =
        createShareContent.execute(shareUrl, stop, services.map { it.service })

    internal fun getShareUrl(shareUrl: String, stop: ScheduledStop, visibleRows: IntRange) =
        createShareContent.execute(shareUrl, stop, visibleRows.mapNotNull { services.getOrNull(it)?.service })

    private suspend fun applyServicesUpdateSafely(nextItems: List<ServiceViewModel>) {
        servicesUpdateMutex.withLock {
            val diff = withContext(Dispatchers.Default) { services.calculateDiff(nextItems) }
            withContext(Dispatchers.Main.immediate) {
                runCatching {
                    services.update(nextItems, diff)
                }.recoverCatching { firstError ->
                    Timber.w(firstError, "Primary timetable diff apply failed, retrying with fresh diff")
                    // Retry with a fresh diff against the latest adapter state.
                    services.update(nextItems)
                }.onFailure { finalError ->
                    Timber.e(finalError, "Failed to apply timetable services update safely")
                }
            }
        }
    }

    /**
     * Handles [TimetableEntry] item click
     * @param entry the selected [TimetableEntry] item
     * @param tripSegment the [TripSegment] where [TimetableEntry] was selected
     */
    // This is added to move the logic for getting the trip and tripGroup using waypoints
    // instead of calling [TripPreviewPagerListener.onTimetableEntryClicked] and have the logic
    // on the listening Activity/Fragment and passing this ViewModels' scope
    fun onTimetableEntryClicked(entry: TimetableEntry, tripSegment: TripSegment?) {
        val waypoints = mutableListOf<Waypoint>()
        var segmentToShowIndex = 0

        tripSegment?.trip?.segmentList?.filter {
            !it.isContinuation && !it.isStationary
        }?.mapIndexed { index, segment ->
            if (segment == tripSegment) {
                segmentToShowIndex = index
                waypoints.add(Waypoint.parseFromTimetableEntryAndSegment(segment, entry))
            } else {
                Waypoint.parseFromSegment(segment)?.let { waypoints.add(it) }
            }
        }

        getTripFromWaypoints(waypoints, segmentToShowIndex)
    }

    /**
     * Getting the trip using waypoints
     *
     * @param waypoints list of waypoints from the [Trip.getSegments]
     * @param segmentToShowIndex index of the segment where the [TimetableEntry] was selected
     */
    private fun getTripFromWaypoints(waypoints: List<Waypoint>, segmentToShowIndex: Int = 0) {
        viewModelScope.launch {
            try {
                _showUpdateLoader.postValue(true)
                val config = getRoutingConfig.execute()
                getTripFromWaypoints.execute(config, waypoints).awaitFirstOrNull()
                    ?.let { response ->
                        _showUpdateLoader.postValue(false)
                        processWaypointsResponse(response, segmentToShowIndex)
                    }
            } catch (e: Exception) {
                Timber.e(e)
                _showUpdateLoader.postValue(false)
            }
        }
    }

    /**
     * Getting the [TripGroup] and [Trip] from the [GetTripFromWaypoints.WaypointResponse]
     *
     * @param waypoints [GetTripFromWaypoints.WaypointResponse] from [GetTripFromWaypoints.execute]
     * @param segmentToShowIndex index of the segment where the [TimetableEntry] was selected
     */
    private suspend fun processWaypointsResponse(
        waypoints: GetTripFromWaypoints.WaypointResponse,
        segmentToShowIndex: Int = 0
    ) {
        waypoints.tripGroup?.let { tripGroup ->
            tripGroupRepository.addTripGroups(tripGroup.uuid(), listOf(tripGroup)).await()
            val trip = tripGroup.displayTrip ?: tripGroup.trips?.first()
            if (trip != null) {
                _showTimetableEntry.postValue(
                    ShowTimetableEntry(tripGroup, trip, trip.segmentList[segmentToShowIndex])
                )
            }
        }
    }
}
