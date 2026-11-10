package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SherpaNativeLoaderPolicyTest {
    @Test
    fun allAbisUseSameRuntimeVersion() {
        val expected = "1.13.4"
        assertEquals(expected, SherpaNativeLoader.runtimeArtifact("arm64-v8a").version)
        assertEquals(expected, SherpaNativeLoader.runtimeArtifact("armeabi-v7a").version)
        assertEquals(expected, SherpaNativeLoader.runtimeArtifact("x86").version)
        assertEquals(expected, SherpaNativeLoader.runtimeArtifact("x86_64").version)
    }

    @Test
    fun armv7ArtifactMatchesReleasePath() {
        assertEquals(
            "https://github.com/mytv-android/mytv-lib/releases/download/" +
                "sherpa-runtime-v1.13.4/sherpa-onnx-runtime-v1.13.4-armeabi-v7a.tar.bz2",
            SherpaNativeLoader.runtimeUrl("armeabi-v7a"),
        )
        assertEquals(
            "sherpa_libs/1.13.4/armeabi-v7a",
            SherpaNativeLoader.runtimeRelativeDirectory("armeabi-v7a"),
        )
    }
}
