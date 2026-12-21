package com.skedgo.tripkit.ui.map

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.skedgo.tripkit.routing.ServiceColor
import com.skedgo.tripkit.ui.utils.ServiceBadgeColors
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VehicleMarkerIconCreatorTest {

    @Test fun `marker keeps backend badge colours on a black service background`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val creator = VehicleMarkerIconCreator(context.resources)
        val badge = ServiceBadgeColors.of(ServiceColor(0, 0, 0), ServiceColor(255, 234, 0))

        assertEquals(ServiceBadgeColors(Color.BLACK, Color.rgb(255, 234, 0)), creator.markerColors(badge))
    }
}
