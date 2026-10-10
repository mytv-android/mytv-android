package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsMasterPlaylistParserTest"`
 */
class HlsMasterPlaylistParserTest {
    private val parser = HlsMasterPlaylistParser()

    @Test
    fun parsesAllVariantAndAudioFieldsWithQuotedCommas() {
        val playlist = success(
            "https://cdn.example.com/path/master.m3u8",
            """
            #EXTM3U
            #EXT-X-INDEPENDENT-SEGMENTS
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",LANGUAGE="en",URI="audio.m3u8?sig=a%2Fb",DEFAULT=YES,AUTOSELECT=YES,FORCED=NO,CHANNELS="2",CHARACTERISTICS="public.accessibility.describes-video,public.accessibility.describes-music-and-sound"
            #EXT-X-STREAM-INF:BANDWIDTH=1280000,AVERAGE-BANDWIDTH=1000000,CODECS="avc1.42e00a,mp4a.40.2",RESOLUTION=640x360,AUDIO="aac"
            video.m3u8?sig=v%2Fx
            """.trimIndent(),
        )

        assertEquals("https://cdn.example.com/path/master.m3u8", playlist.finalUri)
        assertTrue(playlist.independentSegments)
        val variant = playlist.variants.single()
        assertEquals("https://cdn.example.com/path/video.m3u8?sig=v%2Fx", variant.uri)
        assertEquals(1280000L, variant.bandwidth)
        assertEquals(1000000L, variant.averageBandwidth)
        assertEquals(listOf("avc1.42e00a", "mp4a.40.2"), variant.codecs)
        assertEquals(640 to 360, variant.resolution)
        assertEquals("aac", variant.audioGroupId)
        val audio = playlist.audioRenditions.single()
        assertEquals("aac", audio.groupId)
        assertEquals("English", audio.name)
        assertEquals("en", audio.language)
        assertEquals("https://cdn.example.com/path/audio.m3u8?sig=a%2Fb", audio.uri)
        assertTrue(audio.isDefault)
        assertTrue(audio.isAutoselect)
        assertFalse(audio.isForced)
        assertEquals(2, audio.channels)
        assertEquals(
            listOf(
                "public.accessibility.describes-video",
                "public.accessibility.describes-music-and-sound",
            ),
            audio.characteristics,
        )
    }

    @Test
    fun usesRedirectedFinalUriAsChildBaseAndPreservesRawSignedQuery() {
        val playlist = success(
            "HTTPS://CDN.Example.COM/redirected/master.m3u8?sig=m%2Fa#ignored",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            child.m3u8?sig=c%2Fb
            """.trimIndent(),
        )

        assertEquals(
            "https://cdn.example.com/redirected/master.m3u8?sig=m%2Fa",
            playlist.finalUri,
        )
        assertEquals(
            "https://cdn.example.com/redirected/child.m3u8?sig=c%2Fb",
            playlist.variants.single().uri,
        )
    }

    @Test
    fun parsesDuplicateIdenticalStreamInfLinesWithTheirOwnUris() {
        val playlist = success(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            first.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            second.m3u8
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                "https://cdn.example.com/first.m3u8",
                "https://cdn.example.com/second.m3u8",
            ),
            playlist.variants.map { it.uri },
        )
    }

    @Test
    fun parsesTagsAndAttributesCaseInsensitively() {
        val playlist = success(
            "https://cdn.example.com/master.m3u8",
            """
            #extm3u
            #ext-x-media:type=audio,group-id="aac",name="English",uri="en.m3u8",default=yes
            #ext-x-stream-inf:bandwidth=500000,codecs="mp4a.40.2",audio="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertEquals(500000L, playlist.variants.single().bandwidth)
        assertTrue(playlist.audioRenditions.single().isDefault)
    }

    @Test
    fun allowsBenignTagsAndOrdinaryComments() {
        val playlist = success(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            # ordinary comment
            #EXT-X-VERSION:10
            #EXT-X-START:TIME-OFFSET=0
            #EXT-X-SESSION-DATA:DATA-ID="com.example.title",VALUE="Example"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertEquals(1, playlist.variants.size)
    }

    @Test
    fun masterTagsWithoutExtm3uReturnTypedMalformedFailure() {
        val failure = rejected(
            """
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is UnsupportedPlaylistFeatureFailure)
        assertTrue((failure as UnsupportedPlaylistFeatureFailure).detail.contains("EXTM3U"))
    }

    @Test
    fun nonMasterPlaylistReturnsNotMaster() {
        val result = parser.parse(
            "https://cdn.example.com/media.m3u8",
            """
            #EXTM3U
            #EXTINF:4.0,
            segment.ts
            """.trimIndent(),
        )

        assertTrue(result === HlsMasterParseResult.NotMaster)
    }

    @Test
    fun sessionKeyReturnsTypedEncryptionFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=AES-128,URI="key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is EncryptionOrDrmFailure)
    }

    @Test
    fun sessionKeyWithInvalidNoneMethodStillReturnsTypedEncryptionFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=NONE
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is EncryptionOrDrmFailure)
    }

    @Test
    fun keyWithoutMethodReturnsTypedEncryptionFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-KEY:URI="key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is EncryptionOrDrmFailure)
    }

    @Test
    fun blankKeyMethodReturnsTypedEncryptionFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-KEY:METHOD="",URI="key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is EncryptionOrDrmFailure)
    }

    @Test
    fun nonNoneKeyMethodReturnsTypedEncryptionFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is EncryptionOrDrmFailure)
    }

    @Test
    fun keyMethodNoneIsAccepted() {
        val playlist = success(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertEquals(1, playlist.variants.size)
    }

    @Test
    fun defineReturnsTypedUnsupportedFeatureFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-DEFINE:NAME="token",VALUE="abc"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is UnsupportedPlaylistFeatureFailure)
        assertTrue((failure as UnsupportedPlaylistFeatureFailure).detail.contains("EXT-X-DEFINE"))
    }

    @Test
    fun contentSteeringReturnsTypedUnsupportedFeatureFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-CONTENT-STEERING:SERVER-URI="steering.json"
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is UnsupportedPlaylistFeatureFailure)
        assertTrue((failure as UnsupportedPlaylistFeatureFailure).detail.contains("EXT-X-CONTENT-STEERING"))
    }

    @Test
    fun missingVariantUriReturnsTypedMalformedFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            """.trimIndent(),
        )

        assertTrue(failure is UnsupportedPlaylistFeatureFailure)
        assertTrue((failure as UnsupportedPlaylistFeatureFailure).detail.contains("EXT-X-STREAM-INF"))
    }

    @Test
    fun missingBandwidthReturnsTypedMalformedFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is UnsupportedPlaylistFeatureFailure)
        assertTrue((failure as UnsupportedPlaylistFeatureFailure).detail.contains("BANDWIDTH"))
    }

    @Test
    fun malformedAudioTagReturnsTypedMalformedFailure() {
        val failure = rejected(
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,AUDIO="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertTrue(failure is UnsupportedPlaylistFeatureFailure)
        assertTrue((failure as UnsupportedPlaylistFeatureFailure).detail.contains("EXT-X-MEDIA"))
    }

    private fun success(baseUrl: String, text: String): HlsMasterPlaylist {
        val result = parser.parse(baseUrl, text)
        assertTrue("Expected Success but was $result", result is HlsMasterParseResult.Success)
        return (result as HlsMasterParseResult.Success).playlist
    }

    private fun rejected(text: String): HlsAheadFailure {
        val result = parser.parse("https://cdn.example.com/master.m3u8", text)
        assertTrue("Expected Rejected but was $result", result is HlsMasterParseResult.Rejected)
        return (result as HlsMasterParseResult.Rejected).failure
    }
}
