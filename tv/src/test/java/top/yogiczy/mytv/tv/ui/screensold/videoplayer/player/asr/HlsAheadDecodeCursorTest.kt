package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAheadDecodeCursorTest {
    @Test
    fun emptyCursorRequiresRelocation() {
        val cursor = HlsAheadDecodeCursor()

        assertTrue(cursor.needsRelocation(10_000_000L))
        assertNull(cursor.nextSequence)
    }

    @Test
    fun relocationCapturesPriorityEndAndFirstDecodedSegmentCoversPlayback() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        assertFalse(cursor.needsRelocation(10_000_000L))
        assertTrue(cursor.needsPriorityFill())
        assertEquals(12_700_000L, cursor.priorityEndUs)
        assertEquals(101L, cursor.nextSequence)
    }

    @Test
    fun adjacentSequenceExtendsCoverageAndCompletesPriorityFill() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)
        cursor.recordDecoded(sequence = 101L, startUs = 12_000_000L, endUs = 16_000_000L)

        assertFalse(cursor.needsPriorityFill())
        assertEquals(8_000_000L, cursor.coverage?.startUs)
        assertEquals(16_000_000L, cursor.coverage?.endUs)
        assertEquals(102L, cursor.nextSequence)
    }

    @Test
    fun normalPlaybackUsesRawPositionAndIgnoresLaterLeadChanges() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)
        cursor.recordDecoded(sequence = 101L, startUs = 12_000_000L, endUs = 16_000_000L)

        assertFalse(cursor.needsRelocation(13_000_000L))
        assertEquals(12_700_000L, cursor.priorityEndUs)
        assertEquals(102L, cursor.nextSequence)
    }

    @Test
    fun positionOutsideContinuousCoverageRequiresRelocation() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        assertTrue(cursor.needsRelocation(30_000_000L))
    }

    @Test
    fun resetDropsCoveragePriorityAndSequence() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        cursor.reset()

        assertNull(cursor.coverage)
        assertNull(cursor.priorityEndUs)
        assertNull(cursor.nextSequence)
        assertTrue(cursor.needsRelocation(10_000_000L))
    }
}
