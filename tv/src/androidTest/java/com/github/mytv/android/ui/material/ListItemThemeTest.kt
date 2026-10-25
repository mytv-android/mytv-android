package com.github.mytv.android.ui.material

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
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
class ListItemThemeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun changedColorsApplyWithoutChangingSelectionOrFocus() {
        val background = mutableStateOf(Color.Red)
        val foreground = mutableStateOf(Color.White)
        var observed = Color.Unspecified
        compose.setContent {
            Box(Modifier.size(240.dp, 80.dp)) {
                ListItem(
                    selected = false,
                    modifier = Modifier.testTag("row"),
                    color = background.value,
                    contentColor = foreground.value,
                    shape = RectangleShape,
                    headlineContent = {
                        val color = LocalContentColor.current
                        SideEffect { observed = color }
                    },
                )
            }
        }
        compose.runOnIdle {
            assertEquals(Color.White, observed)
            background.value = Color.Blue
            foreground.value = Color.Yellow
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(Color.Yellow, observed) }
        val actual = compose.onNodeWithTag("row").captureToImage().toPixelMap()[1, 1]
        assertEquals(Color.Blue.red, actual.red, 0.01f)
        assertEquals(Color.Blue.green, actual.green, 0.01f)
        assertEquals(Color.Blue.blue, actual.blue, 0.01f)
    }
}
