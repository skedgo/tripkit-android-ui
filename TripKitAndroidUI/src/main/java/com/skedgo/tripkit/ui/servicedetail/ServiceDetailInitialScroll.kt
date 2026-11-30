package com.skedgo.tripkit.ui.servicedetail

import android.graphics.Rect
import android.view.ViewTreeObserver
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import com.skedgo.tripkit.common.model.stop.ServiceStop

/** A platform code can occur more than once on a looping service. */
internal class ServiceDetailInitialSelection(private val code: String?, private val scheduled: Long) {
    private var completed = false

    fun position(stops: List<ServiceStop?>): Int? {
        if (completed || code.isNullOrEmpty()) return null
        val matches = stops.indices.filter { stops[it]?.code == code }
        return matches.singleOrNull() ?: matches.filter {
            val stop = stops[it] ?: return@filter false
            val time = stop.departureSecs().takeIf { it > 0 } ?: stop.arrivalTime
            scheduled > 0 && time == scheduled
        }.singleOrNull()
    }

    fun didScroll() { completed = true }
}

/** Wait for binding and row layout, then position once for this Fragment view. */
internal class ServiceDetailInitialScroll(
    private val scroll: NestedScrollView,
    private val recycler: RecyclerView,
    private val selection: ServiceDetailInitialSelection,
    private val stops: () -> List<ServiceStop?>
) : ViewTreeObserver.OnPreDrawListener {
    private val originalBottomPadding = scroll.paddingBottom
    private var loggedSelection = false

    init { scroll.viewTreeObserver.addOnPreDrawListener(this) }

    override fun onPreDraw(): Boolean {
        val available = stops()
        val position = selection.position(available)
        if (!loggedSelection && available.isNotEmpty()) {
            android.util.Log.i("TripGoTimetable", "scroll-selection position=$position count=${available.size} " +
                "central=${available.filter { it?.name?.startsWith("Central") == true }.map { "${it?.code}:${it?.departureSecs()}" }}")
            loggedSelection = true
        }
        if (position == null) return true
        val row = recycler.layoutManager?.findViewByPosition(position) ?: return true
        if (recycler.isLayoutRequested || row.height == 0) return true
        val rect = Rect(0, 0, row.width, row.height)
        scroll.offsetDescendantRectToMyCoords(row, rect)
        val content = scroll.getChildAt(0) ?: return true
        // Like iOS, leave room below the last visit so it can reach the top.
        val room = (scroll.height - scroll.paddingTop - originalBottomPadding -
            (content.height - rect.top)).coerceAtLeast(0)
        val padding = originalBottomPadding + room
        if (scroll.paddingBottom != padding) {
            scroll.setPadding(scroll.paddingLeft, scroll.paddingTop, scroll.paddingRight, padding)
            return true
        }
        scroll.scrollTo(0, rect.top)
        android.util.Log.i("TripGoTimetable", "scroll-position index=$position target=${rect.top} actual=${scroll.scrollY} " +
            "viewport=${scroll.height} content=${content.height} recycler=${recycler.height} padding=${scroll.paddingBottom}")
        selection.didScroll()
        clear()
        return true
    }

    fun clear() {
        if (scroll.viewTreeObserver.isAlive) scroll.viewTreeObserver.removeOnPreDrawListener(this)
    }
}
