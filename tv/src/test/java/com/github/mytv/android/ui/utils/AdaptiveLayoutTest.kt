package com.github.mytv.android.ui.utils

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveLayoutTest {
    @Test
    fun layoutModeFollowsWindowShape() {
        assertEquals(LayoutMode.PORTRAIT, resolveLayoutMode(widthDp = 411, heightDp = 891))
        assertEquals(LayoutMode.LANDSCAPE, resolveLayoutMode(widthDp = 891, heightDp = 411))
        assertEquals(LayoutMode.LANDSCAPE, resolveLayoutMode(widthDp = 600, heightDp = 600))
    }

    @Test
    fun landscapeDensityKeepsOldBehaviour() {
        assertEquals(1f, resolveDensityScale(LayoutMode.LANDSCAPE, 960, 0f), 0.0001f)
        assertEquals(1.5f, resolveDensityScale(LayoutMode.LANDSCAPE, 960, 1.5f), 0.0001f)
    }

    @Test
    fun portraitDensityTargets400dpAndIgnoresManualRatio() {
        assertEquals(0.9f, resolveDensityScale(LayoutMode.PORTRAIT, 360, 1.5f), 0.0001f)
        assertEquals(0.85f, resolveDensityScale(LayoutMode.PORTRAIT, 300, 0f), 0.0001f)
        assertEquals(1.3f, resolveDensityScale(LayoutMode.PORTRAIT, 800, 0f), 0.0001f)
    }

    @Test
    fun tvIsAlwaysLandscape() {
        Configs.UiScreenOrientation.entries.forEach { mode ->
            assertEquals(
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                resolveRequestedOrientation(mode, isTvDevice = true, isLargeScreen = false),
            )
        }
    }

    @Test
    fun phoneAndTabletFollowTheSetting() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_FULL_USER,
            resolveRequestedOrientation(Configs.UiScreenOrientation.AUTO, isTvDevice = false, isLargeScreen = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveRequestedOrientation(Configs.UiScreenOrientation.AUTO, isTvDevice = false, isLargeScreen = true),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT,
            resolveRequestedOrientation(Configs.UiScreenOrientation.PORTRAIT, isTvDevice = false, isLargeScreen = true),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveRequestedOrientation(Configs.UiScreenOrientation.LANDSCAPE, isTvDevice = false, isLargeScreen = false),
        )
    }
}
