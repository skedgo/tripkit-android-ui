package com.skedgo.tripkit.ui.servicedetail

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ServiceShareUrlTest {
    @Test fun `ticket example uses the selected stop and service code`() {
        assertEquals(
            "https://tripgo.com/service/AU_NSW_Sydney/20951/ML1730-WD-IN.301126.31.1800",
            createServiceShareUrl("https://tripgo.com", "AU_NSW_Sydney", "20951", "ML1730-WD-IN.301126.31.1800")
        )
    }

    @Test fun `configured white label hosts and path segment boundaries are preserved`() {
        for (host in listOf("catcharide.tripgo.com", "myway.tripgo.com", "www.choosehowyoumove.co.uk")) {
            val url = createServiceShareUrl("https://$host/", "AU_Test Region", "platform/1", "A?B#%")!!
            assertEquals("https://$host/service/AU_Test%20Region/platform%2F1/A%3FB%23%25", url)
            assertEquals(listOf("service", "AU_Test Region", "platform/1", "A?B#%"), Uri.parse(url).pathSegments)
        }
    }

    @Test fun `sharing requires a configured host and all identifiers`() {
        assertNull(createServiceShareUrl("", "region", "platform", "service"))
        assertNull(createServiceShareUrl("ntplanner://", "region", "platform", "service"))
        assertNull(createServiceShareUrl("https://tripgo.com", null, "platform", "service"))
        assertNull(createServiceShareUrl("https://tripgo.com", "region", "", "service"))
        assertNull(createServiceShareUrl("https://tripgo.com", "region", "platform", " "))
    }
}
