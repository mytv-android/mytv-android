package top.yogiczy.mytv.core.data.entities.channel

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * 频道分组
 */
@Immutable
@Serializable
data class ChannelGroup(
    /**
     * 分组名称
     */
    val name: String = "",

    /**
     * 频道列表
     */
    val channelList: ChannelList = ChannelList(),

    /**
     * 分组哈希值
     */
    val hash: Int = name.hashCode() * 31 + channelList.hashCode(),
) {
    companion object {
        val EXAMPLE = ChannelGroup(
            name = "频道分组",
            channelList = ChannelList.EXAMPLE,
        )
    }
    override fun hashCode(): Int {
        return hash
    }
}