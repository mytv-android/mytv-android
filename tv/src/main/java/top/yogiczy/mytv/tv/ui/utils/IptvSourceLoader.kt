package top.yogiczy.mytv.tv.ui.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.repositories.iptv.AggregatedChannelMerger
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File

/**
 * 订阅源频道加载（聚合配置感知）
 *
 * 聚合配置自身不抓取内容：按引用解析各子源、逐个加载（单个失败自动跳过，全部失败才抛错），
 * 再合并同名频道为多线路；线路继承来源子源的代理，避免带代理的子源在聚合里播不了
 */
object IptvSourceLoader {
    private val log = Logger.create("IptvSourceLoader")

    /** 解析聚合配置引用的子源：按 name+url 从订阅源列表找回；跳过自身、聚合配置以及已被删除的源 */
    fun resolveAggregateSubSources(source: IptvSource): List<IptvSource> =
        source.aggregateSources
            .mapNotNull { ref ->
                Configs.iptvSourceList.firstOrNull {
                    it.name == ref.name && it.url == ref.url && !it.isAggregate && it != source
                }
            }
            .distinctBy { it.name to it.url }

    suspend fun loadChannelGroupList(source: IptvSource, cacheTime: Long): ChannelGroupList {
        if (!source.isAggregate) return IptvRepository(source).getChannelGroupList(cacheTime)

        val subSources = resolveAggregateSubSources(source)
        if (subSources.isEmpty()) throw IllegalStateException("聚合配置未包含可用的订阅源")

        val results = withContext(Dispatchers.IO) {
            subSources.map { subSource ->
                async {
                    runCatching {
                        IptvRepository(subSource).getChannelGroupList(cacheTime)
                            .withInheritedProxy(subSource.httpProxy)
                    }.onFailure {
                        log.w("聚合配置（${source.name}）加载子源（${subSource.name}）失败，跳过", it as? Exception)
                    }
                }
            }.awaitAll()
        }

        val loaded = results.mapNotNull { it.getOrNull() }
        if (loaded.isEmpty()) {
            throw results.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: IllegalStateException("聚合配置加载失败")
        }

        return AggregatedChannelMerger.merge(loaded)
    }

    /** 仅从本地缓存加载（聚合配置合并各子源缓存），无可用缓存返回 null */
    suspend fun loadCachedChannelGroupList(source: IptvSource): ChannelGroupList? =
        withContext(Dispatchers.IO) {
            if (!source.isAggregate) return@withContext readChannelGroupListCache(source)

            val cached = resolveAggregateSubSources(source).mapNotNull { subSource ->
                readChannelGroupListCache(subSource)?.withInheritedProxy(subSource.httpProxy)
            }
            cached.takeIf { it.isNotEmpty() }?.let { AggregatedChannelMerger.merge(it) }
        }

    /** 加载订阅源节目单地址；聚合配置汇总各子源的节目单地址（去重） */
    suspend fun loadEpgUrls(source: IptvSource): List<String> {
        if (!source.isAggregate) return IptvRepository(source).getEpgUrls()

        return resolveAggregateSubSources(source)
            .flatMap { subSource ->
                runCatching { IptvRepository(subSource).getEpgUrls() }.getOrDefault(emptyList())
            }
            .distinct()
    }

    /** 清理订阅源缓存；聚合配置清理各子源缓存 */
    suspend fun clearCache(source: IptvSource) {
        if (!source.isAggregate) return IptvRepository(source).clearCache()

        resolveAggregateSubSources(source).forEach { IptvRepository(it).clearCache() }
    }

    private fun readChannelGroupListCache(source: IptvSource): ChannelGroupList? {
        val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
        if (!jsonFile.exists() || jsonFile.length() == 0L) return null

        return runCatching { Globals.json.decodeFromString<ChannelGroupList>(jsonFile.readText()) }
            .onFailure { log.w("读取订阅源缓存失败（${source.name}）", it as? Exception) }
            .getOrNull()
    }

    private fun ChannelGroupList.withInheritedProxy(proxy: String?): ChannelGroupList {
        if (proxy.isNullOrBlank()) return this

        return ChannelGroupList(map { group ->
            group.copy(channelList = ChannelList(group.channelList.map { channel ->
                channel.copy(lineList = ChannelLineList(channel.lineList.map { line ->
                    if (line.httpProxy.isNullOrBlank()) line.copy(httpProxy = proxy) else line
                }))
            }))
        })
    }
}
