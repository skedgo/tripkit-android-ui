package com.skedgo.tripkit.ui.timetables

import com.skedgo.tripkit.ui.model.TimetableEntry

/** Search supplied departure metadata, including downstream stops from the API. */
internal fun TimetableEntry.matchesTimetableSearch(query: String): Boolean =
    query.isEmpty() || listOf(serviceNumber, serviceName, serviceDirection, searchString)
        .any { it?.contains(query, ignoreCase = true) == true }
