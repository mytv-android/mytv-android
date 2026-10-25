package com.github.mytv.android.ui.material

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SimplePopupLifecycleTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun conditionalPopupUpdatesLocalsAndContentThenUnregisters() {
        val localLabel = compositionLocalOf { "host" }
        var show by mutableStateOf(true)
        var label by mutableStateOf("first")
        var localValue by mutableStateOf("child")
        lateinit var registry: PopupRegistry
        compose.setContent {
            PopupHandleableApplication {
                val currentRegistry = LocalPopupState.current
                SideEffect { registry = currentRegistry }
                CompositionLocalProvider(localLabel provides localValue) {
                    if (show) {
                        SimplePopup(visibleProvider = { true }, requestFocus = false) {
                            BasicText("${localLabel.current}:$label")
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("child:first").assertExists()
        compose.runOnIdle {
            assertEquals(1, registry.popups.size)
            label = "second"
            localValue = "updated"
        }
        compose.onNodeWithText("updated:second").assertExists()
        compose.runOnIdle { assertEquals(1, registry.popups.size); show = false }
        compose.onNodeWithText("updated:second").assertDoesNotExist()
        compose.runOnIdle { assertTrue(registry.popups.isEmpty()); show = true }
        compose.onNodeWithText("updated:second").assertExists()
        compose.runOnIdle { assertEquals(1, registry.popups.size) }
    }
}
