package com.github.mytv.android.ui.screen.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import com.github.mytv.core.designsystem.qrcode.MaterialShapeQr
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 26)
class MaterialShapeQrThemeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun changingSchemeUpdatesVisibleQrWithoutClearingEncodedContent() {
        val color = mutableStateOf(Color.Red)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialShapeQr(
                modifier = Modifier.size(240.dp).testTag("qr"),
                content = "batch2-theme-regression",
                colorScheme = lightColorScheme(
                    primary = color.value, secondary = color.value, tertiary = color.value,
                ),
            )
        }
        // QR encoding runs on a worker and entry timing uses wall time; don't rely on test-clock idle.
        fun coloredPixels(expected: Color): Int {
            val pixels = compose.onNodeWithTag("qr").captureToImage().toPixelMap()
            var matches = 0
            for (y in pixels.height / 4 until pixels.height * 3 / 4) {
                for (x in pixels.width / 4 until pixels.width * 3 / 4) {
                    val pixel = pixels[x, y]
                    if (kotlin.math.abs(pixel.red - expected.red) < 0.03f &&
                        kotlin.math.abs(pixel.blue - expected.blue) < 0.03f &&
                        pixel.green < 0.03f && pixel.alpha > 0.99f
                    ) matches++
                }
            }
            return matches
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.mainClock.advanceTimeByFrame()
            coloredPixels(Color.Red) > 100
        }
        compose.runOnIdle { color.value = Color.Blue }
        compose.mainClock.advanceTimeBy(32)
        assertTrue(coloredPixels(Color.Blue) > 100)
    }
}
