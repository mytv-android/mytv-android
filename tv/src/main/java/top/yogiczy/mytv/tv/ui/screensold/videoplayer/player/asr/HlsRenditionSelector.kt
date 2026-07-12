package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import java.net.URI

/**
 * Selects a primary media playlist URI and an optional distinct retry URI from an
 * [HlsMasterPlaylist] using an eight-level priority order:
 *
 * 1. Exact normalized playlist URI when actually observed.
 * 2. Group/name/language match.
 * 3. Language/label/channels/codec match.
 * 4. `DEFAULT=YES` compatible rendition.
 * 5. `AUTOSELECT=YES` compatible rendition.
 * 6. First compatible URI-bearing rendition.
 * 7. Muxed-audio variant nearest observed bitrate.
 * 8. Lowest-bandwidth compatible muxed-audio variant.
 *
 * When metadata cannot uniquely match, the first deterministic choice is pinned
 * across refreshes via [pinnedPlaylistUri].
 */
class HlsRenditionSelector {

    fun select(
        master: HlsMasterPlaylist,
        observation: HlsAudioTrackObservation?,
        pinnedPlaylistUri: String?,
    ): HlsRenditionPlan? {
        val audioRenditions = master.audioRenditions.filter { it.uri != null }
        val muxedVariants = master.variants

        if (audioRenditions.isEmpty() && muxedVariants.isEmpty()) return null

        // Try pinned URI first for stability across refreshes.
        if (pinnedPlaylistUri != null) {
            val pinned = findSelectionByUri(audioRenditions, muxedVariants, pinnedPlaylistUri)
            if (pinned != null) {
                val retry = selectRetry(audioRenditions, muxedVariants, pinned, observation)
                return HlsRenditionPlan(pinned, retry)
            }
            // Pinned URI not found — fall through to normal selection.
        }

        val primary = selectPrimary(audioRenditions, muxedVariants, observation) ?: return null
        val retry = selectRetry(audioRenditions, muxedVariants, primary, observation)
        return HlsRenditionPlan(primary, retry)
    }

    private fun selectPrimary(
        audioRenditions: List<HlsAudioRendition>,
        muxedVariants: List<HlsVariant>,
        observation: HlsAudioTrackObservation?,
    ): HlsMediaSelection? {
        // Level 1: exact normalized playlist URI when observed.
        if (observation?.playlistUri != null) {
            val observedUri = normalizeUri(observation.playlistUri)
            audioRenditions.firstOrNull { normalizeUri(it.uri) == observedUri }
                ?.let { return HlsMediaSelection.Audio(it) }
            muxedVariants.firstOrNull { normalizeUri(it.uri) == observedUri }
                ?.let { return HlsMediaSelection.Muxed(it) }
        }

        // Levels 2-6 apply only when audio renditions exist.
        if (audioRenditions.isNotEmpty()) {
            // Level 2: group/name/language match.
            if (observation?.audioGroupId != null || observation?.renditionName != null) {
                audioRenditions.firstOrNull { rend ->
                    matchesGroup(rend, observation) &&
                        matchesName(rend, observation) &&
                        matchesLanguage(rend, observation)
                }?.let { return HlsMediaSelection.Audio(it) }
            }

            // Level 3: language/label/channels/codec match.
            if (observation?.language != null) {
                audioRenditions.firstOrNull { rend ->
                    matchesLanguage(rend, observation)
                }?.let { return HlsMediaSelection.Audio(it) }
            }

            // Level 4: DEFAULT=YES compatible rendition.
            audioRenditions.firstOrNull { it.isDefault }?.let { return HlsMediaSelection.Audio(it) }

            // Level 5: AUTOSELECT=YES compatible rendition.
            audioRenditions.firstOrNull { it.isAutoselect }?.let { return HlsMediaSelection.Audio(it) }

            // Level 6: first compatible URI-bearing rendition.
            audioRenditions.firstOrNull()?.let { return HlsMediaSelection.Audio(it) }
        }

        // Level 7: muxed-audio variant nearest observed bitrate.
        if (observation?.bitrate != null && muxedVariants.isNotEmpty()) {
            val observedBitrate = observation.bitrate.toLong()
            return HlsMediaSelection.Muxed(
                muxedVariants.minByOrNull { variant ->
                    val bw = variant.bandwidth ?: Long.MAX_VALUE
                    val diff = (bw - observedBitrate).let { if (it < 0) -it else it }
                    diff
                } ?: muxedVariants.first(),
            )
        }

        // Level 8: lowest-bandwidth compatible muxed-audio variant.
        if (muxedVariants.isNotEmpty()) {
            return HlsMediaSelection.Muxed(
                muxedVariants.filter { it.bandwidth != null }
                    .minByOrNull { it.bandwidth!! }
                    ?: muxedVariants.first(),
            )
        }

        return null
    }

    private fun selectRetry(
        audioRenditions: List<HlsAudioRendition>,
        muxedVariants: List<HlsVariant>,
        primary: HlsMediaSelection,
        observation: HlsAudioTrackObservation?,
    ): HlsMediaSelection? {
        val primaryUri = primary.playlistUri

        when (primary) {
            is HlsMediaSelection.Audio -> {
                // Try next best audio rendition (not the primary).
                val otherAudio = audioRenditions.filter { it.uri != primaryUri }
                if (otherAudio.isNotEmpty()) {
                    // Pick by same priority order among remaining renditions.
                    otherAudio.firstOrNull { it.isDefault }
                        ?: otherAudio.firstOrNull { it.isAutoselect }
                        ?: otherAudio.firstOrNull()
                }?.let { return HlsMediaSelection.Audio(it) }

                // Fall back to muxed variant if available.
                if (muxedVariants.isNotEmpty()) {
                    val nearest = selectNearestMuxed(muxedVariants, observation)
                    return HlsMediaSelection.Muxed(nearest)
                }
            }

            is HlsMediaSelection.Muxed -> {
                // Try audio renditions first.
                if (audioRenditions.isNotEmpty()) {
                    val audioPick = audioRenditions.firstOrNull { it.isDefault }
                        ?: audioRenditions.firstOrNull { it.isAutoselect }
                        ?: audioRenditions.firstOrNull()
                    if (audioPick != null) return HlsMediaSelection.Audio(audioPick)
                }

                // Fall back to a different muxed variant.
                val otherVariants = muxedVariants.filter { it.uri != primaryUri }
                if (otherVariants.isNotEmpty()) {
                    val nearest = selectNearestMuxed(otherVariants, observation)
                    return HlsMediaSelection.Muxed(nearest)
                }
            }
        }

        return null
    }

    private fun selectNearestMuxed(
        variants: List<HlsVariant>,
        observation: HlsAudioTrackObservation?,
    ): HlsVariant {
        if (observation?.bitrate != null) {
            val observedBitrate = observation.bitrate.toLong()
            return variants.minByOrNull { variant ->
                val bw = variant.bandwidth ?: Long.MAX_VALUE
                val diff = (bw - observedBitrate).let { if (it < 0) -it else it }
                diff
            } ?: variants.first()
        }
        return variants.filter { it.bandwidth != null }
            .minByOrNull { it.bandwidth!! }
            ?: variants.first()
    }

    private fun findSelectionByUri(
        audioRenditions: List<HlsAudioRendition>,
        muxedVariants: List<HlsVariant>,
        uri: String,
    ): HlsMediaSelection? {
        val normalized = normalizeUri(uri)
        audioRenditions.firstOrNull { normalizeUri(it.uri) == normalized }
            ?.let { return HlsMediaSelection.Audio(it) }
        muxedVariants.firstOrNull { normalizeUri(it.uri) == normalized }
            ?.let { return HlsMediaSelection.Muxed(it) }
        return null
    }

    private fun matchesGroup(rend: HlsAudioRendition, obs: HlsAudioTrackObservation?): Boolean {
        val groupId = obs?.audioGroupId ?: return true
        return rend.groupId.equals(groupId, ignoreCase = true)
    }

    private fun matchesName(rend: HlsAudioRendition, obs: HlsAudioTrackObservation?): Boolean {
        val name = obs?.renditionName ?: return true
        return rend.name.equals(name, ignoreCase = true)
    }

    private fun matchesLanguage(rend: HlsAudioRendition, obs: HlsAudioTrackObservation?): Boolean {
        val lang = obs?.language ?: return true
        return rend.language?.equals(lang, ignoreCase = true) == true
    }

    /**
     * Normalizes a URI for comparison: strips fragment, lowercases scheme and host,
     * keeps query parameters.
     */
    private fun normalizeUri(uri: String): String = try {
        val parsed = URI(uri)
        URI(
            parsed.scheme?.lowercase(),
            parsed.userInfo,
            parsed.host?.lowercase(),
            parsed.port,
            parsed.path,
            parsed.rawQuery,
            null,
        ).toString()
    } catch (_: Exception) {
        uri
    }
}
