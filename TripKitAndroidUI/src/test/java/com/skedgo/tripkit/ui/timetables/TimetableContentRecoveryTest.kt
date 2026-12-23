package com.skedgo.tripkit.ui.timetables

import android.content.Context
import android.view.View
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import com.skedgo.tripkit.ui.views.MultiStateView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableContentRecoveryTest {
    @Test fun `clearing unmatched search restores visible selectable departures`() =
        assertRecovery(MultiStateView.ViewState.EMPTY)

    @Test fun `successful departures restore content after an error`() =
        assertRecovery(MultiStateView.ViewState.ERROR)

    private fun assertRecovery(previous: MultiStateView.ViewState) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = MultiStateView(context)
        var selected: String? = null
        val departures = Button(context).apply {
            text = "Randwick"
            setOnClickListener { selected = text.toString() }
        }
        val placeholder = View(context)
        container.setViewForState(departures, MultiStateView.ViewState.CONTENT)
        container.setViewForState(placeholder, previous, true)
        assertEquals(View.GONE, departures.visibility)

        TimetableFragment().applyTimetableState(container, MultiStateView.ViewState.CONTENT)

        assertEquals(View.VISIBLE, departures.visibility)
        assertEquals(View.GONE, placeholder.visibility)
        departures.performClick()
        assertEquals("Randwick", selected)
    }
}
