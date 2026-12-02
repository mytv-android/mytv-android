package com.github.mytv.android.ui.screensold.fusioncalibration

import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 校准页几何：电视 960×540 与设计稿一致、屏幕矮时缩窗口，竖屏上下排、分栏时预览窗不挪 */
class FusionCalibrationGeometryTest {
    private val eps = 0.001f

    @Test
    fun tvMatchesMockupAt960x540() {
        val g = FusionCalibrationGeometry.tv(960f, 540f)

        assertRect(CalibRect(58f, 84f, 410f, 230.625f), g.preview)
        assertRect(CalibRect(492f, 84f, 410f, 230.625f), g.compare)
        assertEquals(84f + 230.625f + 12f, g.wavesTop, eps)
        assertEquals(g.wavesTop + 54f + 12f, g.controlsTop, eps)
    }

    @Test
    fun tvShrinksWindowsOnShortScreenAndKeepsThemCentered() {
        val g = FusionCalibrationGeometry.tv(960f, 480f)

        // 480 − 84 − 216 = 180 高，宽按 16:9；两个窗口仍以屏幕中线左右对称
        assertRect(CalibRect(148f, 84f, 320f, 180f), g.preview)
        assertRect(CalibRect(492f, 84f, 320f, 180f), g.compare)
    }

    @Test
    fun tvNeverShrinksBelowMinimumHeight() {
        val g = FusionCalibrationGeometry.tv(960f, 300f)

        assertEquals(90f, g.preview.height, eps)
        assertEquals(160f, g.preview.width, eps)
    }

    @Test
    fun portraitStacksFullWidthWindowsUnderTheBar() {
        val g = FusionCalibrationGeometry.portrait(
            width = 392f,
            height = 860f,
            topInset = 28f,
            bottomInset = 16f,
            previewInline = true,
        )

        assertRect(CalibRect(0f, 92f, 392f, 220.5f), g.preview!!)
        assertRect(CalibRect(0f, 316.5f, 392f, 220.5f), g.compare)
        assertEquals(28f, g.barTop, eps)
        assertEquals(316.5f + 220.5f + 12f, g.lowerTop, eps)
    }

    @Test
    fun portraitShrinksWindowsWhenLowerAreaWouldNotFit() {
        val g = FusionCalibrationGeometry.portrait(
            width = 392f,
            height = 700f,
            topInset = 28f,
            bottomInset = 16f,
            previewInline = true,
        )

        // 可用 700 − 16 − 92 − 300 − 4 = 288，两个窗口各 144 高、宽 256 居中
        assertRect(CalibRect(68f, 92f, 256f, 144f), g.preview!!)
        assertRect(CalibRect(68f, 240f, 256f, 144f), g.compare)
    }

    @Test
    fun portraitPanesOnlyLaysOutCompareWindow() {
        val g = FusionCalibrationGeometry.portrait(
            width = 400f,
            height = 800f,
            topInset = 0f,
            bottomInset = 0f,
            previewInline = false,
        )

        assertNull(g.preview)
        assertEquals(64f, g.compare.y, eps)
    }

    @Test
    fun previewRectPxScalesByDensityAndIsNullInPanes() {
        assertEquals(
            IntRect(left = 116, top = 168, right = 936, bottom = 629),
            FusionCalibrationGeometry.previewRectPx(
                isPortrait = false,
                isPanes = false,
                widthPx = 1920,
                heightPx = 1080,
                density = 2f,
                topInsetPx = 0,
                bottomInsetPx = 0,
            ),
        )
        assertNull(
            FusionCalibrationGeometry.previewRectPx(
                isPortrait = true,
                isPanes = true,
                widthPx = 1920,
                heightPx = 1080,
                density = 2f,
                topInsetPx = 0,
                bottomInsetPx = 0,
            ),
        )
    }

    private fun assertRect(expected: CalibRect, actual: CalibRect) {
        assertEquals("x", expected.x, actual.x, eps)
        assertEquals("y", expected.y, actual.y, eps)
        assertEquals("width", expected.width, actual.width, eps)
        assertEquals("height", expected.height, actual.height, eps)
    }
}
