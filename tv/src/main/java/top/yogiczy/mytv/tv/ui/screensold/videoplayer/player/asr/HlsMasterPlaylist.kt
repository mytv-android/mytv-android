package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

data class HlsVariant(
    val uri: String,
    val bandwidth: Long?,
    val averageBandwidth: Long?,
    val codecs: List<String>,
    val resolution: Pair<Int, Int>?,
    val audioGroupId: String?,
)

data class HlsAudioRendition(
    val groupId: String,
    val name: String,
    val language: String?,
    val uri: String?,
    val isDefault: Boolean,
    val isAutoselect: Boolean,
    val isForced: Boolean,
    val channels: Int?,
    val characteristics: List<String>,
)

data class HlsMasterPlaylist(
    val finalUri: String,
    val variants: List<HlsVariant>,
    val audioRenditions: List<HlsAudioRendition>,
    val independentSegments: Boolean,
)

sealed interface HlsMediaSelection {
    val playlistUri: String

    data class Muxed(
        val variant: HlsVariant,
    ) : HlsMediaSelection {
        override val playlistUri: String get() = variant.uri
    }

    data class Audio(
        val rendition: HlsAudioRendition,
    ) : HlsMediaSelection {
        override val playlistUri: String get() = rendition.uri!!
    }
}

data class HlsRenditionPlan(
    val primary: HlsMediaSelection,
    val retry: HlsMediaSelection?,
)
