package com.github.mytv.core.data.repositories.epg

import android.util.Xml
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.data.utils.Loggable
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.time.measureTimedValue

object EpgParser : Loggable("EpgParser") {
    /** 每份节目单建一个，只在单个解析线程内使用（SimpleDateFormat 非线程安全）。 */
    private class TimeParser {
        private val zoned by lazy(LazyThreadSafetyMode.NONE) {
            SimpleDateFormat("yyyyMMddHHmmss Z", Locale.getDefault())
        }
        private val local by lazy(LazyThreadSafetyMode.NONE) {
            SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
        }

        fun parse(time: String?): Long {
            val s = time?.trim() ?: return 0
            if (s.length < 14) return 0

            return runCatching {
                val format = if (s.contains(" ") || s.length > 14) zoned else local
                format.parse(s)?.time ?: 0
            }.getOrElse { 0 }
        }
    }

    private data class ChannelItem(
        val id: String,
        val displayNames: MutableList<String> = mutableListOf(),
        var icon: String? = null,
    )

    /** 标题/简介的首选语言：已设置的 App 语言，未设置时取系统语言。 */
    fun preferredLanguage(): String =
        (AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault()).language

    private data class ProgrammeItem(
        val channel: String,
        val start: Long,
        val end: Long,
        val title: String,
        val description: String? = null,
        val titlePreferred: Boolean = false,
        val descriptionPreferred: Boolean = false,
        val icon: String? = null,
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
            // programme 元素自身的深度：只认它的直接子元素 icon，rating/star-rating 里的徽标不算节目图。
            var programmeDepth = 0
            val channelList = mutableListOf<ChannelItem>()
            // 与 channelList 同步维护的 id 集合：programme 阶段需要按 channel id 过滤，
            // 用 HashSet 把 O(N) 线性查找降到 O(1)。大 EPG (5k 频道 × 100k programme) 单这一项就能省去数亿次字符串比较。
            val channelIdSet = HashSet<String>()
            val programmeList = mutableListOf<ProgrammeItem>()

            val timeParser = TimeParser()
            // 只比语言子标签：界面语言是 zh-Hans，节目单常写 lang="zh"/"zh-CN"，整 Locale 比较永远不相等。
            val preferredLanguage = EpgParser.preferredLanguage()
            val langMatches = HashMap<String, Boolean>()
            fun isPreferredLang(lang: String?): Boolean {
                if (lang.isNullOrEmpty()) return false
                return langMatches.getOrPut(lang) {
                    Locale.forLanguageTag(lang.replace('_', '-')).language == preferredLanguage
                }
            }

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
                                val programme = lastProgramme
                                if (programme != null) {
                                    // 节目内的 icon 是节目图：只取第一个非空 src，且从不改动频道台标。
                                    if (programme.icon == null && parser.depth == programmeDepth + 1) {
                                        parser.getAttributeValue(null, "src")?.trim()
                                            ?.takeIf { it.isNotEmpty() }
                                            ?.let { lastProgramme = programme.copy(icon = it) }
                                    }
                                } else {
                                    lastChannel?.let { ch ->
                                        parser.getAttributeValue(null, "src")?.let { src ->
                                            if (src.isNotBlank()) ch.icon = src
                                        }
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
                                            start = timeParser.parse(start),
                                            end = timeParser.parse(stop),
                                            title = "",
                                            description = null
                                        )
                                        programmeDepth = parser.depth
                                    }
                                }
                            }
                            "title" -> {
                                val preferred = isPreferredLang(parser.getAttributeValue(null, "lang"))
                                val title = parser.nextText()
                                lastProgramme?.let {
                                    if (it.title.isEmpty() || (preferred && !it.titlePreferred)) {
                                        lastProgramme = it.copy(title = title, titlePreferred = preferred)
                                    }
                                }
                                
                            }
                            "desc" -> {
                                val preferred = isPreferredLang(parser.getAttributeValue(null, "lang"))
                                val desc = parser.nextText()
                                if (desc.isNotEmpty() && desc.isNotBlank()) {
                                    lastProgramme?.let {
                                        if (it.description.isNullOrEmpty() || (preferred && !it.descriptionPreferred)) {
                                            lastProgramme = it.copy(description = desc, descriptionPreferred = preferred)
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
                        programmesByChannel[channel.id]?.let { programmes ->
                            val icons = dropChannelImages(channel.icon, programmes.map { it.icon })
                            programmes.mapIndexed { index, programme ->
                                EpgProgramme(
                                    programme.start,
                                    programme.end,
                                    programme.title,
                                    programme.description,
                                    icon = icons[index],
                                )
                            }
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

/**
 * 频道图不算节目图（与 Rust `parser.rs` 的 `drop_channel_images` 同一规则）：节目图等于频道台标，
 * 或该频道至少两个带图节目且全是同一张图（如 now TV 每个节目都挂频道图）时置空。
 *
 * @param icons 该频道各节目的节目图
 * @return 与 [icons] 按位置一一对应的节目图
 */
internal fun dropChannelImages(channelLogo: String?, icons: List<String?>): List<String?> {
    val withIcon = icons.filterNotNull()
    if (withIcon.isEmpty()) return icons
    val allSame = withIcon.size >= 2 && withIcon.all { it == withIcon[0] }
    val logo = channelLogo?.trim()
    return icons.map { icon -> if (allSame || icon == logo) null else icon }
}