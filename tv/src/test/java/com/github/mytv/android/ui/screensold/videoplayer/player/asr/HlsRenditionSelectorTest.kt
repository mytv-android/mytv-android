package com.github.mytv.android.ui.screensold.videoplayer.player.asr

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

    @Test
    fun exactCompatibleUriHasHighestPriorityAndPreservesQueryIdentity() {
        val master = master(
            variants = listOf(externalVariant("aac")),
            audio = listOf(
                audio("aac", "Default", uri = "https://cdn.example.com/audio.m3u8?sig=a/b", isDefault = true),
                audio("aac", "Signed", uri = "https://cdn.example.com/audio.m3u8?sig=a%2Fb"),
            ),
        )
        val observation = observation(
            playlistUri = "HTTPS://CDN.EXAMPLE.COM/audio.m3u8?sig=a%2Fb#ignored",
        )

        val plan = selector.select(master, observation, null)

        assertEquals("Signed", alternate(plan).rendition.name)
    }

    @Test
    fun groupNameAndLanguageMatchPrecedesDefault() {
        val master = master(
            variants = listOf(externalVariant("aac"), externalVariant("ac3", codecs = listOf("ac-3"))),
            audio = listOf(
                audio("aac", "English", language = "en", isDefault = true),
                audio("ac3", "Spanish", language = "es"),
            ),
        )

        val plan = selector.select(
            master,
            observation(audioGroupId = "ac3", renditionName = "Spanish", language = "es"),
            null,
        )

        assertEquals("Spanish", alternate(plan).rendition.name)
    }

    @Test
    fun allFieldCompatibleMatchUsesLabelChannelsAndCodec() {
        val master = master(
            variants = listOf(externalVariant("stereo"), externalVariant("surround", codecs = listOf("ec-3"))),
            audio = listOf(
                audio("stereo", "Main", language = "en", channels = 2, isDefault = true),
                audio("surround", "Cinema", language = "en", channels = 6),
            ),
        )

        val plan = selector.select(
            master,
            observation(label = "Cinema", language = "en", channelCount = 6, codec = "audio/eac3"),
            null,
        )

        assertEquals("Cinema", alternate(plan).rendition.name)
    }

    @Test
    fun exactEightLevelFallbackOrderIsDeterministic() {
        val variants = listOf(
            muxedVariant("high.m3u8", 2_000_000L),
            muxedVariant("low.m3u8", 400_000L),
        )
        val external = externalVariant("aac")
        val renditions = listOf(
            audio("aac", "First", isAutoselect = false),
            audio("aac", "Auto", isAutoselect = true),
            audio("aac", "Default", isDefault = true),
        )

        assertEquals(
            "Default",
            alternate(selector.select(master(variants + external, renditions), null, null)).rendition.name,
        )
        assertEquals(
            "Auto",
            alternate(
                selector.select(
                    master(variants + external, renditions.filterNot { it.isDefault }),
                    null,
                    null,
                ),
            ).rendition.name,
        )
        assertEquals(
            "First",
            alternate(
                selector.select(
                    master(variants + external, renditions.filter { it.name == "First" }),
                    null,
                    null,
                ),
            ).rendition.name,
        )
    }

    @Test
    fun unreferencedExternalAudioIsNotCompatible() {
        val master = master(
            variants = listOf(externalVariant("aac")),
            audio = listOf(
                audio("orphan", "Orphan", isDefault = true),
                audio("aac", "Referenced"),
            ),
        )

        val plan = selector.select(master, null, null)

        assertEquals("Referenced", alternate(plan).rendition.name)
    }

    @Test
    fun explicitGroupNameLabelLanguageChannelAndCodecConflictsReturnNull() {
        val master = master(
            variants = listOf(externalVariant("aac", codecs = listOf("mp4a.40.2"))),
            audio = listOf(audio("aac", "English", language = "en", channels = 2)),
        )
        val observations = listOf(
            observation(audioGroupId = "other"),
            observation(renditionName = "Spanish"),
            observation(label = "Spanish"),
            observation(language = "es"),
            observation(channelCount = 6),
            observation(codec = "ec-3"),
        )

        observations.forEach { observation ->
            assertNull(selector.select(master, observation, null))
        }

        val pinned = selector.select(
            master,
            observation(language = "es"),
            "English.m3u8",
        )
        assertNull(pinned)
    }

    @Test
    fun unavailableOptionalCandidateMetadataDoesNotConflict() {
        val master = master(
            variants = listOf(externalVariant("aac", codecs = emptyList())),
            audio = listOf(audio("aac", "English", language = null, channels = null)),
        )

        val plan = selector.select(
            master,
            observation(language = "en", channelCount = 2, codec = "aac"),
            null,
        )

        assertEquals("English", alternate(plan).rendition.name)
    }

    @Test
    fun muxedCandidateRequiresNoUriBearingExternalAudioAndCompatibleCodec() {
        val master = master(
            variants = listOf(
                HlsVariant("external.m3u8", 100_000L, null, listOf("mp4a.40.2"), null, "aac"),
                HlsVariant("wrong.m3u8", 200_000L, null, listOf("ec-3"), null, null),
                HlsVariant("right.m3u8", 300_000L, null, listOf("mp4a.40.2"), null, null),
            ),
            audio = listOf(audio("aac", "English", uri = "audio.m3u8")),
        )

        val plan = selector.select(master, observation(codec = "aac", bitrate = 250_000), null)

        assertEquals("right.m3u8", muxed(plan).variant.uri)
    }

    @Test
    fun groupWithOnlyNonUriRenditionIsMuxedCompatible() {
        val master = master(
            variants = listOf(
                HlsVariant("muxed.m3u8", 500_000L, null, listOf("mp4a.40.2"), null, "aac"),
            ),
            audio = listOf(audio("aac", "Muxed metadata", uri = null)),
        )

        val plan = selector.select(master, observation(codec = "mp4a.40.2"), null)

        assertEquals("muxed.m3u8", muxed(plan).variant.uri)
    }

    @Test
    fun nearestObservedBitrateThenLowestBandwidthSelectMuxedVariants() {
        val master = master(
            variants = listOf(
                muxedVariant("high.m3u8", 2_000_000L),
                muxedVariant("low.m3u8", 400_000L),
                muxedVariant("middle.m3u8", 900_000L),
            ),
        )

        assertEquals(
            "middle.m3u8",
            muxed(selector.select(master, observation(bitrate = 1_000_000), null)).variant.uri,
        )
        assertEquals(
            "low.m3u8",
            muxed(selector.select(master, null, null)).variant.uri,
        )
    }

    @Test
    fun compatiblePinnedSelectionIsStableButExplicitUriWins() {
        val master = master(
            variants = listOf(externalVariant("aac")),
            audio = listOf(
                audio("aac", "First", uri = "https://cdn.example.com/first.m3u8", isDefault = true),
                audio("aac", "Pinned", uri = "https://cdn.example.com/pinned.m3u8"),
            ),
        )

        val pinned = selector.select(master, null, "HTTPS://CDN.EXAMPLE.COM/pinned.m3u8#ignored")
        val observed = selector.select(
            master,
            observation(playlistUri = "https://cdn.example.com/first.m3u8"),
            "https://cdn.example.com/pinned.m3u8",
        )

        assertEquals("Pinned", alternate(pinned).rendition.name)
        assertEquals("First", alternate(observed).rendition.name)
    }

    @Test
    fun incompatiblePinnedSelectionIsIgnored() {
        val master = master(
            variants = listOf(externalVariant("aac"), externalVariant("es")),
            audio = listOf(
                audio("aac", "English", language = "en", uri = "https://cdn.example.com/en.m3u8"),
                audio("es", "Spanish", language = "es", uri = "https://cdn.example.com/es.m3u8"),
            ),
        )

        val plan = selector.select(
            master,
            observation(language = "en"),
            "https://cdn.example.com/es.m3u8",
        )

        assertEquals("English", alternate(plan).rendition.name)
    }

    @Test
    fun retryUsesSameCompatibleSetAndExcludesNormalizedPrimaryUri() {
        val master = master(
            variants = listOf(externalVariant("aac")),
            audio = listOf(
                audio(
                    "aac",
                    "Primary",
                    language = "en",
                    uri = "HTTPS://CDN.EXAMPLE.COM/audio.m3u8?sig=a%2Fb#one",
                    isDefault = true,
                ),
                audio(
                    "aac",
                    "Duplicate URI",
                    language = "en",
                    uri = "https://cdn.example.com/audio.m3u8?sig=a%2Fb#two",
                    isAutoselect = true,
                ),
                audio(
                    "aac",
                    "Distinct",
                    language = "en",
                    uri = "https://cdn.example.com/audio.m3u8?sig=a/b",
                ),
                audio(
                    "aac",
                    "Incompatible",
                    language = "es",
                    uri = "https://cdn.example.com/es.m3u8",
                ),
            ),
        )

        val plan = selector.select(master, observation(language = "en"), null)

        assertNotNull(plan)
        assertEquals("Primary", (plan!!.primary as HlsMediaSelection.AlternateAudio).rendition.name)
        assertEquals("Distinct", (plan.retry as HlsMediaSelection.AlternateAudio).rendition.name)
    }

    @Test
    fun returnsNullWhenNoCompatibleCandidatesExist() {
        val master = master(
            variants = listOf(muxedVariant("audio.m3u8", 400_000L, codecs = listOf("mp4a.40.2"))),
        )

        assertNull(selector.select(master, observation(codec = "ec-3"), null))
    }

    private fun master(
        variants: List<HlsVariant>,
        audio: List<HlsAudioRendition> = emptyList(),
    ) = HlsMasterPlaylist(
        finalUri = "https://cdn.example.com/master.m3u8",
        variants = variants,
        audioRenditions = audio,
        independentSegments = false,
    )

    private fun externalVariant(
        groupId: String,
        codecs: List<String> = listOf("mp4a.40.2"),
    ) = HlsVariant("$groupId-video.m3u8", 500_000L, null, codecs, null, groupId)

    private fun muxedVariant(
        uri: String,
        bandwidth: Long,
        codecs: List<String> = listOf("mp4a.40.2"),
    ) = HlsVariant(uri, bandwidth, null, codecs, null, null)

    private fun audio(
        groupId: String,
        name: String,
        language: String? = "en",
        uri: String? = "$name.m3u8",
        isDefault: Boolean = false,
        isAutoselect: Boolean = false,
        channels: Int? = null,
    ) = HlsAudioRendition(
        groupId = groupId,
        name = name,
        language = language,
        uri = uri,
        isDefault = isDefault,
        isAutoselect = isAutoselect,
        isForced = false,
        channels = channels,
        characteristics = emptyList(),
    )

    private fun observation(
        playlistUri: String? = null,
        audioGroupId: String? = null,
        renditionName: String? = null,
        language: String? = null,
        label: String? = null,
        channelCount: Int? = null,
        codec: String? = null,
        bitrate: Int? = null,
    ) = HlsAudioTrackObservation(
        playlistUri = playlistUri,
        audioGroupId = audioGroupId,
        renditionName = renditionName,
        language = language,
        label = label,
        channelCount = channelCount,
        codec = codec,
        bitrate = bitrate,
        generation = 1L,
    )

    private fun alternate(plan: HlsRenditionPlan?): HlsMediaSelection.AlternateAudio {
        assertNotNull(plan)
        assertTrue(plan!!.primary is HlsMediaSelection.AlternateAudio)
        return plan.primary as HlsMediaSelection.AlternateAudio
    }

    private fun muxed(plan: HlsRenditionPlan?): HlsMediaSelection.MuxedVariant {
        assertNotNull(plan)
        assertTrue(plan!!.primary is HlsMediaSelection.MuxedVariant)
        return plan.primary as HlsMediaSelection.MuxedVariant
    }
}
