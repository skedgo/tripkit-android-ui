package com.skedgo.tripkit.ui.tripresults

import android.content.Context
import com.skedgo.TripKit
import com.skedgo.tripkit.TripKitConfigs
import com.skedgo.tripkit.common.model.TransportMode
import com.skedgo.tripkit.ui.routing.SimpleTransportModeFilter
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class TripResultListViewTransportModeFilterTest {

    private val viewFilter = TestTransportViewFilter()
    private val filter = TripResultListViewTransportModeFilter(
        SimpleTransportModeFilter(),
        viewFilter
    )

    @Test
    fun `car deselected and park ride deselected requests neither car nor a group`() {
        assertThat(filter.useTransportMode(TransportMode.ID_CAR)).isFalse()
        assertThat(filter.getModeRequestGroups()).isEmpty()
    }

    @Test
    fun `car deselected and park ride selected requests only the park ride group`() {
        viewFilter.setSelected(InjectedTransportModes.ID_PARK_RIDE, true)

        assertThat(filter.useTransportMode(TransportMode.ID_CAR)).isFalse()
        assertThat(filter.getModeRequestGroups().map { it.toSet() })
            .containsExactly(
                setOf(TransportMode.ID_CAR, TransportMode.ID_PUBLIC_TRANSPORT)
            )
        assertThat(viewFilter.isSelected(TransportMode.ID_CAR)).isFalse()
    }

    @Test
    fun `car selected and park ride deselected keeps normal car behavior`() {
        viewFilter.setSelected(TransportMode.ID_CAR, true)

        assertThat(filter.useTransportMode(TransportMode.ID_CAR)).isTrue()
        assertThat(filter.getModeRequestGroups()).isEmpty()
    }

    @Test
    fun `car and park ride selected keep normal car and park ride group`() {
        viewFilter.setSelected(TransportMode.ID_CAR, true)
        viewFilter.setSelected(InjectedTransportModes.ID_PARK_RIDE, true)

        assertThat(filter.useTransportMode(TransportMode.ID_CAR)).isTrue()
        assertThat(filter.getModeRequestGroups().map { it.toSet() })
            .containsExactly(
                setOf(TransportMode.ID_CAR, TransportMode.ID_PUBLIC_TRANSPORT)
            )
    }

    @Test
    fun `park ride custom identifier is never a normal backend mode`() {
        viewFilter.setSelected(InjectedTransportModes.ID_PARK_RIDE, true)

        assertThat(filter.useTransportMode(InjectedTransportModes.ID_PARK_RIDE)).isFalse()
    }

    @Test
    fun `deselecting park ride does not reselect car or retain its request group`() {
        viewFilter.setSelected(InjectedTransportModes.ID_PARK_RIDE, true)
        viewFilter.setSelected(InjectedTransportModes.ID_PARK_RIDE, false)

        assertThat(viewFilter.isSelected(TransportMode.ID_CAR)).isFalse()
        assertThat(filter.useTransportMode(TransportMode.ID_CAR)).isFalse()
        assertThat(filter.getModeRequestGroups()).isEmpty()
    }

    @Test
    fun `hidden park ride ignores previously saved selection and preserves other modes`() {
        val tripKit = mockk<TripKit>()
        val configs = TripKitConfigs.builder()
            .context(mockk<Context>())
            .key { mockk() }
            .hideParkAndRide(true)
            .build()

        mockkObject(TripKit.Companion)
        try {
            every { TripKit.getInstance() } returns tripKit
            every { tripKit.configs() } returns configs

            viewFilter.setSelected(InjectedTransportModes.ID_PARK_RIDE, true)
            viewFilter.setSelected(TransportMode.ID_PUBLIC_TRANSPORT, true)
            viewFilter.setSelected(TransportMode.ID_WALK, true)

            assertThat(filter.getModeRequestGroups()).isEmpty()
            assertThat(filter.useTransportMode(InjectedTransportModes.ID_PARK_RIDE)).isFalse()
            assertThat(filter.useTransportMode(TransportMode.ID_CAR)).isFalse()
            assertThat(filter.useTransportMode(TransportMode.ID_PUBLIC_TRANSPORT)).isTrue()
            assertThat(filter.useTransportMode(TransportMode.ID_WALK)).isTrue()
        } finally {
            unmockkObject(TripKit.Companion)
        }
    }

    private class TestTransportViewFilter : TripResultTransportViewFilter {
        private val selectedModes = mutableSetOf<String>()
        private val minimizedModes = mutableSetOf<String>()

        override fun isSelected(mode: String): Boolean = mode in selectedModes

        override fun isMinimized(mode: String): Boolean = mode in minimizedModes

        override fun setSelected(mode: String, selected: Boolean) {
            if (selected) {
                selectedModes.add(mode)
            } else {
                selectedModes.remove(mode)
            }
        }

        override fun setMinimized(mode: String, minimized: Boolean) {
            if (minimized) {
                minimizedModes.add(mode)
            } else {
                minimizedModes.remove(mode)
            }
        }
    }
}
