package com.skedgo.tripkit.ui.core.permissions

import android.Manifest
import android.content.Context
import com.skedgo.TripKit
import com.skedgo.tripkit.TripKitConfigs
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ForegroundLocationPermissionTest {
    private val context = mockk<Context>()
    private val tripKit = mockk<TripKit>()
    private val builder = TripKitConfigs.builder().context(context).key { mockk() }

    @Before
    fun setUp() {
        mockkObject(TripKit.Companion)
        every { TripKit.getInstance() } returns tripKit
    }

    @After
    fun tearDown() {
        unmockkObject(TripKit.Companion)
    }

    @Test
    fun `shared configuration defaults to false`() {
        assertFalse(builder.build().coarseLocationOnly())
    }

    @Test
    fun `coarse only flavor requests approximate location`() {
        every { tripKit.configs() } returns builder.coarseLocationOnly(true).build()

        assertEquals(Manifest.permission.ACCESS_COARSE_LOCATION, context.foregroundLocationPermission())
    }

    @Test
    fun `default flavor continues to request precise location`() {
        every { tripKit.configs() } returns builder.build()

        assertEquals(Manifest.permission.ACCESS_FINE_LOCATION, context.foregroundLocationPermission())
    }

    @Test
    fun `approximate grant satisfies only the coarse only permission check`() {
        val granted = setOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        every { tripKit.configs() } returns builder.build()

        assertFalse(context.foregroundLocationPermission() in granted)

        every { tripKit.configs() } returns builder.coarseLocationOnly(true).build()

        assertTrue(context.foregroundLocationPermission() in granted)
        assertFalse(context.foregroundLocationPermission() in emptySet<String>())
    }
}
