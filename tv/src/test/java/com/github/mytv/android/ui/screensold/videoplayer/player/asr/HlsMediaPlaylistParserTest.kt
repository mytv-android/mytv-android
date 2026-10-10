package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HlsMediaPlaylistParserTest {
    private val parser = HlsMediaPlaylistParser()

    @Test
    fun parsesMediaSegmentsAndRelativeUrls() {
        val playlist = parser.parse(
            "https://example.com/live/index.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:42
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            seg42.ts
            #EXTINF:3.5,
            video/seg43.ts
            """.trimIndent(),
        )

        assertNotNull(playlist)
        playlist!!
        assertEquals(42L, playlist.mediaSequence)
        assertEquals(4_000_000L, playlist.targetDurationUs)
        assertEquals(2, playlist.segments.size)
        assertEquals("https://example.com/live/seg42.ts", playlist.segments[0].url)
        assertEquals(0L, playlist.segments[0].startOffsetUs)
        assertEquals(4_000_000L, playlist.segments[1].startOffsetUs)
        assertEquals(3_500_000L, playlist.segments[1].durationUs)
    }

    @Test
    fun returnsNullForMasterPlaylist() {
        // Master playlists are not media playlists; the media parser returns null
        // and the caller should use HlsMasterPlaylistParser instead.
        val playlist = parser.parse(
            "https://example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1000000
            media.m3u8
            """.trimIndent(),
        )

        assertNull(playlist)
    }

    @Test
    fun parsesMapByteRangeProgramDateTimeAndEncryption() {
        val playlist = parser.parse(
            "https://example.com/live/index.m3u8",
            """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXT-X-PROGRAM-DATE-TIME:2026-07-08T12:00:00Z
            #EXTINF:2.0,
            part.m4s
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val segment = playlist!!.segments.single()
        assertEquals("encrypted HLS is unsupported: AES-128", playlist.unsupportedReason)
        assertEquals("https://example.com/live/init.mp4", segment.initSegment!!.url)
        assertEquals(720L, segment.initSegment!!.byteRange!!.length)
        assertEquals(0L, segment.initSegment!!.byteRange!!.offset)
        assertEquals(1_783_512_000_000_000L, segment.programDateTimeUs)
    }
}
