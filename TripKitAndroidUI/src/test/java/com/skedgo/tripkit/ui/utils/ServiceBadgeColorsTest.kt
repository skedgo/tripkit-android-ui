package com.skedgo.tripkit.ui.utils

import android.graphics.Color
import com.skedgo.tripkit.routing.ServiceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceBadgeColorsTest {

    private val white = ServiceColor(255, 255, 255)
    private val black = ServiceColor(0, 0, 0)
    private val yellow = ServiceColor(255, 234, 0)
    private val navy = ServiceColor(0, 105, 180)

    @Test fun `the backend's text colour goes on the service colour as it is`() {
        assertEquals(ServiceBadgeColors(Color.WHITE, Color.BLACK), ServiceBadgeColors.of(white, black))
        assertEquals(ServiceBadgeColors(yellow.color, Color.BLACK), ServiceBadgeColors.of(yellow, black))
        assertEquals(ServiceBadgeColors(navy.color, yellow.color), ServiceBadgeColors.of(navy, yellow))
        assertEquals(ServiceBadgeColors(Color.BLACK, yellow.color), ServiceBadgeColors.of(black, yellow))
    }

    @Test fun `without a text colour, light badges keep their backgrounds with black text`() {
        assertEquals(ServiceBadgeColors(Color.WHITE, Color.BLACK), ServiceBadgeColors.of(white, null))
        assertEquals(ServiceBadgeColors(yellow.color, Color.BLACK), ServiceBadgeColors.of(yellow, null))
    }

    @Test fun `without a text colour, dark badges keep their backgrounds with white text`() {
        assertEquals(ServiceBadgeColors(navy.color, Color.WHITE), ServiceBadgeColors.of(navy, null))
        assertEquals(ServiceBadgeColors(Color.BLACK, Color.WHITE), ServiceBadgeColors.of(black, null))
    }

    @Test fun `no badge without a service colour`() {
        assertNull(ServiceBadgeColors.of(null, black))
    }
}
