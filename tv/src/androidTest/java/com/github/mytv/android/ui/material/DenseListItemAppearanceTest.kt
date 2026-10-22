package com.github.mytv.android.ui.material

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 26)
class DenseListItemAppearanceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun visualStatePriorityAndThemeUpdatesArePreserved() {
        var selected by mutableStateOf(false)
        var focused by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        var restBackground by mutableStateOf(Color.Red)
        var content by mutableStateOf(Color.White)
        var observedContent = Color.Unspecified
        compose.setContent {
            Box(Modifier.size(240.dp, 80.dp)) {
                DenseListItem(
                    selected = selected,
                    isFocused = focused,
                    enabled = enabled,
                    modifier = Modifier.testTag("row"),
                    color = restBackground,
                    focusedContainerColor = Color.Green,
                    selectedContainerColor = Color.Blue,
                    contentColor = content,
                    focusedContentColor = Color.Black,
                    selectedContentColor = Color.Yellow,
                    shape = RectangleShape,
                    selectedShape = RectangleShape,
                    focusedShape = RectangleShape,
                    headlineContent = {
                        val color = LocalContentColor.current
                        SideEffect { observedContent = color }
                    },
                )
            }
        }
        assertAppearance(Color.Red, Color.White) { observedContent }
        compose.runOnIdle { selected = true }
        assertAppearance(Color.Blue, Color.Yellow) { observedContent }
        compose.runOnIdle { focused = true }
        assertAppearance(Color.Green, Color.Black) { observedContent }
        compose.runOnIdle { enabled = false }
        compose.runOnIdle { assertEquals(Color.White.copy(alpha = 0.8f), observedContent) }
        compose.runOnIdle {
            enabled = true
            selected = false
            focused = false
            restBackground = Color.Cyan
            content = Color.Magenta
        }
        assertAppearance(Color.Cyan, Color.Magenta) { observedContent }
        compose.runOnIdle {
            // 配色参数改变但焦点/选中/启用状态不变时，也必须采用最新配色。
            restBackground = Color.Red
            content = Color.White
        }
        assertAppearance(Color.Red, Color.White) { observedContent }
    }

    private fun assertAppearance(background: Color, content: Color, observed: () -> Color) {
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(content, observed()) }
        val pixels = compose.onNodeWithTag("row").captureToImage().toPixelMap()
        val actual = pixels[1, pixels.height / 2]
        assertEquals(background.red, actual.red, 0.01f)
        assertEquals(background.green, actual.green, 0.01f)
        assertEquals(background.blue, actual.blue, 0.01f)
        assertEquals(background.alpha, actual.alpha, 0.01f)
    }
}
