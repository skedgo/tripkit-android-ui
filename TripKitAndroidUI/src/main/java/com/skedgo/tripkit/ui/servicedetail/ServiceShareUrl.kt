package com.skedgo.tripkit.ui.servicedetail

import android.net.Uri

internal fun createServiceShareUrl(
    host: String,
    region: String?,
    stopId: String?,
    serviceId: String?
): String? {
    if (region.isNullOrBlank() || stopId.isNullOrBlank() || serviceId.isNullOrBlank()) return null
    val base = Uri.parse(host.trim().trimEnd('/'))
    if (base.scheme != "https" || base.host.isNullOrBlank() ||
        !base.path.isNullOrEmpty() || base.query != null || base.fragment != null
    ) return null

    return base.buildUpon()
        .appendPath("service")
        .appendPath(region)
        .appendPath(stopId)
        .appendPath(serviceId)
        .build()
        .toString()
}
