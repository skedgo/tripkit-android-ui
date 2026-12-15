package com.skedgo.tripkit.ui.utils

import android.graphics.Color
import androidx.annotation.ColorInt
import com.skedgo.tripkit.routing.ServiceColor

/** For a service number drawn on the service's colour. */
data class ServiceBadgeColors(@ColorInt val background: Int, @ColorInt val text: Int) {
    companion object {
        /** The backend picks a text colour that reads on the service colour. Without one, the number is white. */
        fun of(serviceColor: ServiceColor?, serviceTextColor: ServiceColor?): ServiceBadgeColors? {
            serviceColor ?: return null
            if (serviceTextColor != null) {
                return ServiceBadgeColors(serviceColor.color, serviceTextColor.color)
            }
            val background = if (serviceColor.color == Color.WHITE) Color.BLACK else serviceColor.color
            return ServiceBadgeColors(background, Color.WHITE)
        }
    }
}
