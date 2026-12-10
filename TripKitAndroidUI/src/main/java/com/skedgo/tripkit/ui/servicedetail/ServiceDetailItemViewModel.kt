package com.skedgo.tripkit.ui.servicedetail

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.Typeface.BOLD
import android.graphics.drawable.Drawable
import android.graphics.drawable.NinePatchDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.ContextCompat
import androidx.databinding.ObservableField
import androidx.databinding.ObservableInt
import androidx.lifecycle.MutableLiveData
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.core.RxViewModel
import com.skedgo.tripkit.ui.utils.TapAction
import com.skedgo.tripkit.ui.utils.ServiceAccessibility
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.SerialDisposable
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject


class ServiceDetailItemViewModel @Inject constructor(val getStopTimeDisplayText: GetStopTimeDisplayText) :
    RxViewModel() {
    enum class LineDirection {
        START, MIDDLE, END
    }

    var stop: ServiceStop? = null
    val scheduledTime = ObservableField<CharSequence>()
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

    // Replaced by each time shown, so that a slow lookup can't overwrite a newer time, such as
    // the timetable time printing after the real-time time that service.json came with
    private val timeText = SerialDisposable().also { it.autoClear() }

    // Kept so that an update with only an arrival or only a departure keeps the other
    private var shownRealTimes: StopRealTimes? = null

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
        wheelchairIcon.postValue(icon?.let { ContextCompat.getDrawable(context, it) })
        wheelchairAccessibleText.postValue(
            if (icon == null) null else context.getString(accessibility.wheelchairText(accessible))
        )
        wheelchairTint.postValue(
            ContextCompat.getColor(context, if (accessible == false) R.color.divider else R.color.white)
        )
        wheelchairBackground.postValue(
            ContextCompat.getDrawable(
                context,
                if (accessible == false) R.drawable.bg_round_corner_no_wheelchair
                else R.drawable.bg_round_corner_wheelchair
            )
        )
    }

    fun setStop(context: Context, stop: ServiceStop, _lineColor: Int, travelled: Boolean) {
        this.stop = stop
        shownRealTimes = null
        lineColor = _lineColor
        stopName.set(stop.name)
        isTravelled.postValue(travelled)
        presentWheelchairAccessibility(context, stop.wheelchairAccessible)
        if (travelled) {
            scheduledTimeTextColor.set(ContextCompat.getColor(context, R.color.black2))
            stopNameColor.set(ContextCompat.getColor(context, R.color.black2))
        } else {
            scheduledTimeTextColor.set(ContextCompat.getColor(context, R.color.black1))
            stopNameColor.set(ContextCompat.getColor(context, R.color.black))
        }
        scheduledTimeTextColor.set(ContextCompat.getColor(context, R.color.black1))
        timeText.set(getStopTimeDisplayText.execute(stop)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ text ->
                scheduledTime.set(text)
            }, { Timber.e(it) }))
    }

    /**
     * Shows only the real-time time, bold and coloured by its delay like trip segments, as the
     * timetable time next to it makes the list too busy. Null keeps what is shown.
     */
    fun setRealTimes(context: Context, realTimes: StopRealTimes?) {
        val stop = stop ?: return
        val timetableTime = stop.displayTime ?: return
        realTimes ?: return
        val shown = StopRealTimes(
            realTimes.arrival ?: shownRealTimes?.arrival,
            realTimes.departure ?: shownRealTimes?.departure
        ).also { shownRealTimes = it }
        val realTime = TimeUnit.SECONDS.toMillis(
            (if (stop.departureSecs() != 0L) shown.departure else shown.arrival) ?: return
        )
        val delay = TimeUnit.MILLISECONDS.toSeconds(realTime - timetableTime)
        val color = ContextCompat.getColor(
            context,
            when {
                delay > 60 -> R.color.tripKitError
                delay < -60 -> R.color.tripKitWarning
                else -> R.color.tripKitSuccess
            }
        )

        timeText.set(getStopTimeDisplayText.execute(stop, realTime)
            .map<CharSequence> { printedRealTime ->
                SpannableStringBuilder().apply {
                    append(printedRealTime, StyleSpan(BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ text ->
                scheduledTime.set(text)
            }, { Timber.e(it) }))
    }
}