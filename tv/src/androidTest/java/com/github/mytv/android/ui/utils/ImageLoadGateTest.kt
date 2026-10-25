package com.github.mytv.android.ui.utils

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ImageLoadGateTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nestedScrollKeepsImagesBlockedUntilAllListsStop() {
        val outer = mutableStateOf(true)
        val inner = mutableStateOf(false)
        var admitted = false
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ProvideListScrolling({ outer.value }) {
                ProvideListScrolling({ inner.value }) {
                    val scrolling = LocalListScrolling.current
                    LaunchedEffect(scrolling) { awaitImageLoadGate(scrolling); admitted = true }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { assertFalse(admitted); outer.value = false; inner.value = true }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { assertFalse(admitted); inner.value = false }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(3000) { admitted }
        compose.runOnIdle { assertTrue(admitted) }
    }
}
