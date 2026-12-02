package com.github.mytv.android.ui.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceType
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.iptv.AggregatedChannelMerger
import com.github.mytv.core.data.repositories.iptv.IptvRepository
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import java.io.File

/** 订阅源加载；后台边界包括 repository 构造、统计日志和聚合收尾，不减少它们的总工作量。 */
object IptvSourceLoader {
    private val log = Logger.create("IptvSourceLoader")

    fun resolveAggregateSubSources(source: IptvSource): List<IptvSource> {
        val sources = Configs.iptvSourceList
        return source.aggregateSources.mapNotNull { ref ->
            sources.firstOrNull {
                it.name == ref.name && it.url == ref.url && !it.isAggregate && it != source
            }
        }.distinctBy { it.name to it.url }
    }

    fun previewRequest(source: IptvSource, cacheTime: Long) = IptvSourcePreviewRequest(
        source = source,
        cacheTime = cacheTime,
        channelAlias = Configs.iptvChannelNameAlias,
        globalProxy = Configs.videoPlayerProxy,
        proxyRules = SP.getString(Configs.KEY.VIDEO_PLAYER_PROXY_RULE_LIST.name, ""),
    )

    suspend fun loadPreview(
        request: IptvSourcePreviewRequest,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): IptvSourcePreview = withContext(ioDispatcher) {
        val inputs = previewRequest(request.source, request.cacheTime)
        if (request.source.isAggregate) {
            // 聚合子源可能被编辑/删除；本轮不签发聚合快照，提交时按最新引用重新加载。
            IptvSourcePreview(loadChannelGroupList(request.source, request.cacheTime, ioDispatcher), request)
        } else {
            val loaded = IptvRepository(request.source, ioDispatcher).loadChannelGroupList(request.cacheTime)
            val snapshot = loaded.snapshot.takeIf {
                inputs == previewRequest(request.source, request.cacheTime) &&
                    Configs.iptvSourceList.any { it == request.source }
            }
            IptvSourcePreview(loaded.channels, inputs, snapshot)
        }
    }

    suspend fun loadForCommit(
        source: IptvSource,
        cacheTime: Long,
        preview: IptvSourcePreview?,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): ChannelGroupList = withContext(ioDispatcher) {
        currentCoroutineContext().ensureActive()
        val snapshot = preview?.takeSnapshot()
        if (snapshot != null && preview != null &&
            preview.matches(previewRequest(source, cacheTime), Configs.iptvSourceList)
        ) {
            val channels = IptvRepository(source, ioDispatcher).loadForCommit(cacheTime, snapshot)
            // 等文件锁/隔离线路期间也可能收到面板配置更新；发布前再核对一次。
            if (preview.matches(previewRequest(source, Configs.iptvSourceCacheTime), Configs.iptvSourceList)) {
                return@withContext channels
            }
        }
        loadChannelGroupList(source, cacheTime, ioDispatcher)
    }

    suspend fun loadChannelGroupList(
        source: IptvSource,
        cacheTime: Long,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): ChannelGroupList = withContext(ioDispatcher) {
        currentCoroutineContext().ensureActive()
        if (!source.isAggregate) return@withContext IptvRepository(source, ioDispatcher).getChannelGroupList(cacheTime)

        val subSources = resolveAggregateSubSources(source)
        if (subSources.isEmpty()) throw IllegalStateException("聚合配置未包含可用的订阅源")
        val results = subSources.map { subSource ->
            async {
                try {
                    Result.success(IptvRepository(subSource, ioDispatcher).getChannelGroupList(cacheTime)
                        .withInheritedProxy(subSource.httpProxy))
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    log.w("聚合配置（${source.name}）加载子源（${subSource.name}）失败，跳过", ex)
                    Result.failure<ChannelGroupList>(ex)
                }
            }
        }.awaitAll()
        currentCoroutineContext().ensureActive()
        val loaded = subSources.zip(results).mapNotNull { (subSource, result) ->
            result.getOrNull()?.let { subSource.name to it }
        }
        if (loaded.isEmpty()) {
            throw results.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: IllegalStateException("聚合配置加载失败")
        }
        AggregatedChannelMerger.merge(loaded.map { it.second }, loaded.map { it.first })
            .also { currentCoroutineContext().ensureActive() }
    }

    suspend fun loadCachedChannelGroupList(source: IptvSource): ChannelGroupList? =
        withContext(Dispatchers.IO) {
            if (!source.isAggregate) return@withContext readChannelGroupListCache(source)
            val cached = resolveAggregateSubSources(source).mapNotNull { subSource ->
                currentCoroutineContext().ensureActive()
                readChannelGroupListCache(subSource)?.withInheritedProxy(subSource.httpProxy)
                    ?.let { subSource.name to it }
            }
            cached.takeIf { it.isNotEmpty() }
                ?.let { AggregatedChannelMerger.merge(it.map { pair -> pair.second }, it.map { pair -> pair.first }) }
        }

    suspend fun loadEpgSources(source: IptvSource): List<EpgSource> {
        if (!source.isAggregate) {
            return IptvRepository(source).getEpgUrls().map { EpgSource.fromIptvSource(source, it) }
        }
        return resolveAggregateSubSources(source).flatMap { subSource ->
            val urls = try {
                IptvRepository(subSource).getEpgUrls()
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Exception) {
                emptyList()
            }
            urls.map { EpgSource.fromIptvSource(subSource, it) }
        }.distinctBy { if (it.type == EpgSourceType.STALKER) "${it.name}|${it.url}" else it.url }
    }

    suspend fun clearCache(source: IptvSource) {
        if (!source.isAggregate) return IptvRepository(source).clearCache()
        resolveAggregateSubSources(source).forEach { IptvRepository(it).clearCache() }
    }

    private suspend fun readChannelGroupListCache(source: IptvSource): ChannelGroupList? {
        val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
        if (!jsonFile.exists() || jsonFile.length() == 0L) return null
        return try {
            currentCoroutineContext().ensureActive()
            Globals.json.decodeFromString<ChannelGroupList>(jsonFile.readText())
                .also { currentCoroutineContext().ensureActive() }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log.w("读取订阅源缓存失败（${source.name}）", ex)
            null
        }
    }

    private fun ChannelGroupList.withInheritedProxy(proxy: String?): ChannelGroupList {
        if (proxy.isNullOrBlank()) return this
        return ChannelGroupList(map { group ->
            group.copy(channelList = ChannelList(group.channelList.map { it.withInheritedProxy(proxy) }))
        })
    }
}

/**
 * 没写代理的线路补上来源订阅源的代理。播放端只会回落到当前源的代理，
 * 跨源取来的线路（聚合子源、融合频道非当前源的一路）要先写进线路里。
 */
internal fun Channel.withInheritedProxy(proxy: String?): Channel {
    if (proxy.isNullOrBlank()) return this
    return copy(lineList = ChannelLineList(lineList.map { line ->
        if (line.httpProxy.isNullOrBlank()) line.copy(httpProxy = proxy) else line
    }))
}
