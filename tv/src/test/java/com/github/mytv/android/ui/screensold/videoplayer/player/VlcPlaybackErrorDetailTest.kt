package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests for the VLC error-dialog text merge. Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.VlcPlaybackErrorDetailTest"` */
class VlcPlaybackErrorDetailTest {

    @Test
    fun titleAndTextAreBothKept() {
        assertEquals(
            "Your input can't be opened\nVLC is unable to open the MRL",
            vlcErrorDetail("Your input can't be opened", "VLC is unable to open the MRL"),
        )
    }

    @Test
    fun identicalTitleAndTextCollapseToOneLine() {
        assertEquals("boom", vlcErrorDetail("boom", "boom"))
    }

    @Test
    fun surroundingWhitespaceIsTrimmed() {
        assertEquals(
            "title\nbody",
            vlcErrorDetail("  title  ", "\nbody\n"),
        )
    }

    @Test
    fun blankPartsAreDropped() {
        assertEquals("title", vlcErrorDetail("title", "   "))
        assertEquals("body", vlcErrorDetail(null, "body"))
    }

    @Test
    fun allBlankYieldsNull() {
        assertNull(vlcErrorDetail(null, null))
        assertNull(vlcErrorDetail("  ", "\n"))
    }
}
