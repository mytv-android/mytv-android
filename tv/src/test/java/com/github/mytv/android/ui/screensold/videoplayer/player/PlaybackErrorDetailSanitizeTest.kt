package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests for playback error detail sanitization. Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.PlaybackErrorDetailSanitizeTest"` */
class PlaybackErrorDetailSanitizeTest {

    @Test
    fun queryStringIsStrippedFromUrlInQuotes() {
        assertEquals(
            "VLC is unable to open the MRL 'http://host/live.php'.",
            sanitizePlaybackErrorDetail(
                "VLC is unable to open the MRL 'http://host/live.php?mac=00:1A:79&play_token=abc123'."
            ),
        )
    }

    @Test
    fun queryStringIsStrippedFromBareUrl() {
        assertEquals(
            "Unable to connect to http://host/index.m3u8 (port 80)",
            sanitizePlaybackErrorDetail(
                "Unable to connect to http://host/index.m3u8?token=xyz (port 80)"
            ),
        )
    }

    @Test
    fun nonHttpSchemesAreAlsoStripped() {
        assertEquals(
            "rtmp://host/app",
            sanitizePlaybackErrorDetail("rtmp://host/app?key=secret"),
        )
    }

    @Test
    fun textWithoutUrlIsUnchanged() {
        assertEquals("Response code: 403", sanitizePlaybackErrorDetail("Response code: 403"))
    }

    @Test
    fun urlWithoutQueryStringIsUnchanged() {
        assertEquals(
            "opening http://host/live.php failed",
            sanitizePlaybackErrorDetail("opening http://host/live.php failed"),
        )
    }

    @Test
    fun nullOrBlankYieldsNull() {
        assertNull(sanitizePlaybackErrorDetail(null))
        assertNull(sanitizePlaybackErrorDetail("   "))
        assertNull(sanitizePlaybackErrorDetail("\n\t"))
    }
}
