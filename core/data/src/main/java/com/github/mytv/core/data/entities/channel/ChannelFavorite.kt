package com.github.mytv.core.data.entities.channel

import kotlinx.serialization.Serializable

@Serializable
data class ChannelFavorite(
    val channel: Channel,
    val iptvSourceName: String,
    val groupName: String,
    /** 来源订阅源刷新后找不到这个台 */
    val missing: Boolean = false,
) {
    companion object {
        fun ChannelFavorite.isSame(other: ChannelFavorite): Boolean {
            return iptvSourceName == other.iptvSourceName && groupName == other.groupName && channel.name == other.channel.name
        }
    }
}