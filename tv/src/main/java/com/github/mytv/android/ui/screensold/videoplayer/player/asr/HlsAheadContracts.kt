package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/** Monotonically increasing identifier for a single ahead generation. */
@JvmInline
value class SourceGeneration(val value: Long)

/** Coarse lifecycle state of the ahead ASR pipeline. */
enum class AheadAsrState {
    DISABLED,
    STARTING_AHEAD,
    AHEAD_ACTIVE,
    FALLBACK_STARTING,
    FALLBACK_ACTIVE,
    UNAVAILABLE,
}

/** Snapshot of an audio track observation used for rendition selection. */
data class HlsAudioTrackObservation(
    val playlistUri: String? = null,
    val audioGroupId: String? = null,
    val renditionName: String? = null,
    val language: String? = null,
    val label: String? = null,
    val channelCount: Int? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val nativeTrackId: String? = null,
    val generation: Long,
)

/** Immutable snapshot of the state machine at a point in time. */
data class AheadStateSnapshot(
    val generation: SourceGeneration,
    val state: AheadAsrState,
    val fallbackStarted: Boolean,
)

/**
 * Typed failures for the ahead pipeline. Each failure explicitly declares
 * whether it is permanent (no retry within the same generation) or transient.
 */
sealed interface HlsAheadFailure {
    val isPermanent: Boolean
}

/** Encryption or DRM prevents ahead decoding; always permanent. */
data class EncryptionOrDrmFailure(val detail: String) : HlsAheadFailure {
    override val isPermanent: Boolean = true
}

/** Playlist feature (e.g. EXT-X-KEY rotation) prevents ahead decoding; always permanent. */
data class UnsupportedPlaylistFeatureFailure(val detail: String) : HlsAheadFailure {
    override val isPermanent: Boolean = true
}

/** No compatible audio rendition found; always permanent. */
data class NoCompatibleRenditionFailure(val detail: String) : HlsAheadFailure {
    override val isPermanent: Boolean = true
}

/** Media codec or format unsupported for ahead decoding; always permanent. */
data class UnsupportedMediaFailure(val detail: String) : HlsAheadFailure {
    override val isPermanent: Boolean = true
}

/** Transient condition (segment not yet available, etc.); not permanent. */
data class TransientNotReadyFailure(val detail: String) : HlsAheadFailure {
    override val isPermanent: Boolean = false
}

/** Network error during ahead fetch; permanence is configurable. */
data class AheadNetworkFailure(
    val detail: String,
    override val isPermanent: Boolean = false,
) : HlsAheadFailure

/** Decode error during ahead processing; permanence is configurable. */
data class AheadDecodeFailure(
    val detail: String,
    override val isPermanent: Boolean = false,
) : HlsAheadFailure
