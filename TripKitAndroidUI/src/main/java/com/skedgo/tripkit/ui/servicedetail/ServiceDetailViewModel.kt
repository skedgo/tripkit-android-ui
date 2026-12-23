package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import com.skedgo.tripkit.ui.utils.ServiceAccessibility
import com.skedgo.tripkit.ui.utils.ServiceBadgeColors
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import androidx.databinding.ObservableBoolean
import androidx.databinding.ObservableField
import androidx.databinding.ObservableInt
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.google.gson.Gson
import com.jakewharton.rxrelay2.PublishRelay
import com.jakewharton.rxrelay2.BehaviorRelay
import com.skedgo.TripKit
import com.skedgo.tripkit.ServiceResponse
import com.skedgo.tripkit.common.model.realtimealert.RealtimeAlert
import com.skedgo.tripkit.common.model.stop.ScheduledStop
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.logging.ErrorLogger
import com.skedgo.tripkit.routing.*
import com.skedgo.tripkit.servicedetail.ServiceDetailRepository
import com.skedgo.tripkit.ui.BR
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.core.RxViewModel
import com.skedgo.tripkit.ui.model.ServiceDetailDeparture
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.timetables.matchingRealtimeVehicle
import com.skedgo.tripkit.ui.timetables.GetRealtimeText
import com.skedgo.tripkit.ui.timetables.GetServiceTertiaryText
import com.skedgo.tripkit.ui.timetables.GetServiceTitleText
import com.skedgo.tripkit.ui.trip.details.viewmodel.OccupancyViewModel
import com.skedgo.tripkit.ui.trip.details.viewmodel.ServiceAlertViewModel
import com.skedgo.tripkit.ui.utils.TapAction
import com.skedgo.tripkit.ui.utils.combineWheelchairAccessibility
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.Observable
import io.reactivex.disposables.SerialDisposable
import io.reactivex.rxkotlin.Observables
import me.tatarka.bindingcollectionadapter2.ItemBinding
import org.joda.time.DateTimeZone
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Provider

class ServiceDetailViewModel @Inject constructor(
    private val context: Context,
    private val regionService: RegionService,
    private val serviceDetailRepository: ServiceDetailRepository,
    val occupancyViewModel: OccupancyViewModel,
    private val serviceViewModelProvider: Provider<ServiceDetailItemViewModel>,
    private val getServiceTertiaryText: GetServiceTertiaryText,
    private val getRealtimeText: GetRealtimeText,
) : RxViewModel() {
    private val accessibility by lazy {
        ServiceAccessibility(context).also { policy ->
            policy.changes.observeOn(AndroidSchedulers.mainThread())
                .subscribe { updateAccessibility() }.autoClear()
        }
    }

    private var showKnownServiceAccessibility = false
    private var standaloneDeparture: ServiceDetailDeparture? = null
    private var serviceWheelchairAccessible: Boolean? = null
    private var serviceBicycleAccessible: Boolean? = null

    val stationName = ObservableField<String>()
    val serviceColor: ObservableInt = ObservableInt()
    val serviceTextColor: ObservableInt = ObservableInt(Color.WHITE)
    val serviceNumber = ObservableField<String>()

    val secondaryText = ObservableField<String>()
    val secondaryTextColor: ObservableInt = ObservableInt()
    private var headerEntry: TimetableEntry? = null
    private val _serviceShareUrl = MutableLiveData<String?>(null)
    internal val serviceShareUrl: LiveData<String?> = _serviceShareUrl
    private val headerSelection = BehaviorRelay.create<Pair<TimetableEntry, DateTimeZone>>()
    private val headerSubscription = SerialDisposable().apply { autoClear() }
    private val serviceRequest = SerialDisposable().apply { autoClear() }
    private var requestGeneration = 0
    private var rowsEntry: TimetableEntry? = null
    private var rowVehicles: List<RealTimeVehicle> = emptyList()
    private var displayedVehicle: RealTimeVehicle? = null
    private var usesStopPredictions = false

    private val segmentRealtimeSelection = BehaviorRelay.create<Pair<TimetableEntry, com.skedgo.tripkit.common.model.region.Region>>()

    internal fun bindSegmentRealtime(choreographer: com.skedgo.tripkit.ui.realtime.RealTimeChoreographer) {
        bindFullServiceRealtime(segmentRealtimeSelection.switchMap { (entry, region) ->
            choreographer.getServiceResults(region, entry).map { entry to it }
        })
    }

    private var fullServiceUpdate: com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate? = null
    private var appliedServiceUpdate: com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate? = null

    private data class RealtimePresentation(
        val entry: TimetableEntry,
        val vehicles: List<RealTimeVehicle>,
        val service: com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate? = null
    )

    internal fun bindFullServiceRealtime(updates: Observable<Pair<TimetableEntry, com.skedgo.tripkit.ui.realtime.ServiceRealtimeUpdate>>) {
        bindRealtimePresentation(updates.filter { (entry, update) -> update.serviceTripID == entry.serviceTripId }
            .map { (entry, update) -> RealtimePresentation(entry, update.vehiclesFor(entry), update) })
    }

    private fun resetRowSelection() {
        requestGeneration++
        serviceRequest.set(null)
        fullServiceUpdate = null
        appliedServiceUpdate = null
        rowsEntry = null
        rowVehicles = emptyList()
        displayedVehicle = null
        usesStopPredictions = false
    }

    private fun updateRowPredictions() {
        val entry = headerEntry ?: return
        if (rowsEntry !== entry) return
        val rows = items.get().orEmpty()
        val snapshot = fullServiceUpdate
        val cancelled = entry.isCancelled ||
            entry.realTimeStatus == com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.CANCELLED
        if (snapshot != null && snapshot.serviceTripID == entry.serviceTripId) {
            val predictions = snapshot.stops.orEmpty()
            usesStopPredictions = usesStopPredictions || predictions.any { it.stopSequence != null }
            if (usesStopPredictions) {
                if (cancelled) rows.forEach { it.updateRealtimeStatus(false, true) }
                if (appliedServiceUpdate !== snapshot) {
                    val stopRows = rows.mapNotNull { row -> row.stop?.let { row to it } }
                    val realTimes = applyStopPredictions(stopRows.map { it.second }, predictions)
                    stopRows.zip(realTimes).forEach { (row, times) -> row.first.setRealTimes(times) }
                    appliedServiceUpdate = snapshot
                }
                return
            }
            rows.forEach { row ->
                row.updateRealtimeStatus(hasFullServiceRealtime(entry),
                    entry.isCancelled || entry.realTimeStatus == com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.CANCELLED)
            }
            if (snapshot.stops.orEmpty().isNotEmpty() && appliedServiceUpdate !== snapshot) {
                // service.json constructs scheduled visits on iOS before full-service updates.
                // A cached selected-stop estimate must not erase the first carried delay.
                val current = rows.map {
                    ServiceStopTiming(it.stop?.code.orEmpty(),
                        if (appliedServiceUpdate == null) it.originalArrivalSecs.takeIf { value -> value > 0 } else it.effectiveArrivalSecs,
                        if (appliedServiceUpdate == null) it.originalDepartureSecs.takeIf { value -> value > 0 } else it.effectiveDepartureSecs)
                }
                val updated = updateServiceStopTimings(current, snapshot.stops.orEmpty())
                rows.zip(updated).forEach { (row, timing) ->
                    row.updateTimes(timing.arrival, timing.departure)
                }
                android.util.Log.i("TripGoTimetable", "full-service trip=${entry.serviceTripId} updated=${snapshot.realtimeVehicle?.lastUpdateTime} " +
                    "explicit=${snapshot.stops.orEmpty().take(64)} rendered=${updated.take(64)}")
                appliedServiceUpdate = snapshot
            }
            return
        }
        val predictions = mutableMapOf<ServiceDetailItemViewModel, Long>()
        fun predict(code: String?, scheduled: Long, departure: Boolean, time: Long?) {
            if (code.isNullOrEmpty() || time == null || time <= 0) return
            val matches = rows.filter {
                it.stop?.code == code && (it.originalDepartureSecs != 0L) == departure
            }
            // Stop code identifies the platform, not a visit on a looping service. Never
            // guess between repeated visits; use the original scheduled endpoint time.
            val row = matches.singleOrNull() ?: matches.filter {
                (if (departure) it.originalDepartureSecs else it.originalArrivalSecs) == scheduled
            }.singleOrNull()
            row?.let { predictions[it] = time }
        }
        val startVehicle = entry.matchingRealtimeVehicle(rowVehicles)
        predict(entry.startStopCode, entry.serviceTime.takeIf { it > 0 } ?: entry.startTimeInSecs,
            true, startVehicle?.arriveAtStartStopTime?.takeIf { it > 0 }
                ?: entry.realTimeDeparture.toLong().takeIf { it > 0 })
        val endVehicle = rowVehicles.firstOrNull {
            it.serviceTripId == entry.serviceTripId && it.endStopCode == entry.endStopCode
        }
        predict(entry.endStopCode, entry.endTimeInSecs, false,
            endVehicle?.arriveAtEndStopTime?.takeIf { it > 0 }
                ?: entry.realTimeArrival.toLong().takeIf { it > 0 })
        rows.forEach { row ->
            val initial = row.stop?.serviceRealTimes()
            val prediction = predictions[row]
            row.updateRealtimeStatus(
                if (usesStopPredictions) initial != null || prediction != null
                else entry.realTimeStatus == com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.IS_REAL_TIME,
                cancelled
            )
            if (usesStopPredictions) {
                val times = if (row.originalDepartureSecs > 0) StopRealTimes(initial?.arrival, prediction ?: initial?.departure)
                else StopRealTimes(prediction ?: initial?.arrival, initial?.departure)
                row.setRealTimes(times)
            } else {
                row.updatePrediction(prediction)
            }
        }
    }

    private fun hasFullServiceRealtime(entry: TimetableEntry): Boolean =
        entry.realTimeStatus != com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.INCAPABLE &&
            (entry.realTimeStatus == com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.IS_REAL_TIME ||
                fullServiceUpdate?.stops.orEmpty().isNotEmpty() || appliedServiceUpdate != null)

    internal fun bindRealtimeHeader(updates: Observable<Pair<TimetableEntry, List<RealTimeVehicle>>>) =
        bindRealtimePresentation(updates.map { RealtimePresentation(it.first, it.second) })

    private fun bindRealtimePresentation(updates: Observable<RealtimePresentation>) {
        headerSubscription.set(null)
        headerSubscription.set(
            Observables.combineLatest(headerSelection, updates) { selection, update -> selection to update }
                .observeOn(AndroidSchedulers.mainThread())
                .filter { (selection, update) ->
                    selection.first === headerEntry && update.entry === selection.first
                }
                .subscribe({ (selection, update) ->
                    val entry = selection.first
                    fullServiceUpdate = update.service
                    rowVehicles = update.vehicles
                    updateRowPredictions()
                    val vehicle = entry.matchingRealtimeVehicle(update.vehicles)
                    var fullServiceDeparture: Long? = null
                    if (fullServiceUpdate != null && hasFullServiceRealtime(entry)) {
                        val matches = items.get().orEmpty().filter { it.stop?.code == entry.startStopCode }
                        val selectedRow = matches.singleOrNull() ?: matches.singleOrNull { it.originalDepartureSecs == entry.serviceTime }
                        fullServiceDeparture = selectedRow?.effectiveDepartureSecs
                        fullServiceDeparture?.let { time -> vehicle?.arriveAtStartStopTime = time }
                    }
                    android.util.Log.i("TripGoTimetable", "detail trip=${entry.serviceTripId} " +
                        "stop=${entry.startStopCode} scheduled=${entry.serviceTime} " +
                        "predicted=${vehicle?.arriveAtStartStopTime?.takeIf { it > 0 }
                            ?: entry.realTimeDeparture.toLong().takeIf { it > 0 } ?: entry.startTimeInSecs} " +
                        "updated=${vehicle?.lastUpdateTime} direction=${entry.serviceDirection}")
                    // The map also writes entry.realtimeVehicle. Use this emission directly so
                    // presentation does not depend on subscriber order or mutate the selection.
                    val presentation = TimetableEntry().apply {
                        serviceTripId = entry.serviceTripId
                        startTimeInSecs = entry.startTimeInSecs
                        endTimeInSecs = entry.endTimeInSecs
                        serviceTime = entry.serviceTime
                        realTimeDeparture = fullServiceDeparture?.toInt() ?: entry.realTimeDeparture
                        realTimeArrival = entry.realTimeArrival
                        realTimeStatus = if (fullServiceUpdate != null && hasFullServiceRealtime(entry))
                            com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.IS_REAL_TIME else entry.realTimeStatus
                        isCancelled = entry.isCancelled
                        realtimeVehicle = vehicle
                    }
                    val (text, color) = getRealtimeText.execute(selection.second, presentation, vehicle)
                    secondaryText.set(text)
                    secondaryTextColor.set(ContextCompat.getColor(context, color))
                    val previousVehicle = displayedVehicle
                    val occupancyVehicle = if (update.service != null && vehicle != null && previousVehicle != null &&
                        vehicle.lastUpdateTime > 0 && vehicle.lastUpdateTime < previousVehicle.lastUpdateTime
                    ) previousVehicle else vehicle
                    updateVehicleInformation(occupancyVehicle)
                }, { Timber.e(it, "Error updating service detail realtime header") })
        )
    }

    internal fun unbindRealtimeHeader() {
        headerSubscription.set(null)
    }
    val tertiaryText = ObservableField<String>()
    val showWheelchairAccessible = ObservableBoolean(false)

    val wheelchairAccessibleText = ObservableField<String>()
    val showExpandableMenu = ObservableBoolean(false)
    val isExpandableMenuExpanded = ObservableBoolean(true)
    val onExpandMenuClick = TapAction.create {
        isExpandableMenuExpanded.set(true)
    }
    val modeInfo = ObservableField<ModeInfo>()

    val wheelchairIcon = ObservableField<Drawable?>()

    val showOccupancyInfo = ObservableBoolean(false)

    val lastUpdatedText = ObservableField<String>()
    private val informationTimestamp = BehaviorRelay.createDefault(0L)
    private val informationAgeSubscription = SerialDisposable().apply { autoClear() }

    internal fun startInformationAge(
        scheduler: io.reactivex.Scheduler = io.reactivex.schedulers.Schedulers.computation(),
        nowMillis: () -> Long = System::currentTimeMillis
    ) {
        informationAgeSubscription.set(null)
        informationAgeSubscription.set(
            informationTimestamp.switchMap { timestamp ->
                if (timestamp <= 0) Observable.just("") else
                    Observable.interval(0, 1, java.util.concurrent.TimeUnit.SECONDS, scheduler)
                        .map { ServiceInformationAge.format(context, timestamp, nowMillis()) }
            }.distinctUntilChanged().observeOn(AndroidSchedulers.mainThread())
                .subscribe({ lastUpdatedText.set(it) }, { Timber.e(it) })
        )
    }

    internal fun stopInformationAge() {
        informationAgeSubscription.set(null)
    }

    private fun updateVehicleInformation(vehicle: RealTimeVehicle?) {
        displayedVehicle = vehicle
        // Clear the previous service's occupancy when an update has no usable vehicle.
        occupancyViewModel.setOccupancy(vehicle ?: RealTimeVehicle(), false)
        showOccupancyInfo.set(occupancyViewModel.hasInformation())
        val timestamp = vehicle?.lastUpdateTime?.takeIf { it > 0 } ?: 0L
        informationTimestamp.accept(timestamp)
        lastUpdatedText.set(ServiceInformationAge.format(context, timestamp, System.currentTimeMillis()))
        updateAccessibility()
    }

    val itemBinding: ItemBinding<ServiceDetailItemViewModel> by lazy {
        ItemBinding.of<ServiceDetailItemViewModel>(
            BR.viewModel,
            R.layout.service_detail_fragment_list_item
        )
    }

    val items: ObservableField<List<ServiceDetailItemViewModel>> = ObservableField(emptyList())
    val onItemClicked = PublishRelay.create<ServiceStop>()
    var showCloseButton = ObservableBoolean(false)

    private val _alerts = MutableLiveData<List<RealtimeAlert>>()
    val alerts: LiveData<List<RealtimeAlert>> = _alerts

    var alertClickListener: AlertClickListener? = null

    private val _showBicycleAccessible = MutableLiveData(false)
    val showBicycleAccessible: LiveData<Boolean> = _showBicycleAccessible

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private fun updateAccessibility() {
        val icon = if (showKnownServiceAccessibility) {
            when (serviceWheelchairAccessible) {
                true -> R.drawable.ic_wheelchair
                false -> R.drawable.ic_wheelchair_not_accessible
                null -> null
            }
        } else {
            accessibility.wheelchairIcon(serviceWheelchairAccessible)
        }
        wheelchairIcon.set(icon?.let { ContextCompat.getDrawable(context, it) })
        showWheelchairAccessible.set(icon != null)
        wheelchairAccessibleText.set(icon?.let {
            context.getString(when (serviceWheelchairAccessible) {
                true -> R.string.wheelchair_accessible
                false -> R.string.not_wheelchair_accessible
                null -> R.string.wheelchair_accessibility_unknown
            })
        })
        val bicycleVisible = if (showKnownServiceAccessibility) {
            serviceBicycleAccessible == true
        } else {
            accessibility.showBicycle(serviceBicycleAccessible)
        }
        _showBicycleAccessible.value = bicycleVisible
        showExpandableMenu.set(showOccupancyInfo.get() || icon != null || bicycleVisible || informationTimestamp.value!! > 0)
        isExpandableMenuExpanded.set(true)
    }

    fun setAlerts(alerts: List<RealtimeAlert>?) {
        _alerts.postValue(alerts.orEmpty())
    }

    fun setup(
        region: String,
        regionUrls: List<String>? = null,
        serviceId: String,
        serviceName: String?,
        serviceNumber: String?,
        serviceColor: ServiceColor?,
        serviceTextColor: ServiceColor? = null,
        operator: String?,
        startStopCode: String?,
        endStopCode: String?,
        embarkation: Long,
        realTimeVehicle: RealTimeVehicle?,
        wheelchairAccessible: Boolean?,
        bicycleAccessible: Boolean?,
        schedule: Pair<String, Int>? = null,
        modeInfo: ModeInfo? = null,
        travelledBoundaryStopCode: String? = null
    ) {
        if (headerEntry?.serviceTripId != serviceId) {
            headerEntry = null
            resetRowSelection()
        }
        val generation = ++requestGeneration
        val requestEntry = headerEntry
        this.stationName.set(serviceName)
        this.serviceNumber.set(serviceNumber)

        schedule?.let {
            secondaryText.set(it.first)
            secondaryTextColor.set(ContextCompat.getColor(context, it.second))
        }

        modeInfo?.let {
            this.modeInfo.set(modeInfo)
        }

        val globalConfigs = TripKit.getInstance().configs()
        if (globalConfigs.showOperatorNames()) {
            tertiaryText.set(operator)
        }

        serviceWheelchairAccessible = wheelchairAccessible
        serviceBicycleAccessible = bicycleAccessible
        updateVehicleInformation(realTimeVehicle)

        val badge = ServiceBadgeColors.of(serviceColor, serviceTextColor)
        this.serviceColor.set(badge?.background ?: Color.TRANSPARENT)
        this.serviceTextColor.set(badge?.text ?: Color.WHITE)

        val request = if (regionUrls != null) {
            serviceDetailRepository.getService(
                baseUrls = regionUrls,
                region = region,
                serviceTripId = serviceId,
                operator = operator,
                startStopCode = startStopCode,
                endStopCode = endStopCode,
                embarkationTimeInSecs = embarkation,
                encode = true
            )
        } else {
            serviceDetailRepository.getService(
                region = region,
                serviceTripId = serviceId,
                operator = operator,
                startStopCode = startStopCode,
                endStopCode = endStopCode,
                embarkationTimeInSecs = embarkation,
                encode = true
            )
        }

        val departure = standaloneDeparture
        serviceRequest.set(request.doOnSubscribe {
            _isLoading.postValue(true)
        }.observeOn(AndroidSchedulers.mainThread())
            .filter { generation == requestGeneration && requestEntry === headerEntry }
            .subscribe(
            {
                _isLoading.postValue(false)
                if (departure != null) {
                    updateDownloadedAccessibility(it, serviceId, departure)
                }
                processResponse(it, travelledBoundaryStopCode)
            }, {
                _isLoading.postValue(false)
                Timber.e(it)
            }
        ))
    }

    fun setup(segment: TripSegment) {
        showKnownServiceAccessibility = false
        standaloneDeparture = null
        resetRowSelection()
        val entry = TimetableEntry().apply {
            serviceTripId = segment.serviceTripId
            stopCode = segment.startStopCode
            endStopCode = segment.endStopCode
            serviceTime = segment.timetableStartTime.takeIf { it > 0 } ?: segment.startTimeInSecs
            startTimeInSecs = serviceTime
            endTimeInSecs = segment.endTimeInSecs
            realTimeDeparture = if (segment.isRealTime) segment.startTimeInSecs.toInt() else 0
            realTimeArrival = if (segment.isRealTime) segment.endTimeInSecs.toInt() else 0
            realTimeStatus = if (segment.isRealTime) com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.IS_REAL_TIME
                else com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus.CAPABLE
            operator = segment.serviceOperator
            realtimeVehicle = segment.realTimeVehicle
        }
        headerEntry = entry
        rowVehicles = entry.realtimeVehicle?.let(::listOf).orEmpty()
        regionService.getRegionByLocationAsync(segment.from)
            .observeOn(AndroidSchedulers.mainThread())
            .filter { headerEntry === entry }
            .subscribe({
                val serviceName = segment.serviceDirection?.takeIf { it.isNotBlank() }
                    ?: segment.serviceName
                setup(
                    region = it.name.orEmpty(),
                    regionUrls = it.getURLs(),
                    serviceId = segment.serviceTripId.orEmpty(),
                    serviceName = serviceName,
                    serviceNumber = segment.serviceNumber,
                    serviceColor = segment.serviceColor,
                    serviceTextColor = segment.serviceTextColor,
                    operator = segment.serviceOperator,
                    startStopCode = segment.startStopCode.orEmpty(),
                    endStopCode = segment.endStopCode,
                    embarkation = if(segment.timetableStartTime == 0L) {
                        segment.startTimeInSecs
                    } else {
                        segment.timetableStartTime
                    },
                    realTimeVehicle = segment.realTimeVehicle,
                    wheelchairAccessible = segment.wheelchairAccessible,
                    bicycleAccessible = segment.bicycleAccessible,
                    schedule = getRealtimeText.execute(it.timezone?.let(DateTimeZone::forID) ?: DateTimeZone.getDefault(), entry, entry.realtimeVehicle)
                )
                tertiaryText.set(listOfNotNull(segment.platform?.takeIf { value -> value.isNotBlank() },
                    segment.serviceOperator?.takeIf { value -> TripKit.getInstance().configs().showOperatorNames() && value.isNotBlank() }
                ).joinToString(" • "))
                headerSelection.accept(entry to (it.timezone?.let(DateTimeZone::forID) ?: DateTimeZone.getDefault()))
                segmentRealtimeSelection.accept(entry to it)
            }, {
                Timber.e(it)
            })
            .autoClear()

        _alerts.postValue(segment.alerts)
    }

    fun setup(_stop: ScheduledStop, _entry: TimetableEntry) {
        _serviceShareUrl.value = null
        resetRowSelection()
        headerEntry = _entry
        rowVehicles = _entry.realtimeVehicle?.let(::listOf).orEmpty()
        regionService.getRegionByLocationAsync(_stop)
            .observeOn(AndroidSchedulers.mainThread())
            .filter { headerEntry === _entry }
            .subscribe({
                // Trip Preview uses the segment overload and retains its preference filtering.
                showKnownServiceAccessibility =
                    context.resources.getBoolean(R.bool.trip_kit_show_known_service_accessibility)
                standaloneDeparture = if (showKnownServiceAccessibility) {
                    val departure = _entry.serviceDetailDeparture
                    val boardingCode = departure?.boardingStopCode ?: _entry.startStopCode
                    val boarding = departure?.boardingStop ?: boardingCode?.takeIf(String::isNotBlank)?.let { code ->
                        if (_stop.code == code) _stop else _stop.children.orEmpty().firstOrNull { it.code == code }
                    }
                    val alighting = departure?.alightingStop?.takeIf { !_entry.pairIdentifier.isNullOrBlank() }
                    ServiceDetailDeparture(
                        if (departure == null) _entry.wheelchairAccessible else departure.wheelchairAccessible,
                        boardingCode,
                        boarding,
                        alighting
                    )
                } else {
                    null
                }
                _serviceShareUrl.value = createServiceShareUrl(
                    context.getString(R.string.service_share_host),
                    it.name,
                    _entry.startStopCode,
                    _entry.serviceTripId
                )
                val platform = _entry.startPlatform?.trim()?.takeIf { it.isNotEmpty() }
                    ?: _entry.startStopShortName?.trim()?.takeIf { it.isNotEmpty() }
                val direction = _entry.serviceDirection?.trim()?.takeIf { it.isNotEmpty() }
                    ?: _entry.serviceName?.takeIf { it.isNotBlank() }
                val serviceTitle = if (platform == null && _entry.serviceName.isNullOrEmpty()) {
                    getServiceTertiaryText.execute(_entry).trim()
                } else {
                    listOfNotNull(platform, direction).joinToString(" ⋅ ")
                }
                setup(
                    region = it.name.orEmpty(),
                    regionUrls = it.getURLs(),
                    serviceId = _entry.serviceTripId.orEmpty(),
                    serviceName = serviceTitle,
                    serviceNumber = _entry.serviceNumber,
                    serviceColor = _entry.serviceColor,
                    serviceTextColor = _entry.serviceTextColor,
                    operator = _entry.operator,
                    // A stop-based service detail should show the complete service. Supplying the
                    // selected stop code makes service.json return only a partial set of shapes.
                    startStopCode = null,
                    endStopCode = null,
                    embarkation = _entry.startTimeInSecs,
                    realTimeVehicle = _entry.realtimeVehicle,
                    wheelchairAccessible = standaloneDeparture.let { standalone ->
                        if (standalone == null) {
                            _entry.wheelchairAccessible
                        } else {
                            combineWheelchairAccessibility(
                                standalone.wheelchairAccessible,
                                standalone.boardingStop?.wheelchairAccessible,
                                standalone.alightingStop?.wheelchairAccessible
                            )
                        }
                    },
                    bicycleAccessible = _entry.bicycleAccessible,
                    schedule = getRealtimeText.execute(
                        it.timezone?.let(DateTimeZone::forID) ?: _stop.dateTimeZone,
                        _entry,
                        _entry.realtimeVehicle
                    ),
                    modeInfo = _entry.modeInfo,
                    travelledBoundaryStopCode = _entry.startStopCode
                )
                tertiaryText.set(_entry.operator?.takeIf {
                    TripKit.getInstance().configs().showOperatorNames() && it.isNotBlank()
                })
                headerSelection.accept(_entry to (it.timezone?.let(DateTimeZone::forID) ?: _stop.dateTimeZone))
            }, {
                it.printStackTrace()
            }).autoClear()
    }

    private fun updateDownloadedAccessibility(
        response: ServiceResponse,
        serviceId: String,
        departure: ServiceDetailDeparture
    ) {
        var requestedServiceId = serviceId
        var previousServiceId: String? = null
        var serviceShape: Shape? = null
        var boardingVisit: ServiceStop? = null
        for (shape in response.shapes()) {
            if (shape.encodedWaypoints.isNullOrEmpty()) continue
            val shapeServiceId = shape.serviceTripId
            // Match the iOS shape conversion's assignments to the requested service.
            if (shapeServiceId == null || previousServiceId == null ||
                shapeServiceId == previousServiceId || shapeServiceId == requestedServiceId
            ) {
                requestedServiceId = shapeServiceId ?: requestedServiceId
                serviceShape = shape
                if (boardingVisit == null && !departure.boardingStopCode.isNullOrBlank()) {
                    boardingVisit = shape.stops.orEmpty().firstOrNull {
                        it.code == departure.boardingStopCode
                    }
                }
            }
            previousServiceId = shapeServiceId ?: requestedServiceId
        }

        val loadedShape = serviceShape ?: return
        val boarding = if (departure.boardingStop != null) {
            departure.boardingStop.wheelchairAccessible
        } else {
            boardingVisit?.wheelchairAccessible
        }
        serviceWheelchairAccessible = combineWheelchairAccessibility(
            loadedShape.wheelchairAccessible,
            boarding,
            departure.alightingStop?.wheelchairAccessible
        )
        serviceBicycleAccessible = loadedShape.bicycleAccessible
        updateAccessibility()
    }

    fun processResponse(response: ServiceResponse, travelledBoundaryStopCode: String? = null) {
        val stops = response.shapes().flatMap { shape ->
            shape.stops.orEmpty().map { stop -> shape to stop }
        }
        val travelledBoundaryIndex = travelledBoundaryStopCode?.let { stopCode ->
            stops.indexOfFirst { (_, stop) -> stop.code == stopCode }.takeIf { it >= 0 }
        }
        usesStopPredictions = usesStopPredictions || stops.any { (_, stop) ->
            stop.stopSequence != null || stop.serviceRealTimes() != null
        }
        val list = stops.mapIndexed { index, (shape, stop) ->
            serviceViewModelProvider.get().apply {
                // A complete service response can contain a single shape with one travelled value
                // for the whole route. In that case, use the selected timetable stop as the local
                // boundary so earlier stops remain visually travelled without trimming the list.
                val isTravelled = travelledBoundaryIndex?.let { index < it } ?: !shape.isTravelled
                this.setStop(context, stop, shape.serviceColor.color, isTravelled)
                stop.serviceRealTimes()?.let(::setRealTimes)
                this.setDrawable(context, ServiceDetailItemViewModel.LineDirection.MIDDLE)
                this.onItemClick.observable.subscribe { stopInfo ->
                    stopInfo?.let { onItemClicked.accept(it) }
                }.autoClear()
            }
        }

        items.get()?.forEach { vm ->
            vm.onCleared()
        }
        list.firstOrNull()?.setDrawable(context, ServiceDetailItemViewModel.LineDirection.START)
        list.lastOrNull()?.setDrawable(context, ServiceDetailItemViewModel.LineDirection.END)
        items.set(list)
        rowsEntry = headerEntry
        appliedServiceUpdate = null
        updateRowPredictions()
        // Rows may load after the first full-service snapshot. Re-render the header from
        // that same snapshot once selected visit geometry/times are available.
        headerSelection.value?.takeIf { it.first === headerEntry }?.let { headerSelection.accept(it) }
    }

    override fun onCleared() {
        super.onCleared()
        items.get()?.forEach {
            it.onCleared()
        }
    }
}
