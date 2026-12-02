package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionList
import com.github.mytv.core.data.entities.channel.ChannelFusionSource
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import java.util.UUID

/**
 * 融合频道列表的纯函数操作：在目录里找台、钉线路、按订阅源对账、改名迁移、删源标失效、
 * 解析一路、生成展示用 Channel。
 *
 * - 每一路只认自己的订阅源（名 + 地址），不看当前源，也不按标准名找：标准名会把
 *   CCTV-5-UHD / CCTV-5-HD 当成一个台，可能把声音找成画面那一路；
 * - 不依赖 Configs / Android，订阅源列表、当前目录、读缓存都由调用方传入；
 * - 没有变化时一律返回原实例，调用方据此跳过 SP 写入与重组。
 */
object FusionListOps {
    fun newId(): String = UUID.randomUUID().toString()

    fun find(list: List<ChannelFusion>, id: String): ChannelFusion? = list.firstOrNull { it.id == id }

    /** 展示用 Channel 是不是融合频道（线路带 fusionId，见 [toDisplayChannel]）；是就返回融合频道 id */
    fun fusionIdOf(channel: Channel): String? = channel.lineList.firstOrNull()?.fusionId

    fun add(list: ChannelFusionList, fusion: ChannelFusion): ChannelFusionList = ChannelFusionList(list + fusion)

    /** 按 id 原位替换；找不到时返回原列表 */
    fun update(list: ChannelFusionList, fusion: ChannelFusion): ChannelFusionList {
        val index = list.indexOfFirst { it.id == fusion.id }
        if (index < 0 || list[index] === fusion) return list
        return ChannelFusionList(list.toMutableList().apply { set(index, fusion) })
    }

    fun remove(list: ChannelFusionList, id: String): ChannelFusionList {
        val kept = list.filterNot { it.id == id }
        return if (kept.size == list.size) list else ChannelFusionList(kept)
    }

    /** 这一路是否来自订阅源 [name] + [url]（同 IptvSourceRef；聚合配置地址为空，等于只按名） */
    fun isFromSource(source: ChannelFusionSource, name: String, url: String): Boolean =
        source.iptvSourceName == name && source.iptvSourceUrl == url

    /**
     * 在目录里找这一路的台：同分组同名 → 同名（任意分组）→ 含钉住线路地址的台。
     * 地址先精确比；token 常变，再去掉查询参数比，但只在能认出唯一一个台时采信
     * （`live.php?id=xx` 这类脚本源去掉查询参数后每个台都一样）。不按标准名找。
     */
    fun findChannel(source: ChannelFusionSource, catalog: ChannelGroupList): Pair<ChannelGroup, Channel>? {
        val name = source.channel.name
        FavoriteListOps.findFirst(catalog) { group, candidate ->
            group.name == source.groupName && candidate.name == name
        }?.let { return it }
        FavoriteListOps.findFirst(catalog) { _, candidate -> candidate.name == name }?.let { return it }

        val pinned = source.lineUrl
        if (pinned.isEmpty()) return null
        FavoriteListOps.findFirst(catalog) { _, candidate ->
            candidate.lineList.any { it.url == pinned }
        }?.let { return it }

        val base = pinned.withoutQuery()
        var found: Pair<ChannelGroup, Channel>? = null
        for (group in catalog) {
            for (candidate in group.channelList) {
                if (candidate.lineList.none { it.url.withoutQuery() == base }) continue
                val current = found
                if (current == null) {
                    found = group to candidate
                } else if (current.second.name != candidate.name) {
                    // 同一个台出现在多个分组里不算歧义，不同的台才认不出来
                    return null
                }
            }
        }
        return found
    }

    /**
     * 在 [channel] 里定这一路钉住的线路：原来钉住的 [preferredUrl] 还在就保留（token 换了时认回新地址），
     * 否则取第一条不是 [avoidUrl]（另一路在用）的线路；全被跳过时退回第一条。
     */
    fun pinLine(channel: Channel, preferredUrl: String, avoidUrl: String?): String {
        val lines = channel.lineList
        if (lines.isEmpty()) return preferredUrl
        lineIndexOf(lines, preferredUrl).takeIf { it >= 0 }?.let { return lines[it].url }
        val avoidIdx = avoidUrl?.let { lineIndexOf(lines, it) } ?: -1
        return lines.filterIndexed { index, _ -> index != avoidIdx }.firstOrNull()?.url ?: lines.first().url
    }

    /**
     * 用订阅源 [sourceName] + [sourceUrl] 刚加载的目录对账引用它的每一路：
     * 找到就更新快照、分组、钉住的线路并清除失效；找不到就标失效、保留快照继续兜底。
     * 声音一路换线路时跳过画面一路钉住的地址，反之亦然。
     * 目录里一个频道都没有（订阅源这次返回了空列表）时不动，免得全部误判成失效。
     */
    fun refreshFromSource(
        list: ChannelFusionList,
        sourceName: String,
        sourceUrl: String,
        catalog: ChannelGroupList,
    ): ChannelFusionList {
        if (catalog.all { it.channelList.isEmpty() }) return list

        var changed = false
        val result = list.map { fusion ->
            val video = if (isFromSource(fusion.video, sourceName, sourceUrl)) {
                refreshSide(fusion.video, fusion.audio.lineUrl, catalog)
            } else fusion.video
            val audio = if (isFromSource(fusion.audio, sourceName, sourceUrl)) {
                refreshSide(fusion.audio, video.lineUrl, catalog)
            } else fusion.audio
            if (video === fusion.video && audio === fusion.audio) {
                fusion
            } else {
                changed = true
                fusion.copy(video = video, audio = audio)
            }
        }
        return if (changed) ChannelFusionList(result) else list
    }

    /** 订阅源改名 / 改地址：把指向旧「名 + 地址」的路改成新的 */
    fun migrateSourceRef(
        list: ChannelFusionList,
        oldName: String,
        oldUrl: String,
        newName: String,
        newUrl: String,
    ): ChannelFusionList {
        if (oldName == newName && oldUrl == newUrl) return list
        return mapSides(list) { side ->
            if (isFromSource(side, oldName, oldUrl)) {
                side.copy(iptvSourceName = newName, iptvSourceUrl = newUrl)
            } else side
        }
    }

    /** 订阅源被删：引用它的路标失效，快照还能播就继续播 */
    fun markSourceDeleted(list: ChannelFusionList, name: String, url: String): ChannelFusionList =
        mapSides(list) { side ->
            if (isFromSource(side, name, url) && !side.missing) side.copy(missing = true) else side
        }

    /**
     * 解析一路（播放、频道页展示时）：先在它自己的订阅源里找——是当前源就用 [currentCatalog]
     * （还没加载好时读缓存），否则用 [loadCached] 读那个源的缓存目录（不切源、不联网，聚合也行）；
     * 找不到台、没有缓存或源已被删都用快照。非当前源的线路写入那个源的代理
     * （播放端只会回落到当前源的代理）。不改 missing：失效只由订阅源加载完成时的对账判定。
     *
     * @param avoidUrl 另一路钉住的地址，这一路换线路时跳过
     * @param sources 订阅源列表，按「名 + 地址」找这一路的源
     * @param loadCached 读某个订阅源的缓存目录，调用方传 `IptvSourceLoader::loadCachedChannelGroupList`
     */
    suspend fun resolveSide(
        side: ChannelFusionSource,
        avoidUrl: String?,
        currentSource: IptvSource,
        currentCatalog: ChannelGroupList,
        sources: List<IptvSource>,
        loadCached: suspend (IptvSource) -> ChannelGroupList?,
    ): ChannelFusionSource =
        resolveSideWithGroup(side, avoidUrl, currentSource, currentCatalog, sources, loadCached).side

    /** [resolveSideWithGroup] 的结果：解析后的一路，连同台所在分组的分组级参数 */
    data class ResolvedSide(
        val side: ChannelFusionSource,
        /** 找到台时是那个分组的 [ChannelGroup.config]；用快照兜底（没缓存、找不到台、源已删）时为空 */
        val groupConfig: Map<String, String>,
    )

    /**
     * 同 [resolveSide]，另外带出台所在分组的分组级参数：声音一路来自它自己的订阅源和分组，
     * 线路级参数（HEADERS / HOST / SCRIPT…）和内核参数（DE）要按那个分组算，不能拿画面一路的。
     * 分组参数总开关由调用方判断。
     */
    suspend fun resolveSideWithGroup(
        side: ChannelFusionSource,
        avoidUrl: String?,
        currentSource: IptvSource,
        currentCatalog: ChannelGroupList,
        sources: List<IptvSource>,
        loadCached: suspend (IptvSource) -> ChannelGroupList?,
    ): ResolvedSide {
        val isCurrent = isFromSource(side, currentSource.name, currentSource.url)
        val source = if (isCurrent) currentSource else sources.firstOrNull { isFromSource(side, it.name, it.url) }
        val catalog = when {
            isCurrent && currentCatalog.any { it.channelList.isNotEmpty() } -> currentCatalog
            source != null -> loadCached(source)
            else -> null
        }
        val found = catalog?.let { findChannel(side, it) }
        val resolved = found?.let { (group, channel) ->
            side.copy(channel = channel, groupName = group.name, lineUrl = pinLine(channel, side.lineUrl, avoidUrl))
        } ?: side
        val groupConfig = found?.first?.config.orEmpty()
        if (isCurrent || source == null) return ResolvedSide(resolved, groupConfig)
        return ResolvedSide(
            resolved.copy(channel = resolved.channel.withInheritedProxy(source.httpProxy)),
            groupConfig,
        )
    }

    /**
     * 解析整个融合频道：先画面后声音，声音一路换线路时跳过画面解析后钉住的地址。
     * 两路来自同一个非当前源时只读一次缓存。
     */
    suspend fun resolve(
        fusion: ChannelFusion,
        currentSource: IptvSource,
        currentCatalog: ChannelGroupList,
        sources: List<IptvSource>,
        loadCached: suspend (IptvSource) -> ChannelGroupList?,
    ): ChannelFusion {
        val cache = HashMap<IptvSource, ChannelGroupList?>()
        val cachedLoader: suspend (IptvSource) -> ChannelGroupList? = { source ->
            if (cache.containsKey(source)) cache[source] else loadCached(source).also { cache[source] = it }
        }
        val video = resolveSide(
            fusion.video, fusion.audio.lineUrl, currentSource, currentCatalog, sources, cachedLoader,
        )
        val audio = resolveSide(
            fusion.audio, video.lineUrl, currentSource, currentCatalog, sources, cachedLoader,
        )
        return fusion.copy(video = video, audio = audio)
    }

    /**
     * 融合频道在列表里展示用的 Channel：台名（[ChannelFusion.name] 为空用画面源台名）、台标、
     * 频道号、节目单都取画面源；线路是画面源快照的线路，每条带上 fusionId，钉住的那条排第一。
     * 一期不支持回看 / 时移，线路上的回看信息清空。
     * hash 按新线路重算（含 fusionId），不会和画面源原频道、别的融合频道判成同一个台。
     */
    fun toDisplayChannel(fusion: ChannelFusion): Channel {
        val video = fusion.video.channel
        val lines = video.lineList.map {
            it.copy(fusionId = fusion.id, playbackType = null, playbackFormat = null)
        }
        val pinnedIdx = lineIndexOf(lines, fusion.video.lineUrl)
        val ordered = if (pinnedIdx > 0) {
            listOf(lines[pinnedIdx]) + lines.filterIndexed { index, _ -> index != pinnedIdx }
        } else lines
        return Channel(
            name = fusion.name.ifBlank { video.name },
            standardName = video.standardName,
            epgName = video.epgName,
            epgID = video.epgID,
            lineList = ChannelLineList(ordered),
            logo = video.logo,
            index = video.index,
            channelNumber = video.channelNumber,
        )
    }

    private fun refreshSide(
        side: ChannelFusionSource,
        avoidUrl: String,
        catalog: ChannelGroupList,
    ): ChannelFusionSource {
        val refreshed = findChannel(side, catalog)?.let { (group, channel) ->
            side.copy(
                channel = channel,
                groupName = group.name,
                lineUrl = pinLine(channel, side.lineUrl, avoidUrl),
                missing = false,
            )
        } ?: side.copy(missing = true)
        return if (refreshed.sameAs(side)) side else refreshed
    }

    /**
     * Channel 的 equals 只比 hash：聚合合并后的频道 hash 不含后来子源的线路，台标、节目单名也不在 hash 里，
     * 快照要连线路和这些元数据一起比，否则更新会被当成没变化。
     */
    private fun ChannelFusionSource.sameAs(other: ChannelFusionSource): Boolean =
        this == other &&
            channel.lineList == other.channel.lineList &&
            channel.standardName == other.channel.standardName &&
            channel.logo == other.channel.logo &&
            channel.epgName == other.channel.epgName &&
            channel.epgID == other.channel.epgID

    private inline fun mapSides(
        list: ChannelFusionList,
        transform: (ChannelFusionSource) -> ChannelFusionSource,
    ): ChannelFusionList {
        var changed = false
        val result = list.map { fusion ->
            val video = transform(fusion.video)
            val audio = transform(fusion.audio)
            if (video === fusion.video && audio === fusion.audio) {
                fusion
            } else {
                changed = true
                fusion.copy(video = video, audio = audio)
            }
        }
        return if (changed) ChannelFusionList(result) else list
    }

    /** 先按地址精确找；找不到再去掉查询参数找，但只在能认出唯一一条时采信 */
    private fun lineIndexOf(lines: List<ChannelLine>, url: String): Int {
        if (url.isEmpty()) return -1
        val exact = lines.indexOfFirst { it.url == url }
        if (exact >= 0) return exact
        val base = url.withoutQuery()
        return lines.withIndex().filter { it.value.url.withoutQuery() == base }.singleOrNull()?.index ?: -1
    }

    /** 去掉 `$线路名` 后缀与查询参数（token 常变） */
    private fun String.withoutQuery(): String = substringBefore('$').substringBefore('?')
}
