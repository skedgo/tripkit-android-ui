package com.skedgo.tripkit.ui.tripresults

import android.content.Context
import com.skedgo.TripKit
import com.skedgo.tripkit.TripKitConfigs
import com.skedgo.tripkit.common.model.TransportMode
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

class InjectedTransportModesTest {

    private val context = mockk<Context>()
    private val tripKit = mockk<TripKit>()
    private val configBuilder = TripKitConfigs.builder().context(context).key { mockk() }

    private val backendModes = listOf(
        TransportMode(id = TransportMode.ID_PUBLIC_TRANSPORT, title = "Public Transport"),
        TransportMode(id = TransportMode.ID_WALK, title = "Walk"),
        TransportMode(id = TransportMode.ID_CAR, title = "Car")
    )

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
    fun `shared configuration defaults hideParkAndRide to false`() {
        assertThat(configBuilder.build().hideParkAndRide()).isFalse()
    }

    @Test
    fun `default config includes Park and Ride in merged modes and routing groups`() {
        every { tripKit.configs() } returns configBuilder.build()

        val merged = InjectedTransportModes.mergeWithInjectedModes(backendModes)
        assertThat(merged.map { it.id }).containsExactly(
            TransportMode.ID_PUBLIC_TRANSPORT,
            TransportMode.ID_WALK,
            TransportMode.ID_CAR,
            InjectedTransportModes.ID_PARK_RIDE
        )

        val groups = InjectedTransportModes.getSelectedModeRequestGroups { modeId ->
            modeId == InjectedTransportModes.ID_PARK_RIDE
        }
        assertThat(groups.map { it.toSet() }).containsExactly(
            setOf(TransportMode.ID_PUBLIC_TRANSPORT, TransportMode.ID_CAR)
        )
    }

    @Test
    fun `hideParkAndRide omits Park and Ride from merged modes and keeps backend modes`() {
        every { tripKit.configs() } returns configBuilder.hideParkAndRide(true).build()

        val merged = InjectedTransportModes.mergeWithInjectedModes(backendModes)
        assertThat(merged.map { it.id }).containsExactly(
            TransportMode.ID_PUBLIC_TRANSPORT,
            TransportMode.ID_WALK,
            TransportMode.ID_CAR
        )
        assertThat(InjectedTransportModes.findById(InjectedTransportModes.ID_PARK_RIDE)).isNotNull()
    }

    @Test
    fun `hideParkAndRide suppresses previously saved Park and Ride selection from routing groups`() {
        every { tripKit.configs() } returns configBuilder.hideParkAndRide(true).build()

        val groups = InjectedTransportModes.getSelectedModeRequestGroups { modeId ->
            modeId == InjectedTransportModes.ID_PARK_RIDE
        }
        assertThat(groups).isEmpty()
    }
}
