package top.yogiczy.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger

/**
 * m3u订阅源解析
 */
class StalkerPortalJsonParser : IptvParser {

    private val logger = Logger.create("StalkerPortalJsonParser")

    override fun isSupport(url: String, data: String): Boolean {
        return false
    }

    override suspend fun parse(data: String) =
        withContext(Dispatchers.Default) {
            val root = Globals.json.parseToJsonElement(data).jsonObject
            val groupRoot = root["groupName"]?.jsonObject
            val channelRoot = root["channel"]?.jsonObject
            // group
            var groupMapping  = emptyMap<String, String>()

            groupRoot.let{ root ->
                val dataArray = root?.get("js")?.jsonArray
                dataArray?.forEach { element ->
                    val item = element.jsonObject
                    val id = item["id"]?.jsonPrimitive?.contentOrNull ?: ""
                    val name = item["title"]?.jsonPrimitive?.contentOrNull ?: ""
                    groupMapping = groupMapping + mapOf(id to name )
                }
            }
            groupMapping = groupMapping.filterValues { it.isNotEmpty() }
            // channel
            val channelList = mutableListOf<IptvParser.ChannelItem>()
            var groupNameList = listOf<String>()
            channelRoot.let{ root->
                val js = root?.get("js")?.jsonObject
                val dataArray = js?.get("data")?.jsonArray
                dataArray?.forEach { element ->
                    val item = element.jsonObject
                    val rawName = item["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    val cmds = item?.get("cmds")?.jsonArray
                    val logo = item["logo"]?.jsonPrimitive?.contentOrNull ?: ""
                    val xmltvId = item["xmltv_id"]?.jsonPrimitive?.contentOrNull ?: ""
                    val tvgenreID = item["tv_genre_id"]?.jsonPrimitive?.contentOrNull ?: ""
                    val groupName = groupMapping[tvgenreID] ?: rawName
                    var addedChannel = IptvParser.ChannelItem(
                        name = rawName,
                        epgName = xmltvId.ifBlank { rawName },
                        epgID = xmltvId,
                        groupName = groupName,
                        url = "",
                        logo = logo,
                        httpUserAgent = null,
                        httpReferrer = null,
                        httpOrigin = null,
                        httpCookie = null,
                        playbackType = null,
                        playbackFormat = null,
                        hybridType = IptvParser.ChannelItem.HybridType.StalkerPortal,
                    )
                    cmds?.forEach { cmdElement ->
                        val cmdItem = cmdElement.jsonObject
                        val url = cmdItem["url"]?.jsonPrimitive?.contentOrNull
                        val id = cmdItem["id"]?.jsonPrimitive?.contentOrNull
                        id?.let {
                            addedChannel = addedChannel.copy(licenseKey = it)
                        }
                        url?.let {
                            var streamCmd = it
                            val ffmpegRegex = Regex("""(?i)^ffmpeg\s*(.*)""")
                            val match = ffmpegRegex.find(streamCmd)
                            if (match != null) {
                                streamCmd = match.groupValues[1].trim()
                            }
                            addedChannel = addedChannel.copy(url = streamCmd)
                            channelList.add(addedChannel)
                        }
                    }
                }
            }
            channelList
        }

}