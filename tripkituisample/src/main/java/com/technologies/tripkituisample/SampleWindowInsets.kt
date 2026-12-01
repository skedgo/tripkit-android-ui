package com.technologies.tripkituisample

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach

/** Keep sample controls outside system bars when the host targets Android 15/16. */
internal fun AppCompatActivity.applySampleWindowInsets() {
    val content = findViewById<View>(android.R.id.content)
    val left = content.paddingLeft
    val top = content.paddingTop
    val right = content.paddingRight
    val bottom = content.paddingBottom
    val night = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !night
        isAppearanceLightNavigationBars = !night
    }
    val chrome = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    val ownedTypes = chrome or WindowInsetsCompat.Type.ime()
    ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
        val safeArea = insets.getInsets(ownedTypes)
        view.setPadding(
            left + safeArea.left, top + safeArea.top,
            right + safeArea.right, bottom + safeArea.bottom
        )
        WindowInsetsCompat.Builder(insets)
            .setInsets(ownedTypes, Insets.NONE)
            .setInsetsIgnoringVisibility(chrome, Insets.NONE)
            .build()
    }
    content.doOnAttach { ViewCompat.requestApplyInsets(it) }
}
