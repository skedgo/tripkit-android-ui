package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.NinePatchDrawable
import androidx.core.content.ContextCompat
import androidx.databinding.ObservableField
import androidx.databinding.ObservableInt
import androidx.lifecycle.MutableLiveData
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.core.RxViewModel
import com.skedgo.tripkit.ui.utils.TapAction
import com.jakewharton.rxrelay2.BehaviorRelay
import com.skedgo.tripkit.ui.utils.ServiceAccessibility
import io.reactivex.android.schedulers.AndroidSchedulers
import timber.log.Timber
import javax.inject.Inject


class ServiceDetailItemViewModel @Inject constructor(val getStopTimeDisplayText: GetStopTimeDisplayText) :
    RxViewModel() {
    enum class LineDirection {
        START, MIDDLE, END
    }

    private var rowContext: Context? = null
    private var travelled = false
    private var cancelled = false
    private var realtimeAvailable = false
    var stop: ServiceStop? = null
    val scheduledTime = ObservableField<String>()
    internal var originalDepartureSecs: Long = 0
        private set
    internal var originalArrivalSecs: Long = 0
        private set
    internal var predictedTimeSecs: Long? = null
        private set
    internal var effectiveArrivalSecs: Long? = null
        private set
    internal var effectiveDepartureSecs: Long? = null
        private set
    private val timeSelections = BehaviorRelay.create<ServiceStop>()

    init {
        timeSelections.switchMap { presentation ->
            getStopTimeDisplayText.execute(presentation)
                .observeOn(AndroidSchedulers.mainThread())
        }.subscribe({ scheduledTime.set(it) }, { Timber.e(it) }).autoClear()
    }

    internal fun updatePrediction(timeSecs: Long?) {
        val prediction = timeSecs?.takeIf { it > 0 }
        if (predictedTimeSecs == prediction) return
        predictedTimeSecs = prediction
        updateTimeColor()
        updateTimes(
            if (originalArrivalSecs > 0) (if (originalDepartureSecs == 0L) prediction else null) ?: originalArrivalSecs else null,
            if (originalDepartureSecs > 0) prediction ?: originalDepartureSecs else null
        )
    }
    internal fun setRealTimes(times: StopRealTimes?) {
        if (times == null || (times.arrival == null && times.departure == null)) return
        realtimeAvailable = true
        updateTimes(times.arrival ?: effectiveArrivalSecs, times.departure ?: effectiveDepartureSecs)
    }

    internal fun updateTimes(arrival: Long?, departure: Long?) {
        effectiveArrivalSecs = arrival
        effectiveDepartureSecs = departure
        val preferred = departure ?: arrival
        val original = if (originalDepartureSecs > 0) originalDepartureSecs else originalArrivalSecs
        predictedTimeSecs = preferred?.takeIf { it != original }
        updateTimeColor()
        stop?.let { originalStop ->
            timeSelections.accept(ServiceStop().apply {
                fillFrom(originalStop)
                arrivalTime = arrival ?: 0
                setDepartureSecs(departure ?: 0)
            })
        }
    }
    internal fun updateRealtimeStatus(available: Boolean, cancelled: Boolean) {
        realtimeAvailable = available
        this.cancelled = cancelled
        updateTimeColor()
    }

    private fun updateTimeColor() {
        val context = rowContext ?: return
        val original = if (originalDepartureSecs != 0L) originalDepartureSecs else originalArrivalSecs
        val prediction = predictedTimeSecs
        val color = when {
            // The row container already halves opacity outside the selected journey.
            travelled -> R.color.black1
            cancelled -> R.color.tripKitError
            prediction == null && !realtimeAvailable -> R.color.black1
            prediction == null || original <= 0 -> R.color.tripKitSuccess
            kotlin.math.abs(prediction / 60 - original / 60) <= 1 -> R.color.tripKitSuccess
            else -> R.color.tripKitWarning
        }
        scheduledTimeTextColor.set(ContextCompat.getColor(context, color))
    }

    val scheduledTimeTextColor = ObservableInt()
    var lineColor = 0
    val lineDrawable = ObservableField<NinePatchDrawable>()
    val stopName = ObservableField<String>()
    val stopNameColor = ObservableInt()
    val onItemClick = TapAction.create { stop }
    val isTravelled = MutableLiveData(false)
    val wheelchairIcon = MutableLiveData<Drawable?>()
    val wheelchairTint = MutableLiveData<Int>()
    val wheelchairBackground = MutableLiveData<Drawable?>()
    val wheelchairAccessibleText = MutableLiveData<String?>()

    fun setDrawable(context: Context, direction: LineDirection) {
        when (direction) {
            LineDirection.START -> lineDrawable.set(
                ContextCompat.getDrawable(
                    context,
                    R.drawable.service_line_start
                ) as NinePatchDrawable
            )
            LineDirection.MIDDLE -> lineDrawable.set(
                ContextCompat.getDrawable(
                    context,
                    R.drawable.service_line_middle
                ) as NinePatchDrawable
            )
            LineDirection.END -> lineDrawable.set(
                ContextCompat.getDrawable(
                    context,
                    R.drawable.service_line_end
                ) as NinePatchDrawable
            )
        }

        lineDrawable.get()?.setColorFilter(lineColor, PorterDuff.Mode.SRC_ATOP)
    }

    private fun presentWheelchairAccessibility(context: Context, accessible: Boolean?) {
        val accessibility = ServiceAccessibility(context)
        val icon = accessibility.wheelchairIcon(accessible)
        wheelchairIcon.publish(icon?.let { ContextCompat.getDrawable(context, it) })
        wheelchairAccessibleText.publish(
            if (icon == null) null else context.getString(accessibility.wheelchairText(accessible))
        )
        wheelchairTint.publish(
            ContextCompat.getColor(context, if (accessible == false) R.color.divider else R.color.white)
        )
        wheelchairBackground.publish(
            ContextCompat.getDrawable(
                context,
                if (accessible == false) R.drawable.bg_round_corner_no_wheelchair
                else R.drawable.bg_round_corner_wheelchair
            )
        )
    }

    fun setStop(context: Context, stop: ServiceStop, _lineColor: Int, travelled: Boolean) {
        this.stop = stop
        rowContext = context
        this.travelled = travelled
        cancelled = false
        realtimeAvailable = false
        originalDepartureSecs = stop.departureSecs()
        originalArrivalSecs = stop.arrivalTime
        predictedTimeSecs = null
        lineColor = _lineColor
        stopName.set(stop.name)
        isTravelled.publish(travelled)
        presentWheelchairAccessibility(context, stop.wheelchairAccessible)
        if (travelled) {
            scheduledTimeTextColor.set(ContextCompat.getColor(context, R.color.black2))
            stopNameColor.set(ContextCompat.getColor(context, R.color.black2))
        } else {
            scheduledTimeTextColor.set(ContextCompat.getColor(context, R.color.black1))
            stopNameColor.set(ContextCompat.getColor(context, R.color.black))
        }
        updateTimeColor()
        effectiveArrivalSecs = originalArrivalSecs.takeIf { it > 0 }
        effectiveDepartureSecs = originalDepartureSecs.takeIf { it > 0 }
        timeSelections.accept(stop)
    }

    // Geometry inputs must be available before the first bound row layout on main.
    private fun <T> MutableLiveData<T>.publish(value: T) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) this.value = value
        else postValue(value)
    }

}