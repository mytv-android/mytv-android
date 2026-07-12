package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsMasterPlaylistParserTest"`
 */
class HlsMasterPlaylistParserTest {
    private val parser = HlsMasterPlaylistParser()

    @Test
    fun parsesVariantWithAllDeclaredFields() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1280000,AVERAGE-BANDWIDTH=1000000,CODECS="avc1.42e00a,mp4a.40.2",RESOLUTION=640x360,AUDIO="aac"
            360p.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val variant = playlist!!.variants.single()
        assertEquals("https://cdn.example.com/360p.m3u8", variant.uri)
        assertEquals(1280000L, variant.bandwidth)
        assertEquals(1000000L, variant.averageBandwidth)
        assertEquals(listOf("avc1.42e00a", "mp4a.40.2"), variant.codecs)
        assertEquals(640 to 360, variant.resolution)
        assertEquals("aac", variant.audioGroupId)
        assertFalse(playlist.independentSegments)
    }

    @Test
    fun parsesQuotedCommaInCodecsAttribute() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="avc1.640028,mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val codecs = playlist!!.variants.single().codecs
        assertEquals(2, codecs.size)
        assertEquals("avc1.640028", codecs[0])
        assertEquals("mp4a.40.2", codecs[1])
    }

    @Test
    fun parsesAudioRenditionWithAllDeclaredFields() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",DEFAULT=YES,AUTOSELECT=YES,FORCED=NO,LANGUAGE="en",URI="audio_en.m3u8",CHANNELS="2",CHARACTERISTICS="public.accessibility.describes-video"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val audio = playlist!!.audioRenditions.single()
        assertEquals("aac", audio.groupId)
        assertEquals("English", audio.name)
        assertEquals("en", audio.language)
        assertEquals("https://cdn.example.com/audio_en.m3u8", audio.uri)
        assertTrue(audio.isDefault)
        assertTrue(audio.isAutoselect)
        assertFalse(audio.isForced)
        assertEquals(2, audio.channels)
        assertEquals(listOf("public.accessibility.describes-video"), audio.characteristics)
    }

    @Test
    fun parsesMultipleAudioRenditionsWithQuotedCommaInCharacteristics() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",DEFAULT=YES,AUTOSELECT=YES,LANGUAGE="en",URI="en.m3u8",CHARACTERISTICS="public.accessibility.describes-video,public.accessibility.describes-music-and-sound"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="Spanish",DEFAULT=NO,AUTOSELECT=YES,LANGUAGE="es",URI="es.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals(2, playlist!!.audioRenditions.size)
        val first = playlist.audioRenditions[0]
        assertEquals(2, first.characteristics.size)
        assertEquals("public.accessibility.describes-video", first.characteristics[0])
        assertEquals("public.accessibility.describes-music-and-sound", first.characteristics[1])
        val second = playlist.audioRenditions[1]
        assertEquals("https://cdn.example.com/es.m3u8", second.uri)
    }

    @Test
    fun parsesAudioRenditionWithoutUri() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",DEFAULT=YES,AUTOSELECT=YES,LANGUAGE="en"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val audio = playlist!!.audioRenditions.single()
        assertNull(audio.uri)
    }

    @Test
    fun parsesIndependentSegmentsTag() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-INDEPENDENT-SEGMENTS
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertTrue(playlist!!.independentSegments)
    }

    @Test
    fun resolvesRedirectedBaseUriForChildUrls() {
        val playlist = parser.parse(
            "https://cdn.example.com/redirected/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            360p.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals("https://cdn.example.com/redirected/360p.m3u8", playlist!!.variants.single().uri)
        assertEquals("https://cdn.example.com/redirected/master.m3u8", playlist.finalUri)
    }

    @Test
    fun resolvesRelativeChildUriAgainstRedirectedBase() {
        val playlist = parser.parse(
            "https://origin.example.com/path/to/master.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",DEFAULT=YES,URI="sub/audio_en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="aac"
            sub/video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals("https://origin.example.com/path/to/sub/video.m3u8", playlist!!.variants.single().uri)
        assertEquals("https://origin.example.com/path/to/sub/audio_en.m3u8", playlist.audioRenditions.single().uri)
    }

    @Test
    fun preservesQueryParametersInResolvedUris() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8?token=abc123&cdn=us-east",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            360p.m3u8?quality=low
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals(
            "https://cdn.example.com/360p.m3u8?quality=low",
            playlist!!.variants.single().uri,
        )
        assertEquals(
            "https://cdn.example.com/master.m3u8?token=abc123&cdn=us-east",
            playlist.finalUri,
        )
    }

    @Test
    fun preservesQueryParametersInAudioRenditionUri() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8?session=xyz",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",DEFAULT=YES,URI="audio.m3u8?lang=en&fmt=aac"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals(
            "https://cdn.example.com/audio.m3u8?lang=en&fmt=aac",
            playlist!!.audioRenditions.single().uri,
        )
    }

    @Test
    fun rejectsSessionKey() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=AES-128,URI="https://cdn.example.com/key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNull(playlist)
    }

    @Test
    fun rejectsSessionKeyWithNoneMethod() {
        // EXT-X-SESSION-KEY with METHOD=NONE is harmless per RFC 8216 but we reject
        // any SESSION-KEY tag to keep the contract simple and conservative.
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=NONE
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNull(playlist)
    }

    @Test
    fun rejectsNonNoneKeyMethodInMaster() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNull(playlist)
    }

    @Test
    fun acceptsNoneKeyMethodInMaster() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
    }

    @Test
    fun returnsNullForMissingExtXStreamInf() {
        // A playlist without EXT-X-STREAM-INF is not a master playlist.
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXTINF:4.0,
            seg.ts
            """.trimIndent(),
        )

        assertNull(playlist)
    }

    @Test
    fun returnsNullForMissingExtm3u() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            video.m3u8
            """.trimIndent(),
        )

        assertNull(playlist)
    }

    @Test
    fun handlesCaseInsensitiveTagsAndAttributes() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #ext-x-stream-inf:bandwidth=500000,codecs="mp4a.40.2",audio="aac"
            video.m3u8
            #EXT-X-MEDIA:type=audio,group-id="aac",name="English",default=yes,autoselect=yes,language="en",uri="en.m3u8"
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val variant = playlist!!.variants.single()
        assertEquals(500000L, variant.bandwidth)
        assertEquals("aac", variant.audioGroupId)
        val audio = playlist.audioRenditions.single()
        assertEquals("aac", audio.groupId)
        assertEquals("English", audio.name)
        assertTrue(audio.isDefault)
    }

    @Test
    fun parsesChannelsCount() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="Surround",DEFAULT=YES,URI="surround.m3u8",CHANNELS="6"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="aac"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals(6, playlist!!.audioRenditions.single().channels)
    }

    @Test
    fun parsesMultipleVariants() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=400000,CODECS="avc1.42e00a,mp4a.40.2",RESOLUTION=426x240
            240p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS="avc1.4d401f,mp4a.40.2",RESOLUTION=1280x720
            720p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=8000000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080
            1080p.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals(3, playlist!!.variants.size)
        assertEquals(426 to 240, playlist.variants[0].resolution)
        assertEquals(1280 to 720, playlist.variants[1].resolution)
        assertEquals(1920 to 1080, playlist.variants[2].resolution)
    }

    @Test
    fun ignoresUnknownOptionalTags() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-START:TIME-OFFSET=0
            #EXT-X-INDEPENDENT-SEGMENTS
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",FRAME-RATE=25.0,VIDEO-RANGE=SDR
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals(1, playlist!!.variants.size)
        assertTrue(playlist.independentSegments)
    }

    @Test
    fun parsesAbsoluteChildUriWithoutModification() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2"
            https://other.example.com/video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals("https://other.example.com/video.m3u8", playlist!!.variants.single().uri)
    }

    @Test
    fun parsesVariantWithoutOptionalFields() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val variant = playlist!!.variants.single()
        assertNull(variant.averageBandwidth)
        assertTrue(variant.codecs.isEmpty())
        assertNull(variant.resolution)
        assertNull(variant.audioGroupId)
    }

    @Test
    fun parsesForcedAudioRendition() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="sub",NAME="Forced",DEFAULT=NO,AUTOSELECT=NO,FORCED=YES,LANGUAGE="en",URI="forced.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS="mp4a.40.2",AUDIO="sub"
            video.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val audio = playlist!!.audioRenditions.single()
        assertTrue(audio.isForced)
        assertFalse(audio.isDefault)
        assertFalse(audio.isAutoselect)
    }

    @Test
    fun rejectsEmptyMasterPlaylist() {
        val playlist = parser.parse(
            "https://cdn.example.com/master.m3u8",
            "#EXTM3U",
        )

        assertNull(playlist)
    }
}
