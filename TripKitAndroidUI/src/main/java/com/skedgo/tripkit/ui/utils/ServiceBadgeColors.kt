package com.skedgo.tripkit.ui.utils

import android.graphics.Color
import androidx.annotation.ColorInt
import com.skedgo.tripkit.routing.ServiceColor

/** For a service number drawn on the service's colour. */
data class ServiceBadgeColors(@ColorInt val background: Int, @ColorInt val text: Int) {
    companion object {
        fun of(serviceColor: ServiceColor?, serviceTextColor: ServiceColor?): ServiceBadgeColors? {
            serviceColor ?: return null
            val background = when (serviceColor.color) {
                Color.BLACK, Color.WHITE -> Color.BLACK
                else -> serviceColor.color
            }
            return ServiceBadgeColors(background, Color.WHITE)
        }
    }
}
