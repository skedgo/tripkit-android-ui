package com.skedgo.tripkit.ui.timetables

import com.skedgo.tripkit.common.StyleManager
import com.skedgo.tripkit.ui.utils.TimeSpanUtils
import kotlin.math.abs

/** iOS timetable pessimistic rounding, using the host's existing localized unit labels. */
internal fun departureCountdown(minutes: Long): String {
    val effective = when {
        minutes < 0 -> minutes
        minutes < 2 -> 0
        minutes < 10 -> minutes
        minutes < 20 -> minutes / 2 * 2
        else -> minutes / 5 * 5
    }
    if (effective == 0L) return StyleManager.FORMAT_TIME_SPAN_NOW
    val absolute = abs(minutes)
    return when {
        absolute >= 1440 -> "${absolute / 1440} ${StyleManager.FORMAT_TIME_SPAN_DAY}"
        absolute >= 60 -> "${absolute / 60} ${StyleManager.FORMAT_TIME_SPAN_HOUR}"
        else -> TimeSpanUtils.getRelativeTimeSpanString(effective)
    }
}
