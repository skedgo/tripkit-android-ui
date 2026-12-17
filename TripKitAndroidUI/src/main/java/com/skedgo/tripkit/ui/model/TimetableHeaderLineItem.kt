package com.skedgo.tripkit.ui.model

import android.graphics.Color

data class TimetableHeaderLineItem(
    var serviceNumber: String,
    var serviceColor: Int,
    var serviceTextColor: Int = Color.WHITE
)
