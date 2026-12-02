package com.github.mytv.android.ui.screensold.videoplayer.fusion

import org.junit.Assert.assertEquals
import org.junit.Test

/** 校准页偏移的取值规则：按住加速的步长、显示文字、方向、滑块落点 */
class FusionCalibrationMathTest {
    @Test
    fun holdStepAcceleratesAtThresholds() {
        assertEquals(100, FusionCalibrationMath.holdStepMs(0))
        assertEquals(100, FusionCalibrationMath.holdStepMs(7))
        assertEquals(500, FusionCalibrationMath.holdStepMs(8))
        assertEquals(500, FusionCalibrationMath.holdStepMs(19))
        assertEquals(1_000, FusionCalibrationMath.holdStepMs(20))
        assertEquals(1_000, FusionCalibrationMath.holdStepMs(200))
    }

    @Test
    fun signedSecondsShowsOneDecimalWithTrueMinus() {
        assertEquals("+1.2", FusionCalibrationMath.signedSeconds(1_200))
        assertEquals("−0.4", FusionCalibrationMath.signedSeconds(-400))
        assertEquals("−30.0", FusionCalibrationMath.signedSeconds(-30_000))
        assertEquals("0.0", FusionCalibrationMath.signedSeconds(0))
        // 不足 0.05 秒按不偏移显示，不出现「+0.0」「−0.0」
        assertEquals("0.0", FusionCalibrationMath.signedSeconds(40))
        assertEquals("0.0", FusionCalibrationMath.signedSeconds(-40))
    }

    @Test
    fun directionFollowsRoundedTenths() {
        assertEquals(FusionCalibrationMath.Direction.LATER, FusionCalibrationMath.direction(1_200))
        assertEquals(FusionCalibrationMath.Direction.EARLIER, FusionCalibrationMath.direction(-100))
        assertEquals(FusionCalibrationMath.Direction.NONE, FusionCalibrationMath.direction(0))
        assertEquals(FusionCalibrationMath.Direction.NONE, FusionCalibrationMath.direction(40))
        assertEquals(FusionCalibrationMath.Direction.NONE, FusionCalibrationMath.direction(-40))
    }

    @Test
    fun sliderValueSnapsToTenthOfSecond() {
        assertEquals(1_200, FusionCalibrationMath.snapToTenth(1_234f))
        assertEquals(1_300, FusionCalibrationMath.snapToTenth(1_260f))
        assertEquals(-1_300, FusionCalibrationMath.snapToTenth(-1_260f))
        assertEquals(0, FusionCalibrationMath.snapToTenth(-20f))
        assertEquals(30_000, FusionCalibrationMath.snapToTenth(30_000f))
    }
}
