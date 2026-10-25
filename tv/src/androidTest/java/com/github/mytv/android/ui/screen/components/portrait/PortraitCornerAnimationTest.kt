package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 26)
class PortraitCornerAnimationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun animatedClipAndBorderReachTheOriginalRoundedShape() {
        val radius = mutableStateOf(8.dp)
        compose.setContent {
            Row {
                PortraitPressable(
                    modifier = Modifier.size(100.dp).testTag("animated"),
                    corners = Corners.all(radius.value),
                    color = Color.Blue,
                    contentColor = Color.White,
                    border = BorderStroke(2.dp, Color.Red),
                    onClick = {},
                ) {}
                val shape = RoundedCornerShape(radius.value)
                Box(Modifier.size(100.dp).testTag("reference")
                    .clip(shape).background(Color.Blue).border(2.dp, Color.Red, shape))
            }
        }
        compose.runOnIdle { radius.value = 24.dp }
        compose.mainClock.advanceTimeBy(2000)
        compose.waitForIdle()
        val actual = compose.onNodeWithTag("animated").captureToImage().toPixelMap()
        val expected = compose.onNodeWithTag("reference").captureToImage().toPixelMap()
        for (x in listOf(1, actual.width / 8, actual.width / 2)) {
            for (y in listOf(1, actual.height / 8, actual.height / 2)) {
                val a = actual[x, y]
                val e = expected[x, y]
                assertEquals(e.red, a.red, 0.02f)
                assertEquals(e.green, a.green, 0.02f)
                assertEquals(e.blue, a.blue, 0.02f)
                assertEquals(e.alpha, a.alpha, 0.02f)
            }
        }
    }
}
