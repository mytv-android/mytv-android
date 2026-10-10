package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.net.URI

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

sealed interface HlsMasterParseResult {
    data class Success(val playlist: HlsMasterPlaylist) : HlsMasterParseResult
    data class Rejected(val failure: HlsAheadFailure) : HlsMasterParseResult
    data object NotMaster : HlsMasterParseResult
}

sealed interface HlsMediaSelection {
    val playlistUri: String

    data class AlternateAudio(
        val rendition: HlsAudioRendition,
    ) : HlsMediaSelection {
        override val playlistUri: String get() = checkNotNull(rendition.uri)
    }

    data class MuxedVariant(
        val variant: HlsVariant,
    ) : HlsMediaSelection {
        override val playlistUri: String get() = variant.uri
    }
}

data class HlsRenditionPlan(
    val primary: HlsMediaSelection,
    val retry: HlsMediaSelection?,
)

internal object HlsUriNormalizer {
    fun normalize(uri: String): String {
        val withoutFragment = uri.substringBefore('#')
        return try {
            val parsed = URI(withoutFragment)
            if (parsed.scheme == null || parsed.rawAuthority == null) return withoutFragment

            buildString {
                append(parsed.scheme.lowercase())
                append("://")
                parsed.rawUserInfo?.let {
                    append(it)
                    append('@')
                }
                val host = parsed.host
                if (host == null) {
                    append(parsed.rawAuthority.lowercase())
                } else {
                    if (host.contains(':') && !host.startsWith('[')) append('[')
                    append(host.lowercase())
                    if (host.contains(':') && !host.startsWith('[')) append(']')
                    if (parsed.port >= 0) append(":${parsed.port}")
                }
                append(parsed.rawPath.orEmpty())
                parsed.rawQuery?.let {
                    append('?')
                    append(it)
                }
            }
        } catch (_: Exception) {
            withoutFragment
        }
    }
}
