package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SherpaNativeLoaderPolicyTest {
    @Test
    fun armv7UsesLastKnownStableRuntime() {
        val artifact = SherpaNativeLoader.runtimeArtifact("armeabi-v7a")

        assertEquals("1.13.1", artifact.version)
        assertEquals(
            "f574d9d7fcc9198ecfe49d15e2cd1d974bb18bd64c17398147bfed3dd6a4aaef",
            artifact.sha256,
        )
    }

    @Test
    fun armv7ArtifactMatchesHistoricalReleasePath() {
        assertEquals(
            "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
                "sherpa-runtime-v1.13.1/sherpa-onnx-runtime-v1.13.1-armeabi-v7a.tar.bz2",
            SherpaNativeLoader.runtimeUrl("armeabi-v7a"),
        )
        assertEquals(
            "sherpa_libs/1.13.1/armeabi-v7a",
            SherpaNativeLoader.runtimeRelativeDirectory("armeabi-v7a"),
        )
    }

    @Test
    fun otherAbisKeepCurrentRuntime() {
        assertEquals("1.13.3", SherpaNativeLoader.runtimeArtifact("arm64-v8a").version)
        assertEquals("1.13.3", SherpaNativeLoader.runtimeArtifact("x86").version)
        assertEquals("1.13.3", SherpaNativeLoader.runtimeArtifact("x86_64").version)
    }
}
