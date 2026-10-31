package com.github.mytv.android.ui.utils

import android.content.pm.ActivityInfo
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(1f, resolveDensityScale(LayoutMode.LANDSCAPE, 960, 0f, isTv = false, split = PaneSplit.NONE), 0.0001f)
        assertEquals(1.5f, resolveDensityScale(LayoutMode.LANDSCAPE, 960, 1.5f, isTv = false, split = PaneSplit.NONE), 0.0001f)
        assertEquals(1f, resolveDensityScale(LayoutMode.LANDSCAPE, 960, 0f, isTv = true, split = PaneSplit.NONE), 0.0001f)
    }

    @Test
    fun portraitDensityTargets400dpAndIgnoresManualRatio() {
        assertEquals(0.9f, resolveDensityScale(LayoutMode.PORTRAIT, 360, 1.5f, isTv = false, split = PaneSplit.NONE), 0.0001f)
        assertEquals(0.85f, resolveDensityScale(LayoutMode.PORTRAIT, 300, 0f, isTv = false, split = PaneSplit.NONE), 0.0001f)
        assertEquals(1.3f, resolveDensityScale(LayoutMode.PORTRAIT, 520, 0f, isTv = false, split = PaneSplit.NONE), 0.0001f)
    }

    @Test
    fun portraitDensityDoesNotEnlargeOnLargeScreens() {
        // 非电视：宽 ≥ 600dp 或分栏时固定 1.0
        assertEquals(1f, resolveDensityScale(LayoutMode.PORTRAIT, 800, 0f, isTv = false, split = PaneSplit.NONE), 0.0001f)
        assertEquals(1f, resolveDensityScale(LayoutMode.PORTRAIT, 600, 0f, isTv = false, split = PaneSplit.NONE), 0.0001f)
        assertEquals(1f, resolveDensityScale(LayoutMode.PORTRAIT, 1280, 0f, isTv = false, split = PaneSplit.SIDE_BY_SIDE), 0.0001f)
        assertEquals(1f, resolveDensityScale(LayoutMode.PORTRAIT, 412, 0f, isTv = false, split = PaneSplit.TOP_BOTTOM), 0.0001f)
        // 电视保持旧公式
        assertEquals(1.3f, resolveDensityScale(LayoutMode.PORTRAIT, 800, 0f, isTv = true, split = PaneSplit.NONE), 0.0001f)
    }

    @Test
    fun tvIsAlwaysLandscape() {
        Configs.UiScreenOrientation.entries.forEach { mode ->
            assertEquals(
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                resolveRequestedOrientation(mode, isTvDevice = true),
            )
        }
    }

    @Test
    fun phoneAndTabletFollowTheSetting() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_FULL_USER,
            resolveRequestedOrientation(Configs.UiScreenOrientation.AUTO, isTvDevice = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT,
            resolveRequestedOrientation(Configs.UiScreenOrientation.PORTRAIT, isTvDevice = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveRequestedOrientation(Configs.UiScreenOrientation.LANDSCAPE, isTvDevice = false),
        )
    }

    @Test
    fun paneSplitRulesInOrder() {
        val auto = Configs.UiScreenOrientation.AUTO
        // 电视、「横屏」设置一律单栏，折痕和宽度都不看
        assertEquals(PaneSplit.NONE, resolvePaneSplit(true, auto, 1280, 800, SeparatingFold.VERTICAL))
        assertEquals(
            PaneSplit.NONE,
            resolvePaneSplit(false, Configs.UiScreenOrientation.LANDSCAPE, 1280, 800, SeparatingFold.HORIZONTAL),
        )
        // 有分隔的折痕优先于宽度
        assertEquals(PaneSplit.TOP_BOTTOM, resolvePaneSplit(false, auto, 412, 915, SeparatingFold.HORIZONTAL))
        assertEquals(PaneSplit.TOP_BOTTOM, resolvePaneSplit(false, auto, 1280, 800, SeparatingFold.HORIZONTAL))
        assertEquals(PaneSplit.SIDE_BY_SIDE, resolvePaneSplit(false, auto, 673, 841, SeparatingFold.VERTICAL))
        assertEquals(
            PaneSplit.SIDE_BY_SIDE,
            resolvePaneSplit(false, Configs.UiScreenOrientation.PORTRAIT, 1108, 720, SeparatingFold.VERTICAL),
        )
        // 宽 ≥ 840dp 且高 ≥ 480dp 双栏
        assertEquals(PaneSplit.SIDE_BY_SIDE, resolvePaneSplit(false, auto, 1280, 800, SeparatingFold.NONE))
        assertEquals(PaneSplit.SIDE_BY_SIDE, resolvePaneSplit(false, auto, 840, 480, SeparatingFold.NONE))
        // 横持大手机、平板竖持、窄窗口保持单栏
        assertEquals(PaneSplit.NONE, resolvePaneSplit(false, auto, 915, 412, SeparatingFold.NONE))
        assertEquals(PaneSplit.NONE, resolvePaneSplit(false, auto, 800, 1280, SeparatingFold.NONE))
        assertEquals(PaneSplit.NONE, resolvePaneSplit(false, auto, 839, 600, SeparatingFold.NONE))
    }

    @Test
    fun sideBySideWithoutHingeFixesOnePane() {
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 880, 800), second = IntRect(880, 0, 1280, 800)),
            computePaneBounds(PaneSplit.SIDE_BY_SIDE, 1280, 800, null, FixedPane.END, 400),
        )
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 400, 800), second = IntRect(400, 0, 1280, 800)),
            computePaneBounds(PaneSplit.SIDE_BY_SIDE, 1280, 800, null, FixedPane.START, 400),
        )
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 640, 800), second = IntRect(640, 0, 1280, 800)),
            computePaneBounds(PaneSplit.SIDE_BY_SIDE, 1280, 800, null, FixedPane.NONE, 400),
        )
    }

    @Test
    fun sideBySideSplitsAtHingeAndLeavesItEmpty() {
        // 双屏：540 + 28 + 540，遮挡区域不属于任何一栏
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 540, 720), second = IntRect(568, 0, 1108, 720)),
            computePaneBounds(PaneSplit.SIDE_BY_SIDE, 1108, 720, IntRect(540, 0, 568, 720), FixedPane.END, 400),
        )
        // 宽 0 的折痕：两栏相接
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 600, 841), second = IntRect(600, 0, 1200, 841)),
            computePaneBounds(PaneSplit.SIDE_BY_SIDE, 1200, 841, IntRect(600, 0, 600, 841), FixedPane.END, 400),
        )
        // 折痕不与容器相交时按固定栏宽
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 880, 800), second = IntRect(880, 0, 1280, 800)),
            computePaneBounds(PaneSplit.SIDE_BY_SIDE, 1280, 800, IntRect(1400, 0, 1428, 800), FixedPane.END, 400),
        )
    }

    @Test
    fun topBottomSplitsAtHingeOrFallsBack() {
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 412, 457), second = IntRect(0, 457, 412, 915)),
            computePaneBounds(PaneSplit.TOP_BOTTOM, 412, 915, IntRect(0, 457, 412, 457), FixedPane.END, 400),
        )
        assertEquals(
            PaneBounds(first = IntRect(0, 0, 800, 380), second = IntRect(0, 420, 800, 800)),
            computePaneBounds(PaneSplit.TOP_BOTTOM, 800, 800, IntRect(0, 380, 800, 420), FixedPane.END, 400),
        )
        assertNull(computePaneBounds(PaneSplit.TOP_BOTTOM, 412, 915, null, FixedPane.END, 400))
        assertNull(computePaneBounds(PaneSplit.TOP_BOTTOM, 412, 915, IntRect(0, 1000, 412, 1000), FixedPane.END, 400))
    }

    @Test
    fun singlePaneHasNoBounds() {
        assertNull(computePaneBounds(PaneSplit.NONE, 1280, 800, null, FixedPane.END, 400))
        assertNull(computePaneBounds(PaneSplit.NONE, 1280, 800, IntRect(640, 0, 640, 800), FixedPane.END, 400))
    }
}
