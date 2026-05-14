package top.yogiczy.mytv.core.data.repositories.epg

import android.util.Xml
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeList
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.Loggable
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.time.measureTimedValue

object EpgParser : Loggable("EpgParser") {
    private fun parseTime(time: String?): Long {
        val s = time?.trim() ?: return 0
        if (s.length < 14) return 0

        return runCatching {
            val format = if (s.contains(" ") || s.length > 14) {
                "yyyyMMddHHmmss Z"
            } else {
                "yyyyMMddHHmmss"
            }
            SimpleDateFormat(format, Locale.getDefault()).parse(s)?.time ?: 0
        }.getOrElse { 0 }
    }

    private data class ChannelItem(
        val id: String,
        val displayNames: MutableList<String> = mutableListOf(),
        var icon: String? = null,
    )

    private data class ProgrammeItem(
        val channel: String,
        val start: Long,
        val end: Long,
        val title: String,
        val description: String? = null,
    )

    private suspend fun parse(inputStream: InputStream) = withContext(Dispatchers.IO) {
        inputStream.use { stream ->
            val parser: XmlPullParser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(stream.reader(Charsets.UTF_8))

            val totalBytes = inputStream.available().toLong()
            var bytesRead: Long
            var lastLoggedProgress = 0

            var lastChannel: ChannelItem? = null
            var lastProgramme: ProgrammeItem? = null
            val channelList = mutableListOf<ChannelItem>()
            // 与 channelList 同步维护的 id 集合：programme 阶段需要按 channel id 过滤，
            // 用 HashSet 把 O(N) 线性查找降到 O(1)。大 EPG (5k 频道 × 100k programme) 单这一项就能省去数亿次字符串比较。
            val channelIdSet = HashSet<String>()
            val programmeList = mutableListOf<ProgrammeItem>()

            val currentLang = AppCompatDelegate.getApplicationLocales().get(0)

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                bytesRead = runCatching { totalBytes - stream.available().toLong() }.getOrDefault(0L)
                if (totalBytes > 0) {
                    val progress = (bytesRead.toDouble() / totalBytes * 100).toInt().coerceIn(0, 100)
                    if (progress / 10 > lastLoggedProgress / 10) {
                        lastLoggedProgress = progress
                        log.v("节目单xml解析进度：$progress%")
                    }
                }

                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "channel" -> {
                                parser.getAttributeValue(null, "id")?.let { id ->
                                    lastChannel = ChannelItem(id.trim())
                                }
                            }

                            "display-name" -> {
                                lastChannel?.let { ch ->
                                    runCatching {
                                        val displayName = parser.nextText().trim()
                                        val displayStandardName = ChannelAlias.standardChannelName(displayName)
                                        ch.displayNames.add(displayName)
                                        if (displayStandardName != displayName) {
                                            ch.displayNames.add(displayStandardName)
                                        }
                                    }
                                }
                            }

                            "logo", "icon" -> {
                                lastChannel?.let { ch ->
                                    parser.getAttributeValue(null, "src")?.let { src ->
                                        if (src.isNotBlank()) ch.icon = src
                                    }
                                }
                            }

                            "programme" -> {
                                runCatching {
                                    val channel = parser.getAttributeValue(null, "channel")
                                    if (channel != null && channel in channelIdSet) {
                                        val start = parser.getAttributeValue(null, "start")
                                        val stop = parser.getAttributeValue(null, "stop")
                                        lastProgramme = ProgrammeItem(
                                            channel = channel.trim(),
                                            start = parseTime(start),
                                            end = parseTime(stop),
                                            title = "",
                                            description = null
                                        )
                                    }
                                }
                            }
                            "title" -> {
                                val lang = parser.getAttributeValue(null, "zh")
                                val title = parser.nextText()
                                lastProgramme?.let {
                                    val preferred = !lang.isNullOrEmpty() && Locale.forLanguageTag(lang) == currentLang
                                    if (it.title.isEmpty() || preferred) {
                                        lastProgramme = it.copy(title = title)
                                    }
                                }
                                
                            }
                            "desc" -> {
                                val lang = parser.getAttributeValue(null, "zh")
                                val desc = parser.nextText()
                                if (desc.isNotEmpty() && desc.isNotBlank()) {
                                    lastProgramme?.let {
                                        val preferred = !lang.isNullOrEmpty() && Locale.forLanguageTag(lang) == currentLang
                                        if (it.description.isNullOrEmpty() || preferred) {
                                            lastProgramme = it.copy(description = desc)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        when (parser.name) {
                            "channel" -> {
                                lastChannel?.let {
                                    if (it.displayNames.isNotEmpty()) {
                                        channelList.add(it)
                                        channelIdSet.add(it.id)
                                    }
                                }
                                lastChannel = null
                            }
                            "programme" -> {
                                lastProgramme?.let {
                                    programmeList.add(it)
                                }
                                lastProgramme = null
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            val programmesByChannel = programmeList
                .groupBy { it.channel }
                .mapValues { (_, programmes) -> programmes.sortedBy { it.start } }
            EpgList(channelList.map { channel ->
                Epg(
                    id = channel.id,
                    channelList = channel.displayNames,
                    logo = channel.icon,
                    programmeList = EpgProgrammeList(
                        programmesByChannel[channel.id]?.map { programme ->
                            EpgProgramme(programme.start, programme.end, programme.title, programme.description)
                        } ?: emptyList()
                    ),
                )
            })
        }
    }

    suspend fun fromXml(inputStream: InputStream): EpgList {
        return runCatching {
            log.d("开始解析节目单xml...")
            val t = measureTimedValue { parse(inputStream) }
            log.i("节目单xml解析完成", null, t.duration)

            t.value
        }
            .onFailure { log.e("节目单xml解析失败", it) }
            .getOrThrow()
    }
}