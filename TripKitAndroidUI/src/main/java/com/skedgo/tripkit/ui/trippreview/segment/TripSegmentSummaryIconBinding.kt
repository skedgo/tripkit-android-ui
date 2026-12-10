package com.skedgo.tripkit.ui.trippreview.segment

import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.widget.ImageView
import androidx.annotation.ColorInt
import androidx.databinding.BindingAdapter
import com.skedgo.tripkit.ui.utils.tint

@BindingAdapter("segmentSummaryIcon", "segmentSummaryIconSelectionColor")
fun bindSegmentSummaryIcon(view: ImageView, icon: Drawable?, @ColorInt selectionColor: Int) {
    val selectedIcon = if (selectionColor != 0) {
        // Keep the original theme or service tint on the unselected icon.
        icon?.constantState?.newDrawable(view.resources)?.mutate()?.apply {
            if (this is LayerDrawable) {
                // The summary icon puts alert artwork above the transport drawable.
                getDrawable(0).tint(selectionColor)
            } else {
                tint(selectionColor)
            }
        }
    } else {
        null
    }
    view.setImageDrawable(selectedIcon ?: icon)
}
