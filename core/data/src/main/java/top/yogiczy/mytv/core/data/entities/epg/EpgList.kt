package top.yogiczy.mytv.core.data.entities.epg

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.Epg.Companion.recentProgramme
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.LruMutableCache
import kotlin.time.measureTimedValue

/**
 * 频道节目单列表
 */
@Serializable
@Immutable
data class EpgList(
    val value: List<Epg> = emptyList(),
) : List<Epg> by value {

    private val matchIndex: Map<String, Epg> by lazy {
        val map = mutableMapOf<String, Epg>()
        for (epg in value) {
            map.putIfAbsent(epg.id.lowercase(), epg)
            for (name in epg.channelList) {
                map.putIfAbsent(name.lowercase(), epg)
            }
        }
        map
    }

    companion object {
        private val log = Logger.create("EpgList")
        private val matchCache = LruMutableCache<String, Epg>(64)

        fun EpgList.recentProgramme(channel: Channel, epgSourceFollowIptv: Boolean = false): EpgProgrammeRecent? {
            if (isEmpty()) return null

            return match(channel, epgSourceFollowIptv)?.recentProgramme()
        }

        fun EpgList.match(channel: Channel, epgSourceFollowIptv: Boolean = false): Epg? {
            if (isEmpty()) return null
            val epgID = channel.epgID
            val epgName = channel.epgName
            val standardName = channel.standardName
            val displayName = channel.name

            // Indexed lookups by epgID/epgName bypass the standardName-keyed cache.
            if (epgID.isNotEmpty()) matchIndex[epgID.lowercase()]?.let { return it }
            if (epgName.isNotEmpty()) matchIndex[epgName.lowercase()]?.let { return it }

            return matchCache.getOrPut(standardName) {
                val t = measureTimedValue {
                    matchIndex[standardName.lowercase()]
                        ?: matchIndex[displayName.lowercase()]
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

        fun merge(vararg epgLists: EpgList): EpgList {
            val mergedList = mutableListOf<Epg>()
            val epgMap = mutableMapOf<String, Epg>()
            for (epgList in epgLists) {
                for (epg in epgList) {
                    val existingEpg = epgMap[epg.id]
                    if (existingEpg == null) {
                        epgMap[epg.id] = epg
                    } else {
                        val mergedProgrammes = EpgProgrammeList(existingEpg.programmeList + epg.programmeList)
                        epgMap[epg.id] = existingEpg.copy(programmeList = mergedProgrammes)
                    }
                }
            }
            mergedList.addAll(epgMap.values)
            return EpgList(mergedList)
        }

        private val semaphore = Semaphore(5)
        suspend fun <T> action(action: () -> T): T {
            return semaphore.withPermit {
                withContext(Dispatchers.Default) { action() }
            }
        }
    }
}
