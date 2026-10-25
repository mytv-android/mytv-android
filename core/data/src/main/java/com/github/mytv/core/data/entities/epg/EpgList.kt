package com.github.mytv.core.data.entities.epg

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.Epg.Companion.recentProgramme
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.LruMutableCache
import java.util.IdentityHashMap
import kotlin.time.measureTimedValue

/**
 * 频道节目单列表
 */
@Serializable
@Immutable
data class EpgList(
    val value: List<Epg> = emptyList(),
) : List<Epg> by value {
    // A background reader of an older snapshot must not repopulate the current snapshot's cache.
    @kotlinx.serialization.Transient
    private val cacheIdentity = Any()

    /**
     * epgID / 频道名 -> 候选节目单。
     *
     * 合并多个源后同一个 id 可能指代不同频道，所以是多值索引，由 [match] 二次裁决。
     */
    private val matchIndex: Map<String, List<Epg>> by lazy {
        val map = mutableMapOf<String, MutableList<Epg>>()
        fun put(key: String, epg: Epg) {
            if (key.isEmpty()) return
            val candidates = map.getOrPut(key.lowercase()) { mutableListOf() }
            if (candidates.none { it === epg }) candidates.add(epg)
        }
        for (epg in value) {
            put(epg.id, epg)
            for (name in epg.channelList) {
                put(name, epg)
            }
        }
        map
    }

    companion object {
        private val log = Logger.create("EpgList")
        private data class MatchKey(val snapshot: Any, val standardName: String, val displayName: String, val epgId: String, val epgName: String)
        private val matchCache = LruMutableCache<MatchKey, Epg>(64)

        fun EpgList.recentProgramme(channel: Channel, epgSourceFollowIptv: Boolean = false): EpgProgrammeRecent? {
            if (isEmpty()) return null

            return match(channel, epgSourceFollowIptv)?.recentProgramme()
        }

        /**
         * 同一个 key 命中多个候选时（多个节目单源用同一个 id 指代不同频道），
         * 用频道名二次裁决；名字都对不上时取第一个，与合并前的行为保持一致。
         */
        private fun List<Epg>.pick(channel: Channel): Epg? {
            if (size <= 1) return firstOrNull()
            return firstOrNull { epg ->
                epg.channelList.any { name ->
                    name.equals(channel.epgName, ignoreCase = true) ||
                        name.equals(channel.standardName, ignoreCase = true) ||
                        name.equals(channel.name, ignoreCase = true)
                }
            } ?: first()
        }

        fun EpgList.match(channel: Channel, epgSourceFollowIptv: Boolean = false): Epg? {
            if (isEmpty()) return null
            val epgID = channel.epgID
            val epgName = channel.epgName
            val standardName = channel.standardName
            val displayName = channel.name

            // Indexed lookups by epgID/epgName bypass the standardName-keyed cache.
            if (epgID.isNotEmpty()) matchIndex[epgID.lowercase()]?.let { return it.pick(channel) }
            if (epgName.isNotEmpty()) matchIndex[epgName.lowercase()]?.let { return it.pick(channel) }

            return matchCache.getOrPut(MatchKey(cacheIdentity, standardName, displayName, epgID, epgName)) {
                val t = measureTimedValue {
                    matchIndex[standardName.lowercase()]?.pick(channel)
                        ?: matchIndex[displayName.lowercase()]?.pick(channel)
                        ?: firstOrNull { epg ->
                            epg.id.equals(epgID, ignoreCase = true) ||
                            epg.channelList.any { it.equals(epgName, ignoreCase = true)
                                            || it.equals(standardName, ignoreCase = true)
                                            || it.equals(displayName, ignoreCase = true) }
                        } ?: Epg()
                }
                log.v("match(${matchCache.size()}): standardName:${standardName}, epgID:${epgID}, epgName:${epgName}, displayName:${displayName}", null, t.duration)

                t.value
            }
        }

        fun clearCache() {
            matchCache.evictAll()
        }

        fun EpgList.filterByChannelKeys(channelKeys: Set<String>): EpgList {
            val normalizedKeys = channelKeys.asSequence()
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet()
            if (normalizedKeys.isEmpty()) return EpgList()

            return EpgList(filter { epg ->
                epg.id.trim().lowercase() in normalizedKeys ||
                    epg.channelList.any { it.trim().lowercase() in normalizedKeys }
            })
        }

        fun example(channelList: ChannelList): EpgList {
            return EpgList(channelList.map(Epg.Companion::example))
        }

        /**
         * 合并多个节目单源，并记录合并视图里每个条目来自哪个源（见 [MergedEpgList]）。
         *
         * 合并键是 (epgId, 频道名)：id 相同且频道名有交集才视为同一频道，节目列表取并集，
         * 归属保留第一个贡献者；id 相同但名字完全不相交（两个源用同一个 id 指代不同频道）
         * 时各自保留为独立条目，由 [match] 按频道名裁决。
         *
         * 合并后的节目列表按 startAt 排序并按 startAt 去重 —— [Epg.recentProgramme] 依赖
         * 有序列表做二分查找，直接拼接两个源会破坏这个前提。
         */
        fun mergeWithSources(sources: List<Pair<EpgSource, EpgList>>): MergedEpgList {
            val mergedList = mutableListOf<Epg>()
            // 小写 epgId -> mergedList 中同 id 条目的下标
            val indexById = mutableMapOf<String, MutableList<Int>>()
            val sourceByEpg = IdentityHashMap<Epg, EpgSource>()

            for ((source, epgList) in sources) {
                for (epg in epgList) {
                    val existingIndex = indexById[epg.id.lowercase()]
                        ?.firstOrNull { index -> mergedList[index].channelList.overlapsNames(epg.channelList) }

                    if (existingIndex == null) {
                        indexById.getOrPut(epg.id.lowercase()) { mutableListOf() }.add(mergedList.size)
                        mergedList.add(epg)
                        sourceByEpg[epg] = source
                    } else {
                        val existingEpg = mergedList[existingIndex]
                        val mergedEpg = existingEpg.copy(
                            channelList = (existingEpg.channelList + epg.channelList).distinct(),
                            logo = existingEpg.logo ?: epg.logo,
                            programmeList = EpgProgrammeList(
                                (existingEpg.programmeList + epg.programmeList)
                                    .sortedBy { it.startAt }
                                    .distinctBy { it.startAt }
                            ),
                        )
                        val owner = sourceByEpg.remove(existingEpg) ?: source
                        sourceByEpg[mergedEpg] = owner
                        mergedList[existingIndex] = mergedEpg
                    }
                }
            }
            return MergedEpgList(EpgList(mergedList), sourceByEpg)
        }

        /**
         * 两个频道名列表是否有交集（忽略大小写与首尾空白）。
         * 任一方为空时视为有交集：缺少名字信息时退回「同 id 即同频道」的旧行为。
         */
        private fun List<String>.overlapsNames(other: List<String>): Boolean {
            if (isEmpty() || other.isEmpty()) return true
            val otherNames = other.asSequence().map { it.trim().lowercase() }.toHashSet()
            return any { it.trim().lowercase() in otherNames }
        }

        private val semaphore = Semaphore(5)
        suspend fun <T> action(action: () -> T): T {
            return semaphore.withPermit {
                withContext(Dispatchers.Default) { action() }
            }
        }
    }
}
