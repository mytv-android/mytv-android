package com.github.mytv.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureInPictureLifecyclePolicyTest {
    @Test
    fun closingPictureInPictureWhileNotResumedPausesPlayback() {
        assertTrue(
            shouldPauseAfterPictureInPictureExit(
                isInPictureInPicture = false,
                isResumed = false,
            ),
        )
    }

    @Test
    fun expandingBackToFullscreenDoesNotPauseResumedPlayback() {
        assertFalse(
            shouldPauseAfterPictureInPictureExit(
                isInPictureInPicture = false,
                isResumed = true,
            ),
        )
    }

    @Test
    fun enteringPictureInPictureKeepsPlaybackRunning() {
        assertFalse(
            shouldPauseAfterPictureInPictureExit(
                isInPictureInPicture = true,
                isResumed = false,
            ),
        )
    }
}
