package com.github.mytv.android.js

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class HlsProgramDateTimeTest {

    private fun playlist(seq: Long, segmentIds: IntRange): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:3")
        appendLine("#EXT-X-TARGETDURATION:4")
        appendLine("#EXT-X-MEDIA-SEQUENCE:$seq")
        segmentIds.forEach { id ->
            appendLine("#EXTINF:4.000,")
            appendLine("seg$id.ts")
        }
    }

    private fun pdts(text: String): List<String> = text.lineSequence()
        .filter { it.startsWith("#EXT-X-PROGRAM-DATE-TIME:") }
        .map { it.substringAfter(':') }
        .toList()

    private fun epochMs(iso: String): Long =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(iso).time

    @Test
    fun livePlaylistGetsPdtBeforeFirstSegment() {
        val now = 1_800_000_000_000L
        val out = injectProgramDateTimeIfLive(playlist(100, 100..103), PdtAnchor(), now)
        val stamps = pdts(out)
        assertEquals(1, stamps.size)
        // 末片结束 = now，首片开始 = now - 4×4s
        assertEquals(now - 16_000, epochMs(stamps[0]))
        val lines = out.lineSequence().toList()
        assertEquals("#EXT-X-PROGRAM-DATE-TIME:${stamps[0]}", lines[lines.indexOfFirst { it.startsWith("#EXTINF:") } - 1])
    }

    @Test
    fun unchangedPlaylistKeepsTimestampStable() {
        val anchor = PdtAnchor()
        val now = 1_800_000_000_000L
        val first = injectProgramDateTimeIfLive(playlist(100, 100..103), anchor, now)
        val again = injectProgramDateTimeIfLive(playlist(100, 100..103), anchor, now + 4_000)
        assertEquals(pdts(first), pdts(again))
    }

    @Test
    fun advancingWindowOnlyMovesByNewSegmentDurations() {
        val anchor = PdtAnchor()
        val now = 1_800_000_000_000L
        val first = injectProgramDateTimeIfLive(playlist(100, 100..103), anchor, now)
        // 窗口前进 2 片（104、105 是新片），首片 102 仍是同一分片
        val next = injectProgramDateTimeIfLive(playlist(102, 102..105), anchor, now + 8_000)
        assertEquals(epochMs(pdts(first)[0]) + 8_000, epochMs(pdts(next)[0]))
    }

    @Test
    fun sequenceResetReanchorsToNow() {
        val anchor = PdtAnchor()
        val now = 1_800_000_000_000L
        injectProgramDateTimeIfLive(playlist(100, 100..103), anchor, now)
        val switched = injectProgramDateTimeIfLive(playlist(5, 5..8), anchor, now + 30_000)
        assertEquals(now + 30_000 - 16_000, epochMs(pdts(switched)[0]))
    }

    @Test
    fun gapBiggerThanWindowReanchorsToNow() {
        val anchor = PdtAnchor()
        val now = 1_800_000_000_000L
        injectProgramDateTimeIfLive(playlist(100, 100..103), anchor, now)
        val jumped = injectProgramDateTimeIfLive(playlist(110, 110..113), anchor, now + 40_000)
        assertEquals(now + 40_000 - 16_000, epochMs(pdts(jumped)[0]))
    }

    @Test
    fun playlistWithoutMediaSequenceStillGetsPdt() {
        val text = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.000,
            seg.ts
        """.trimIndent()
        val now = 1_800_000_000_000L
        val out = injectProgramDateTimeIfLive(text, PdtAnchor(), now)
        assertEquals(listOf(now - 4_000), pdts(out).map(::epochMs))
    }

    @Test
    fun vodMasterAndPdtPlaylistsAreUntouched() {
        val live = playlist(100, 100..101)
        val cases = listOf(
            live + "#EXT-X-ENDLIST\n",
            live + "#EXT-X-PLAYLIST-TYPE:VOD\n",
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlive.m3u8\n",
            live.replace("#EXT-X-TARGETDURATION:4", "#EXT-X-TARGETDURATION:4\n#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00.000Z"),
        )
        cases.forEach { text ->
            assertEquals(text, injectProgramDateTimeIfLive(text, PdtAnchor(), 1_800_000_000_000L))
        }
    }

    @Test
    fun malformedExtinfIsUntouched() {
        val text = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\n#EXTINF:abc,\nseg.ts\n"
        assertEquals(text, injectProgramDateTimeIfLive(text, PdtAnchor(), 1_800_000_000_000L))
    }

    @Test
    fun pdtIsOnlyInjectedOnce() {
        val anchor = PdtAnchor()
        val out = injectProgramDateTimeIfLive(playlist(100, 100..105), anchor, 1_800_000_000_000L)
        val lines = out.lineSequence().toList()
        assertEquals(1, lines.count { it.startsWith("#EXT-X-PROGRAM-DATE-TIME:") })
        assertTrue(lines.containsAll(listOf("seg100.ts", "seg105.ts")))
    }
}
