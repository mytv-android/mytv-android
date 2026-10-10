package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.abs

class HlsRenditionSelector {
    fun select(
        master: HlsMasterPlaylist,
        observation: HlsAudioTrackObservation?,
        pinnedPlaylistUri: String?,
    ): HlsRenditionPlan? {
        val candidates = compatibleCandidates(master, observation)
        if (candidates.isEmpty()) return null

        val exactObserved = observation?.playlistUri?.let { observedUri ->
            candidates.firstOrNull { sameUri(it.selection.playlistUri, observedUri) }
        }
        val pinned = if (exactObserved == null && pinnedPlaylistUri != null) {
            candidates.firstOrNull { sameUri(it.selection.playlistUri, pinnedPlaylistUri) }
        } else {
            null
        }
        val primary = exactObserved ?: pinned ?: selectByPriority(candidates, observation) ?: return null
        val remaining = candidates.filterNot {
            sameUri(it.selection.playlistUri, primary.selection.playlistUri)
        }
        val retry = selectByPriority(remaining, observation)?.selection
        return HlsRenditionPlan(primary.selection, retry)
    }

    private fun compatibleCandidates(
        master: HlsMasterPlaylist,
        observation: HlsAudioTrackObservation?,
    ): List<Candidate> {
        val referencedGroups = master.variants.mapNotNull(HlsVariant::audioGroupId).toSet()
        val uriBearingGroups = master.audioRenditions
            .filter { it.uri != null }
            .map(HlsAudioRendition::groupId)
            .toSet()
        val external = master.audioRenditions.mapNotNull { rendition ->
            if (rendition.uri == null || rendition.groupId !in referencedGroups) return@mapNotNull null
            val groupVariants = master.variants.filter { it.audioGroupId == rendition.groupId }
            if (!isAudioCompatible(rendition, groupVariants, observation)) return@mapNotNull null
            Candidate(
                selection = HlsMediaSelection.AlternateAudio(rendition),
                rendition = rendition,
                variant = null,
            )
        }
        val muxed = master.variants.mapNotNull { variant ->
            if (variant.audioGroupId != null && variant.audioGroupId in uriBearingGroups) return@mapNotNull null
            if (!isMuxedCompatible(variant, observation)) return@mapNotNull null
            Candidate(
                selection = HlsMediaSelection.MuxedVariant(variant),
                rendition = null,
                variant = variant,
            )
        }
        return external + muxed
    }

    private fun isAudioCompatible(
        rendition: HlsAudioRendition,
        groupVariants: List<HlsVariant>,
        observation: HlsAudioTrackObservation?,
    ): Boolean {
        if (observation == null) return true
        if (conflicts(observation.audioGroupId, rendition.groupId)) return false
        if (conflicts(observation.renditionName, rendition.name)) return false
        if (conflicts(observation.label, rendition.name)) return false
        if (conflicts(observation.language, rendition.language)) return false
        if (observation.channelCount != null && rendition.channels != null &&
            observation.channelCount != rendition.channels
        ) {
            return false
        }
        val codecFamilies = groupVariants.flatMap(HlsVariant::codecs)
            .map(::codecFamily)
            .filter(String::isNotEmpty)
            .toSet()
        return codecCompatible(observation.codec, codecFamilies)
    }

    private fun isMuxedCompatible(
        variant: HlsVariant,
        observation: HlsAudioTrackObservation?,
    ): Boolean {
        if (observation == null) return true
        if (observation.audioGroupId != null && !variant.audioGroupId.equals(
                observation.audioGroupId,
                ignoreCase = true,
            )
        ) {
            return false
        }
        if (observation.renditionName != null || observation.label != null ||
            observation.language != null || observation.channelCount != null
        ) {
            return false
        }
        val codecFamilies = variant.codecs.map(::codecFamily).filter(String::isNotEmpty).toSet()
        return codecCompatible(observation.codec, codecFamilies)
    }

    private fun conflicts(observed: String?, candidate: String?): Boolean =
        observed != null && candidate != null && !candidate.equals(observed, ignoreCase = true)

    private fun codecCompatible(observed: String?, candidateFamilies: Set<String>): Boolean {
        if (observed == null || candidateFamilies.isEmpty()) return true
        return codecFamily(observed) in candidateFamilies
    }

    private fun selectByPriority(
        candidates: List<Candidate>,
        observation: HlsAudioTrackObservation?,
    ): Candidate? {
        if (candidates.isEmpty()) return null

        if (observation?.playlistUri != null) {
            candidates.firstOrNull { sameUri(it.selection.playlistUri, observation.playlistUri) }
                ?.let { return it }
        }

        if (observation != null && (
                observation.audioGroupId != null ||
                    observation.renditionName != null ||
                    observation.language != null
                )
        ) {
            candidates.firstOrNull { candidate ->
                val rendition = candidate.rendition ?: return@firstOrNull false
                matchesProvided(observation.audioGroupId, rendition.groupId) &&
                    matchesProvided(observation.renditionName, rendition.name) &&
                    matchesProvided(observation.language, rendition.language)
            }?.let { return it }
        }

        if (observation != null && hasTrackMetadata(observation)) {
            candidates.firstOrNull { it.rendition != null }?.let { return it }
        }

        candidates.firstOrNull { it.rendition?.isDefault == true }?.let { return it }
        candidates.firstOrNull { it.rendition?.isAutoselect == true }?.let { return it }
        candidates.firstOrNull { it.rendition != null }?.let { return it }

        val muxed = candidates.filter { it.variant != null }
        if (observation?.bitrate != null) {
            val observedBitrate = observation.bitrate.toLong()
            muxed.minWithOrNull(
                compareBy<Candidate> {
                    val bandwidth = effectiveBandwidth(checkNotNull(it.variant))
                    if (bandwidth == null) Long.MAX_VALUE else abs(bandwidth - observedBitrate)
                }.thenBy { effectiveBandwidth(checkNotNull(it.variant)) ?: Long.MAX_VALUE },
            )?.let { return it }
        }
        return muxed.minByOrNull { effectiveBandwidth(checkNotNull(it.variant)) ?: Long.MAX_VALUE }
    }

    private fun hasTrackMetadata(observation: HlsAudioTrackObservation): Boolean =
        observation.label != null ||
            observation.channelCount != null ||
            observation.codec != null

    private fun matchesProvided(observed: String?, candidate: String?): Boolean =
        observed == null || candidate == null || candidate.equals(observed, ignoreCase = true)

    private fun effectiveBandwidth(variant: HlsVariant): Long? =
        variant.averageBandwidth ?: variant.bandwidth

    private fun sameUri(first: String, second: String): Boolean =
        HlsUriNormalizer.normalize(first) == HlsUriNormalizer.normalize(second)

    private fun codecFamily(codec: String): String {
        val normalized = codec.trim().lowercase().substringBefore(';')
        return when {
            normalized == "mp3" || normalized == "audio/mpeg" || normalized.startsWith("mp4a.69") ||
                normalized.startsWith("mp4a.6b") -> "mp3"
            normalized == "aac" || normalized == "audio/aac" || normalized.startsWith("mp4a") -> "aac"
            normalized == "ac3" || normalized == "ac-3" || normalized == "audio/ac3" -> "ac3"
            normalized == "eac3" || normalized == "ec-3" || normalized == "audio/eac3" -> "eac3"
            normalized == "ac4" || normalized == "ac-4" || normalized == "audio/ac4" -> "ac4"
            normalized.startsWith("avc1") || normalized.startsWith("avc3") -> "avc"
            normalized.startsWith("hvc1") || normalized.startsWith("hev1") -> "hevc"
            else -> normalized.substringAfterLast('/')
        }
    }

    private data class Candidate(
        val selection: HlsMediaSelection,
        val rendition: HlsAudioRendition?,
        val variant: HlsVariant?,
    )
}
