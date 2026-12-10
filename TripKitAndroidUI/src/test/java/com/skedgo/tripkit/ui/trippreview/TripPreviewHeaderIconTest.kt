package com.skedgo.tripkit.ui.trippreview

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.skedgo.tripkit.ui.R
import com.skedgo.tripkit.ui.compose.tripDrawableBitmap
import com.skedgo.tripkit.ui.databinding.ItemTripSegmentSummaryBinding
import com.skedgo.tripkit.ui.trippreview.segment.TripSegmentSummaryItemViewModel
import com.skedgo.tripkit.ui.tripresults.ThemeAwareApplyTintStrategy
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TripPreviewHeaderIconTest {
    @Test
    fun `deselecting a header restores its original icon in dark and light themes`() {
        for (qualifier in listOf("night", "notnight")) {
            RuntimeEnvironment.setQualifiers(qualifier)
            val context = RuntimeEnvironment.getApplication()
            val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.BLACK)
            }
            val icon = ThemeAwareApplyTintStrategy(context.resources).apply(
                false, false, null, BitmapDrawable(context.resources, bitmap)
            )
            val sourceColor = if (qualifier == "night") Color.WHITE else Color.BLACK
            val item = TripSegmentSummaryItemViewModel().apply {
                title.value = "Bus"
                subTitle.value = ""
                this.icon.value = icon
                selected.value = true
            }
            val binding = ItemTripSegmentSummaryBinding.inflate(LayoutInflater.from(context)).apply {
                lifecycleOwner = object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry(this).apply {
                        currentState = Lifecycle.State.RESUMED
                    }
                }
                viewModel = item
            }
            binding.executePendingBindings()
            assertThat(binding.ivIcon.drawable.tripDrawableBitmap().getPixel(4, 4))
                .isEqualTo(ContextCompat.getColor(context, R.color.colorPrimary))

            item.selected.value = false
            binding.executePendingBindings()
            assertThat(binding.ivIcon.drawable.tripDrawableBitmap().getPixel(4, 4))
                .isEqualTo(sourceColor)
            assertThat(icon.tripDrawableBitmap().getPixel(4, 4)).isEqualTo(sourceColor)
        }
    }
}
