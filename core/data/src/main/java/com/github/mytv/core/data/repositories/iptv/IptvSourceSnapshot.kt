package com.github.mytv.core.data.repositories.iptv

import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.FileCacheRepository.CacheVersion

/** 展示处理前的目录；只有 repository 在实际读取的锁内才能签发一次性凭据。 */
class IptvSourceSnapshot internal constructor(
    private val source: IptvSource,
    private val cacheTime: Long,
    private val cacheVersion: CacheVersion,
    private val rawVersion: CacheVersion,
    channels: ChannelGroupList,
) {
    private var channels: ChannelGroupList? = channels

    @Synchronized
    internal fun takeIfValid(
        source: IptvSource,
        cacheTime: Long,
        cacheVersion: CacheVersion?,
        rawVersion: CacheVersion?,
        now: Long,
    ): ChannelGroupList? {
        val result = channels ?: return null
        channels = null
        if (this.source != source || this.cacheTime != cacheTime || cacheTime <= 0L ||
            this.cacheVersion != cacheVersion || this.rawVersion != rawVersion ||
            now < this.cacheVersion.modifiedAt || now - this.cacheVersion.modifiedAt >= cacheTime ||
            this.rawVersion.modifiedAt > this.cacheVersion.modifiedAt
        ) return null

        // 预览频道可能立即交给播放器，proceedUrl 会被改写；交接副本不共享可变线路。
        return ChannelGroupList(result.map { group ->
            group.copy(
                config = group.config.toMap(),
                channelList = ChannelList(group.channelList.map { channel ->
                    channel.copy(lineList = ChannelLineList(channel.lineList.map { line ->
                        line.copy(proceedUrl = null, hosts = line.hosts.toMap())
                    }))
                }),
            )
        })
    }

    @Synchronized
    internal fun discard() {
        channels = null
    }

    internal companion object {
        fun supports(source: IptvSource): Boolean =
            source.sourceType == 0 && source.transformJs.isNullOrBlank() &&
                (source.url.startsWith("http://", true) || source.url.startsWith("https://", true)) &&
                source.protocol.orEmpty().lowercase() in setOf("", "auto", "http", "https")
    }
}

@kotlinx.serialization.Serializable
internal data class IptvCacheProvenance(
    val directory: CacheVersion,
    val raw: CacheVersion,
    val source: IptvSource,
)

class IptvChannelLoad(
    val channels: ChannelGroupList,
    val snapshot: IptvSourceSnapshot? = null,
)
