package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsRenditionSelectorTest"`
 */
class HlsRenditionSelectorTest {
    private val selector = HlsRenditionSelector()

    private fun master(
        variants: List<HlsVariant>,
        audio: List<HlsAudioRendition> = emptyList(),
        independentSegments: Boolean = false,
        finalUri: String = "https://cdn.example.com/master.m3u8",
    ) = HlsMasterPlaylist(finalUri, variants, audio, independentSegments)

    private fun variant(
        uri: String,
        bandwidth: Long? = 500_000L,
        averageBandwidth: Long? = null,
        codecs: List<String> = listOf("mp4a.40.2"),
        audioGroupId: String? = null,
    ) = HlsVariant(uri, bandwidth, averageBandwidth, codecs, null, audioGroupId)

    private fun audio(
        groupId: String = "aac",
        name: String = "English",
        language: String? = "en",
        uri: String? = "audio_en.m3u8",
        isDefault: Boolean = false,
        isAutoselect: Boolean = false,
        isForced: Boolean = false,
        channels: Int? = null,
        characteristics: List<String> = emptyList(),
    ) = HlsAudioRendition(groupId, name, language, uri, isDefault, isAutoselect, isForced, channels, characteristics)

    // --- Level 1: exact normalized playlist URI ---

    @Test
    fun level1_selectsExactObservedPlaylistUri() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8")),
            audio = listOf(
                audio(name = "English", uri = "https://cdn.example.com/audio_en.m3u8", isDefault = true, isAutoselect = true),
                audio(name = "Spanish", uri = "https://cdn.example.com/audio_es.m3u8", isAutoselect = true),
            ),
        )
        val obs = HlsAudioTrackObservation(
            playlistUri = "https://cdn.example.com/audio_es.m3u8",
            generation = 1L,
        )

        val plan = selector.select(m, obs, null)
        assertNotNull(plan)
        assertEquals("https://cdn.example.com/audio_es.m3u8", plan!!.primary.playlistUri)
    }

    @Test
    fun level1_normalizesUriForComparison() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8")),
            audio = listOf(
                audio(name = "English", uri = "https://cdn.example.com/audio_en.m3u8", isDefault = true),
            ),
        )
        val obs = HlsAudioTrackObservation(
            playlistUri = "HTTPS://cdn.example.com/audio_en.m3u8#fragment",
            generation = 1L,
        )

        val plan = selector.select(m, obs, null)
        assertNotNull(plan)
        assertEquals("https://cdn.example.com/audio_en.m3u8", plan!!.primary.playlistUri)
    }

    // --- Level 2: group/name/language match ---

    @Test
    fun level2_selectsGroupAndNameMatchWhenNoUriObservation() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", language = "en", isDefault = true, isAutoselect = true),
                audio(groupId = "aac", name = "Spanish", language = "es", isAutoselect = true),
            ),
        )
        val obs = HlsAudioTrackObservation(
            audioGroupId = "aac",
            renditionName = "Spanish",
            language = "es",
            generation = 1L,
        )

        val plan = selector.select(m, obs, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertEquals("Spanish", audioSel.rendition.name)
    }

    // --- Level 3: language/label/channels/codec match ---

    @Test
    fun level3_selectsLanguageMatchWhenNoGroupName() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", language = "en", isAutoselect = true),
                audio(groupId = "aac", name = "Spanish", language = "es", isAutoselect = true),
            ),
        )
        val obs = HlsAudioTrackObservation(
            language = "es",
            generation = 1L,
        )

        val plan = selector.select(m, obs, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertEquals("es", audioSel.rendition.language)
    }

    // --- Level 4: DEFAULT=YES compatible rendition ---

    @Test
    fun level4_selectsDefaultRenditionWhenNoObservationMatch() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", language = "en", isDefault = true, isAutoselect = true),
                audio(groupId = "aac", name = "Spanish", language = "es", isAutoselect = true),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertTrue(audioSel.rendition.isDefault)
    }

    // --- Level 5: AUTOSELECT=YES compatible rendition ---

    @Test
    fun level5_selectsAutoselectRenditionWhenNoDefault() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "Commentary", language = "en", isAutoselect = false),
                audio(groupId = "aac", name = "English", language = "en", isAutoselect = true),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertTrue(audioSel.rendition.isAutoselect)
    }

    // --- Level 6: first compatible URI-bearing rendition ---

    @Test
    fun level6_selectsFirstUriBearingRenditionWhenNoDefaultOrAutoselect() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "Rendition1", uri = "audio1.m3u8", isDefault = false, isAutoselect = false),
                audio(groupId = "aac", name = "Rendition2", uri = "audio2.m3u8", isDefault = false, isAutoselect = false),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertEquals("Rendition1", audioSel.rendition.name)
    }

    // --- Level 7: muxed-audio variant nearest observed bitrate ---

    @Test
    fun level7_selectsMuxedVariantNearestObservedBitrate() {
        val m = master(
            variants = listOf(
                variant(uri = "240p.m3u8", bandwidth = 400_000L),
                variant(uri = "720p.m3u8", bandwidth = 2_000_000L),
                variant(uri = "1080p.m3u8", bandwidth = 8_000_000L),
            ),
        )
        val obs = HlsAudioTrackObservation(
            bitrate = 1_800_000,
            generation = 1L,
        )

        val plan = selector.select(m, obs, null)
        assertNotNull(plan)
        val variantSel = plan!!.primary as HlsMediaSelection.Muxed
        assertEquals("720p.m3u8", variantSel.variant.uri)
    }

    // --- Level 8: lowest-bandwidth compatible muxed-audio variant ---

    @Test
    fun level8_selectsLowestBandwidthWhenNoObservation() {
        val m = master(
            variants = listOf(
                variant(uri = "1080p.m3u8", bandwidth = 8_000_000L),
                variant(uri = "240p.m3u8", bandwidth = 400_000L),
                variant(uri = "720p.m3u8", bandwidth = 2_000_000L),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val variantSel = plan!!.primary as HlsMediaSelection.Muxed
        assertEquals("240p.m3u8", variantSel.variant.uri)
    }

    // --- Pinning stability ---

    @Test
    fun pinning_keepsSameSelectionAcrossRefreshesWhenAmbiguous() {
        // Two renditions with identical metadata — first deterministic choice pinned.
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", language = "en", uri = "en1.m3u8", isAutoselect = true),
                audio(groupId = "aac", name = "English", language = "en", uri = "en2.m3u8", isAutoselect = true),
            ),
        )

        val plan1 = selector.select(m, null, null)
        assertNotNull(plan1)
        val pinnedUri = plan1!!.primary.playlistUri

        // Second call with pinned URI should return the same selection.
        val plan2 = selector.select(m, null, pinnedUri)
        assertNotNull(plan2)
        assertEquals(pinnedUri, plan2!!.primary.playlistUri)
    }

    @Test
    fun pinning_returnsPinnedUriWhenAvailable() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = "en.m3u8", isDefault = true),
                audio(groupId = "aac", name = "Spanish", uri = "es.m3u8"),
            ),
        )

        // Pin the non-default Spanish rendition.
        val plan = selector.select(m, null, "https://cdn.example.com/es.m3u8")
        assertNotNull(plan)
        assertEquals("https://cdn.example.com/es.m3u8", plan!!.primary.playlistUri)
    }

    // --- Distinct retry ---

    @Test
    fun retry_isDistinctFromPrimaryWhenAlternativeExists() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = "en.m3u8", isDefault = true),
                audio(groupId = "aac", name = "Spanish", uri = "es.m3u8", isAutoselect = true),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        assertNotNull(plan!!.retry)
        assert(plan.primary.playlistUri != plan.retry!!.playlistUri) {
            "retry must be distinct from primary"
        }
    }

    @Test
    fun retry_isNullWhenNoAlternativeExists() {
        val m = master(
            variants = listOf(
                variant(uri = "https://cdn.example.com/video.m3u8", bandwidth = 500_000L),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        assertNull(plan!!.retry)
    }

    @Test
    fun retry_selectsNextBestRenditionAfterPrimary() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = "en.m3u8", isDefault = true, isAutoselect = true),
                audio(groupId = "aac", name = "Spanish", uri = "es.m3u8", isAutoselect = true),
                audio(groupId = "aac", name = "French", uri = "fr.m3u8"),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertEquals("English", audioSel.rendition.name)
        val retrySel = plan.retry as HlsMediaSelection.Audio
        assertEquals("Spanish", retrySel.rendition.name)
    }

    @Test
    fun retry_fallsBackToMuxedWhenOnlyOneAudioRendition() {
        val m = master(
            variants = listOf(
                variant(uri = "https://cdn.example.com/video.m3u8", bandwidth = 500_000L, audioGroupId = "aac"),
            ),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = "en.m3u8", isDefault = true),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val audioSel = plan!!.primary as HlsMediaSelection.Audio
        assertEquals("en.m3u8", audioSel.rendition.uri)
        // Retry falls back to muxed variant
        assertNotNull(plan.retry)
        val retrySel = plan.retry as HlsMediaSelection.Muxed
        assertEquals("https://cdn.example.com/video.m3u8", retrySel.variant.uri)
    }

    // --- Edge cases ---

    @Test
    fun returnsNullWhenNoVariantsAndNoAudio() {
        val m = master(variants = emptyList(), audio = emptyList())

        val plan = selector.select(m, null, null)
        assertNull(plan)
    }

    @Test
    fun returnsNullWhenNoVariantsButAudioWithoutUri() {
        val m = master(
            variants = emptyList(),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = null, isDefault = true),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNull(plan)
    }

    @Test
    fun muxedFallbackWhenAudioRenditionsHaveNoUri() {
        val m = master(
            variants = listOf(
                variant(uri = "https://cdn.example.com/video.m3u8", bandwidth = 500_000L, audioGroupId = "aac"),
            ),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = null, isDefault = true),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNotNull(plan)
        val variantSel = plan!!.primary as HlsMediaSelection.Muxed
        assertEquals("https://cdn.example.com/video.m3u8", variantSel.variant.uri)
    }

    @Test
    fun onlyAudioRenditionsWithoutUriAndNoVariantsReturnsNull() {
        val m = master(
            variants = emptyList(),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = null),
            ),
        )

        val plan = selector.select(m, null, null)
        assertNull(plan)
    }

    @Test
    fun pinnedUriNotInPlaylistFallsBackToNormalSelection() {
        val m = master(
            variants = listOf(variant(uri = "https://cdn.example.com/video.m3u8", audioGroupId = "aac")),
            audio = listOf(
                audio(groupId = "aac", name = "English", uri = "en.m3u8", isDefault = true),
            ),
        )

        val plan = selector.select(m, null, "https://other.example.com/stale.m3u8")
        assertNotNull(plan)
        assertEquals("https://cdn.example.com/en.m3u8", plan!!.primary.playlistUri)
    }

    @Test
    fun level7_nearestBitratePrefersLowerWhenEquidistant() {
        // Observed bitrate 600k is between 400k and 800k (both 200k away).
        // Selector should prefer the lower bitrate (400k) on tie.
        val m = master(
            variants = listOf(
                variant(uri = "low.m3u8", bandwidth = 400_000L),
                variant(uri = "high.m3u8", bandwidth = 800_000L),
            ),
        )
        val obs = HlsAudioTrackObservation(bitrate = 600_000, generation = 1L)

        val plan = selector.select(m, obs, null)
        assertNotNull(plan)
        val variantSel = plan!!.primary as HlsMediaSelection.Muxed
        assertEquals("low.m3u8", variantSel.variant.uri)
    }
}
