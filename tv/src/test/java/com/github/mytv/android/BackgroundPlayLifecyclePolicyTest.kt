package com.github.mytv.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPlayLifecyclePolicyTest {
    @Test
    fun voiceSingleTopDoesNotStartForegroundService() {
        assertFalse(
            shouldStartBackgroundPlay(
                finishing = false,
                destroyed = false,
                hasWindowFocus = true,
                backgroundPlayEnabled = true,
                isPlaying = true,
            ),
        )
    }

    @Test
    fun leavingForegroundStartsBackgroundPlay() {
        assertTrue(
            shouldStartBackgroundPlay(
                finishing = false,
                destroyed = false,
                hasWindowFocus = false,
                backgroundPlayEnabled = true,
                isPlaying = true,
            ),
        )
    }

    @Test
    fun disabledOrPausedPlaybackDoesNotStart() {
        assertFalse(
            shouldStartBackgroundPlay(
                finishing = false,
                destroyed = false,
                hasWindowFocus = false,
                backgroundPlayEnabled = false,
                isPlaying = true,
            ),
        )
        assertFalse(
            shouldStartBackgroundPlay(
                finishing = false,
                destroyed = false,
                hasWindowFocus = false,
                backgroundPlayEnabled = true,
                isPlaying = false,
            ),
        )
    }
}
