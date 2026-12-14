package com.skedgo.tripkit.ui.servicedetail

import com.skedgo.tripkit.common.model.stop.ServiceStop
import org.junit.Assert.*
import org.junit.Test

class ServiceDetailInitialScrollTest {
    private fun stop(code: String, time: Long = 100) = ServiceStop().apply {
        this.code = code
        setDepartureSecs(time)
    }
    private val stops get() = listOf(stop("first"), stop("middle"), stop("last"))

    @Test fun `middle stop is selected without dropping preceding stops`() {
        val rows = stops
        assertEquals(1, ServiceDetailInitialSelection("middle", 100).position(rows))
        assertEquals(3, rows.size)
    }
    @Test fun `first and last stop are valid targets`() {
        assertEquals(0, ServiceDetailInitialSelection("first", 100).position(stops))
        assertEquals(2, ServiceDetailInitialSelection("last", 100).position(stops))
    }
    @Test fun `repeated stop uses original scheduled departure`() {
        val rows = listOf(stop("loop", 100), stop("other", 200), stop("loop", 300))
        assertEquals(2, ServiceDetailInitialSelection("loop", 300).position(rows))
    }
    @Test fun `repeated stop uses original departure to select the later visit`() {
        assertEquals(2, ServiceDetailInitialSelection("loop", 300).position(
            listOf(stop("loop", 100), stop("other", 200), stop("loop", 300))))
    }
    @Test fun `first and last stop are both positionable`() {
        assertEquals(0, ServiceDetailInitialSelection("first", 100).position(stops))
        assertEquals(2, ServiceDetailInitialSelection("last", 100).position(stops))
    }
    @Test fun `ambiguous repeated stop does not guess`() {
        assertNull(ServiceDetailInitialSelection("loop", 999).position(listOf(stop("loop", 100), stop("loop", 300))))
    }
    @Test fun `empty rows can resolve later when response arrives`() {
        val selection = ServiceDetailInitialSelection("middle", 100)
        assertNull(selection.position(emptyList()))
        assertEquals(1, selection.position(stops))
    }
    @Test fun `missing and unmatched stops do not move the list`() {
        assertNull(ServiceDetailInitialSelection(null, 100).position(stops))
        assertNull(ServiceDetailInitialSelection("absent", 100).position(stops))
    }
    @Test fun `only completed scroll consumes selection and realtime cannot reset manual position`() {
        val selection = ServiceDetailInitialSelection("middle", 100)
        assertEquals(1, selection.position(stops))
        assertEquals(1, selection.position(stops)) // still waiting for layout
        selection.didScroll()
        assertNull(selection.position(stops))
        assertNull(selection.position(stops.map { it.apply { setDepartureSecs(200) } }))
    }
    @Test fun `single platform match tolerates unavailable scheduled departure`() {
        assertEquals(1, ServiceDetailInitialSelection("middle", 0).position(stops))
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [33])
class ServiceDetailInitialScrollLayoutTest {
    private val context get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun `laid out nested list scrolls to middle and does not reset manual scroll`() {
        verifyPosition(4)
    }
    @Test fun `last row gets enough bottom room to reach top`() {
        verifyPosition(9, viewport = 700)
    }
    @Test fun `attached view receives delayed response and scrolls to stop eighteen`() {
        verifyPosition(18, 24)
    }
    private fun verifyPosition(selected: Int, count: Int = 10, viewport: Int = 300) {
        val scroll = androidx.core.widget.NestedScrollView(context)
        val content = android.widget.LinearLayout(context).apply { orientation = 1 }
        val header = android.view.View(context)
        content.addView(header, android.widget.LinearLayout.LayoutParams(-1, 60))
        val recycler = androidx.recyclerview.widget.RecyclerView(context)
        recycler.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
        recycler.isNestedScrollingEnabled = false
        recycler.isFocusableInTouchMode = true
        recycler.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            override fun getItemCount() = count
            override fun onCreateViewHolder(parent: android.view.ViewGroup, type: Int) =
                object : androidx.recyclerview.widget.RecyclerView.ViewHolder(android.view.View(context).apply {
                    layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, 100)
                }) {}
            override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) = Unit
        }
        content.addView(recycler, android.widget.LinearLayout.LayoutParams(-1, -2))
        scroll.addView(content, android.view.ViewGroup.LayoutParams(-1, -2))
        val stops = (0 until count).map { index -> ServiceStop().apply { code = "$index"; setDepartureSecs(100) } }
        var available: List<ServiceStop> = emptyList()
        val controller = ServiceDetailInitialScroll(scroll, recycler, ServiceDetailInitialSelection("$selected", 100)) { available }
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(scroll)
        fun layout() {
            scroll.measure(android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(viewport, android.view.View.MeasureSpec.EXACTLY))
            scroll.layout(0, 0, 400, viewport)
        }
        layout()
        scroll.viewTreeObserver.dispatchOnPreDraw()
        assertEquals(0, scroll.scrollY)
        available = stops
        repeat(3) { layout(); scroll.viewTreeObserver.dispatchOnPreDraw() }
        assertEquals(60 + selected * 100, scroll.scrollY)
        assertEquals("Bottom room must not clip the scroll viewport", 0, scroll.paddingBottom)
        scroll.scrollTo(0, recycler.bottom)
        assertTrue("The final stop is reachable", recycler.bottom - scroll.scrollY <= scroll.height)
        scroll.scrollTo(0, 10)
        repeat(3) { layout(); scroll.viewTreeObserver.dispatchOnPreDraw() }
        assertEquals(10, scroll.scrollY)
        controller.clear()
    }
}
