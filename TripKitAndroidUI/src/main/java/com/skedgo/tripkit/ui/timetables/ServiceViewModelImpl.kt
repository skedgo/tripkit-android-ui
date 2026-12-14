package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.os.Looper
import io.reactivex.disposables.SerialDisposable
import com.skedgo.tripkit.ui.utils.ServiceAccessibility
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import androidx.lifecycle.MutableLiveData
import com.skedgo.TripKit
import com.skedgo.rxtry.subscribeWithErrorHandling
import com.skedgo.tripkit.common.model.realtimealert.RealTimeStatus
import com.skedgo.tripkit.logging.ErrorLogger
import com.skedgo.tripkit.routing.ModeInfo
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.model.TimetableEntry
import com.skedgo.tripkit.ui.trip.details.viewmodel.OccupancyViewModel
import com.skedgo.tripkit.ui.trip.details.viewmodel.ServiceAlertViewModel
import com.skedgo.tripkit.ui.utils.TapAction
import com.skedgo.tripkit.ui.utils.TimeSpanUtils
import io.reactivex.android.schedulers.AndroidSchedulers
import org.joda.time.DateTimeZone
import java.util.concurrent.TimeUnit
import javax.inject.Inject

internal class ServiceViewModelImpl @Inject constructor(
    private val context: Context,
    override val occupancyViewModel: OccupancyViewModel,
    override val serviceAlertViewModel: ServiceAlertViewModel,
    private val getServiceTitleText: GetServiceTitleText,
    private val getServiceTertiaryText: GetServiceTertiaryText,
    private val getRealtimeText: GetRealtimeText,
    private val errorLogger: ErrorLogger
) : ServiceViewModel() {
    private val countdown = SerialDisposable().apply { autoClear() }
    private val alerts = SerialDisposable().apply { autoClear() }
    private var countdownActive = true
    private var released = false
    init { TimetableRowMetrics.rows.incrementAndGet() }

    internal fun setCountdownActive(active: Boolean) {
        if (countdownActive == active) return
        countdownActive = active
        countdown.set(null)
        if (active && this::service.isInitialized) presentCountDownTimeForFrequency()
    }

    override fun onCleared() {
        if (released) return
        released = true
        super.onCleared()
        TimetableRowMetrics.rows.decrementAndGet()
    }

    //  override val wheelchairAccessible = ObservableBoolean(false)
    private val accessibility by lazy {
        ServiceAccessibility(context).also { policy ->
            policy.changes
                .doOnSubscribe { TimetableRowMetrics.accessibility.incrementAndGet() }
                .doFinally { TimetableRowMetrics.accessibility.decrementAndGet() }
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe { updateAccessibility() }.autoClear()
        }
    }

    override val wheelchairIcon = MutableLiveData<Drawable?>()
    override val wheelchairTint = MutableLiveData<Int>(Color.BLACK)
    override val wheelchairBackgroundTint =
        MutableLiveData<Drawable>(
            ContextCompat.getDrawable(context, R.drawable.bg_round_corner_wheelchair)
        )

    override val serviceNumber = MutableLiveData<String>()
    override val secondaryText = MutableLiveData<String>()
    override val secondaryTextColor: MutableLiveData<Int> = MutableLiveData()
    override val showOccupancyInfo = MutableLiveData(false)
    override val showBicycleAccessible = MutableLiveData(false)

    override val tertiaryText = MutableLiveData<String>()
    override val quaternaryText = MutableLiveData<String>()
    override val countDownTimeText = MutableLiveData<String>()
    override val countDownTimeTextColor = MutableLiveData<Int>(R.color.tripKitSuccess)
    override val alpha = MutableLiveData(1f)
    override val isOnTime = MutableLiveData<Boolean>()

    override val serviceColor: MutableLiveData<Int> = MutableLiveData()
    override val isCurrentTrip = MutableLiveData(false)

    override val countDownTimeTextBack: MutableLiveData<Drawable> = MutableLiveData()
    override val modeInfo: MutableLiveData<ModeInfo> = MutableLiveData()
    override val onItemClick = TapAction.create { service }

    override val onAlertsClick = TapAction.create { service.alerts }

    override lateinit var service: TimetableEntry
    override lateinit var dateTimeZone: DateTimeZone

    override fun getRealTimeDeparture() = realTimeDeparture(service, service.realtimeVehicle)

    override fun setService(
        _currentTripId: String,
        _service: TimetableEntry,
        _dateTimeZone: DateTimeZone
    ) {
        service = _service
        this.isCurrentTrip.publish(_currentTripId == service.serviceTripId)
        dateTimeZone = _dateTimeZone
        updateInfo()
    }

    private fun updateInfo() {

        modeInfo.publish(service.modeInfo)
        if (service.serviceNumber.isNullOrBlank()) {
            serviceNumber.publish(service.serviceName)
        } else {
            serviceNumber.publish(service.serviceNumber)
        }
        val (secondaryMessage, color, isOnTime) = getRealtimeText.getWithIsOnTime(
            dateTimeZone,
            service,
            service.realtimeVehicle
        )
        this.isOnTime.publish(isOnTime)
        secondaryText.publish(secondaryMessage)
        secondaryTextColor.publish(ContextCompat.getColor(context, color))
        tertiaryText.publish(getServiceTertiaryText.execute(service))

        val globalConfigs = TripKit.getInstance().configs()
        if (globalConfigs.showOperatorNames()) {
            quaternaryText.publish(service.operator)
        }

        setBicycleAccessible()
        presentOccupancy()
        presentCountDownTimeForFrequency()
        presentServiceColor(service)
        initHelpersVMs(service)
    }

    private fun setBicycleAccessible() {
        showBicycleAccessible.publish(accessibility.showBicycle(service.bicycleAccessible))
    }

    private fun presentOccupancy() {
        val vehicle = service.realtimeVehicle
        if (vehicle == null) {
            occupancyViewModel.hasOccupancyInformation.set(false)
            occupancyViewModel.hasOccupancySingleInformation.set(false)
            occupancyViewModel.occupancyText.set(null)
            occupancyViewModel.drawableLeft.set(null)
            occupancyViewModel.items.clear()
        } else {
            occupancyViewModel.setOccupancy(vehicle, false)
        }
        showOccupancyInfo.publish(occupancyViewModel.hasInformation())
    }

    private fun presentCountDownTimeForFrequency() {
        countdown.set(null)
        if (countdownActive && !service.isFrequencyBased) {
            countdown.set(service.getTimeLeftToDepartInterval(30, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .doOnSubscribe { TimetableRowMetrics.countdowns.incrementAndGet() }
                .doFinally { TimetableRowMetrics.countdowns.decrementAndGet() }
                .subscribe({ presentCountDownTime(it) }, errorLogger::logError))
        }
    }

    private fun presentCountDownTime(departureCountDownTimeInMins: Long) {
        if (service.realTimeStatus == RealTimeStatus.CANCELLED || service.isCancelled) {
            countDownTimeText.publish(context.getString(R.string.cancelled))
            countDownTimeTextColor.publish(
                ContextCompat.getColor(context, R.color.tripKitError)
            )
        } else {
            countDownTimeTextColor.publish(
                ContextCompat.getColor(context, R.color.tripKitSuccess)
            )
            countDownTimeText.publish(
                departureCountdown(departureCountDownTimeInMins)
            )
        }


        if (departureCountDownTimeInMins < 0 || service.isCancelled) {
            countDownTimeTextBack.value =
                ContextCompat.getDrawable(
                    context,
                    R.drawable.v4_shape_rect_cancelled
                )
            alpha.value = 0.5f
        } else {
            countDownTimeTextBack.value =
                ContextCompat.getDrawable(
                    context,
                    R.drawable.v4_shape_btn_positive_normal
                )
            alpha.value = 1f
        }
    }

    private fun presentServiceColor(service: TimetableEntry) {
        service.serviceColor?.let {
            when (it.color) {
                Color.BLACK, Color.WHITE -> {
                    serviceColor.publish(Color.BLACK)
                }
                else -> {
                    serviceColor.publish(it.color)
                }
            }
        }
    }

    private fun initHelpersVMs(service: TimetableEntry) {
        updateAccessibility()
        serviceAlertViewModel.setAlerts(service.alerts)
        alerts.set(serviceAlertViewModel.showAlertsObservable
            .subscribeWithErrorHandling { onAlertsClick.perform() })
    }
    private fun updateAccessibility() {
        val icon = accessibility.wheelchairIcon(service.wheelchairAccessible)
        wheelchairIcon.publish(icon?.let { ContextCompat.getDrawable(context, it) })
        wheelchairTint.publish(ContextCompat.getColor(context,
            if (service.wheelchairAccessible == false) R.color.divider else R.color.white))
        wheelchairBackgroundTint.publish(ContextCompat.getDrawable(context,
            if (service.wheelchairAccessible == false) R.drawable.bg_round_corner_no_wheelchair
            else R.drawable.bg_round_corner_wheelchair))
        setBicycleAccessible()
    }

}
// Bind visible text and its click sender in the same main-thread turn. Background preference
// callers retain LiveData's thread-safe posting behavior.
private fun <T> MutableLiveData<T>.publish(value: T?) {
    if (Looper.myLooper() == Looper.getMainLooper()) this.value = value else postValue(value)
}
