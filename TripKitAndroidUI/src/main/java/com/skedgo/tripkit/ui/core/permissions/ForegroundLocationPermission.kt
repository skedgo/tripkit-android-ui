package com.skedgo.tripkit.ui.core.permissions

import android.Manifest
import android.content.Context
import com.skedgo.TripKit

fun Context.foregroundLocationPermission(): String =
    if (TripKit.getInstance().configs().coarseLocationOnly()) {
        Manifest.permission.ACCESS_COARSE_LOCATION
    } else {
        Manifest.permission.ACCESS_FINE_LOCATION
    }
