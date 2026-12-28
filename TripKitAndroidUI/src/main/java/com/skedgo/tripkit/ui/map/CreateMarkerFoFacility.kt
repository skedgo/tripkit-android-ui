package com.skedgo.tripkit.ui.map

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import com.skedgo.tripkit.data.database.locations.facility.FacilityLocationEntity
import com.skedgo.tripkit.data.database.locations.facility.FacilityType
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.TripGoStyleKit
import io.reactivex.Single

object CreateMarkerFoFacility {
    @Volatile
    private var facilityIconProvider: ((String?) -> Int?)? = null

    /**
     * Registers an optional white-label resolver mapping a facility type string
     * (for example `"MyWay-Retail-Agent"` or `"Kiss-and-Ride"`) to a drawable resource ID.
     * Returning `null` falls back to the default generic facility icon.
     */
    @JvmStatic
    fun setFacilityIconProvider(provider: ((String?) -> Int?)?) {
        facilityIconProvider = provider
    }

    @DrawableRes
    internal fun resolveIconRes(facilityType: String?): Int {
        if (facilityType == FacilityType.WATER_FOUNTAIN.type) {
            return R.drawable.ic_water_fountain
        }
        return facilityIconProvider?.invoke(facilityType) ?: R.drawable.ic_facility
    }

    fun execute(
        resources: Resources,
        facilityLocation: FacilityLocationEntity
    ): Single<MarkerOptions> {
        val iconSize = resources.getDimensionPixelSize(R.dimen.map_icon_size)
        val bitmap = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        var color = Color.GRAY

        val paint = Paint()
        paint.color = color
        paint.style = Paint.Style.FILL
        val fillCenter = (iconSize * 1.0f / 2)
        canvas.drawCircle(fillCenter, fillCenter, fillCenter, paint)

        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.getDimensionPixelSize(R.dimen.map_icon_stroke).toFloat()
        val strokeCenter = (iconSize * 0.95f / 2)
        canvas.drawCircle(fillCenter, fillCenter, strokeCenter, paint)

        val contentPadding = resources.getDimensionPixelSize(R.dimen.map_icon_padding).toFloat()
        TripGoStyleKit.drawIconcarshare(
            canvas, RectF(
                contentPadding, contentPadding,
                iconSize - contentPadding, iconSize - contentPadding
            ), TripGoStyleKit.ResizingBehavior.AspectFit
        )

        return MarkerOptions()
            .title(facilityLocation.name)
            .position(LatLng(facilityLocation.lat, facilityLocation.lng))
            .draggable(false)
            .icon(
                MarkerIconManager.getMarkerBitmap(
                    resolveIconRes(facilityLocation.facilityType),
                    iconSize
                )
            )
            .let { Single.just(it) }
    }


}