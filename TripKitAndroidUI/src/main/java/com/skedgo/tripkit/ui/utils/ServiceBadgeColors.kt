package com.skedgo.tripkit.ui.utils

import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import com.skedgo.tripkit.routing.ServiceColor

/** For a service number drawn on the service's colour. */
data class ServiceBadgeColors(@ColorInt val background: Int, @ColorInt val text: Int) {
    companion object {
        /** Uses the backend's text colour when present, with a contrasting foreground as fallback. */
        fun of(serviceColor: ServiceColor?, serviceTextColor: ServiceColor?): ServiceBadgeColors? {
            val background = serviceColor?.color ?: return null
            val text = serviceTextColor?.color ?: if (ColorUtils.calculateContrast(Color.WHITE, background) >= 4.5) {
                Color.WHITE
            } else {
                Color.BLACK
            }
            return ServiceBadgeColors(background, text)
        }
    }
}
