package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 换面重建解码器的默认值判定：只认已知问题解码器名前缀，不误伤常见软/硬解，
 * 且在 JVM 单测环境（MediaCodecList 是 stub、Build.MANUFACTURER 为 null）下必须安全落到 false。
 */
class VideoSurfaceCompatibilityTest {

    @Test
    fun `known affected decoder name prefixes match`() {
        listOf(
            "OMX.amlogic.avc.decoder.awesome",
            "c2.amlogic.avc.decoder",
            "OMX.NVT.Video.Decoder.avc",
            "OMX.NVT.Video.Decoder.hevc",
            "c2.nvt.avc.decoder",
            "omx.amlogic.hevc.decoder",
        ).forEach { name ->
            assertTrue(name, decoderHasKnownSurfaceSwitchIssue(name))
        }
    }

    @Test
    fun `other decoder names are not matched`() {
        listOf(
            "OMX.amlogic_notreally.avc.decoder",
            "OMX.NVTfoo.avc.decoder",
            "c2.nvtfoo.avc.decoder",
            "OMX.google.h264.decoder",
            "c2.mtk.avc.decoder",
            "c2.mtk.hevc.decoder",
            "OMX.MS.Video.Decoder.avc",
        ).forEach { name ->
            assertFalse(name, decoderHasKnownSurfaceSwitchIssue(name))
        }
    }

    @Test
    fun `device default is safely false under plain jvm tests`() {
        assertFalse(deviceDefaultsToSurfaceRecreateCompat)
    }
}
