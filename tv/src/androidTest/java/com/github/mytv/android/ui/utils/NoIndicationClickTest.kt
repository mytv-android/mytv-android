package com.github.mytv.android.ui.utils

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NoIndicationClickTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun gesturesUseLatestCallbacksAfterRecomposition() {
        val version = mutableStateOf(0)
        val events = mutableListOf<String>()
        compose.setContent {
            val current = version.value
            Box(Modifier.size(100.dp).testTag("target").clickableNoIndication(
                onClick = { events.add("tap$current") },
                onLongClick = { events.add("long$current") },
                onDoubleClick = { events.add("double$current") },
            ))
        }
        compose.onNodeWithTag("target").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { version.value = 1 }
        compose.onNodeWithTag("target").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithTag("target").performTouchInput { longClick() }
        compose.onNodeWithTag("target").performTouchInput { doubleClick() }
        compose.runOnIdle {
            assertEquals(listOf("tap0", "tap1", "long1", "double1"), events)
        }
    }
}
