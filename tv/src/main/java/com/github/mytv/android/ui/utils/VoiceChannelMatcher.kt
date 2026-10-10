package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.channel.Channel

/**
 * 夏杰语音换台的频道名匹配。先精确再包含，避免「CCTV1」误切到「CCTV10」。
 */
object VoiceChannelMatcher {
    fun match(keyword: String?, channels: List<Channel>): Channel? {
        val query = keyword?.trim().orEmpty()
        if (query.isEmpty() || channels.isEmpty()) return null
        return channels.firstOrNull { it.matchesExactly(query) }
            ?: channels.firstOrNull { it.matchesPartial(query) }
    }

    private fun Channel.matchesExactly(query: String): Boolean =
        name.equals(query, ignoreCase = true) ||
            standardName.equals(query, ignoreCase = true)

    private fun Channel.matchesPartial(query: String): Boolean =
        name.contains(query, ignoreCase = true) ||
            standardName.contains(query, ignoreCase = true)
}
