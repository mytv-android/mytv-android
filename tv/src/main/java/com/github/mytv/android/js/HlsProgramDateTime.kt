package com.github.mytv.android.js

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 直播清单注入 PDT 用的会话锚点：末片结束时刻（epoch ms）与会话内最后一个分片序号 */
internal class PdtAnchor {
    var endMs: Long = -1
    var lastSeq: Long = -1
}

/**
 * 给直播媒体清单补 `#EXT-X-PROGRAM-DATE-TIME`。
 *
 * VLC 3 的 HLS 解复用器只对**没有 PDT** 的直播清单启用「相对时间合并」：刷新清单时
 * 若上游媒体序号比上次多出不止一个分片（换窗、重新解析、网络抖动都会），
 * `SegmentList::updateWith` 会用从未被赋值的 duration 补序号空洞，`assert(duration)`
 * 直接 SIGABRT（本机 3.0.24 构建未关 assert，见 SegmentList.cpp:133）。
 * 带 PDT 后 VLC 改走绝对时间整表替换分支（SegmentList.cpp 的 `!b_restamp` 分支），
 * 不再做序号推演，这条崩溃路径就不存在了。
 *
 * 时间锚点按媒体序号推进而不是每次取 `now`：清单没前进时同一分片的时间戳保持不变，
 * 前进时只按新增分片的 EXTINF 累加，Media3 用 PDT 计算窗口起点时不会抖动。
 * 序号回退（换源）或跨度超过窗口（长时间停顿）时按当前时刻重新锚定。
 *
 * 点播（ENDLIST / PLAYLIST-TYPE:VOD）、主清单、上游已带 PDT 的清单原样返回。
 * 没有 MEDIA-SEQUENCE 的直播清单无法稳定锚定，按当前时刻补一次（这类清单很少见）。
 * FFmpeg 系（MPV/IJK/FS）的 HLS 解复用器不解析该标签；Media3 用它计算窗口起点，
 * 锚点与无 PDT 时的默认起播位置一致。
 */
internal fun injectProgramDateTimeIfLive(
    text: String,
    anchor: PdtAnchor,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (text.contains("#EXT-X-PROGRAM-DATE-TIME")) return text
    if (text.contains("#EXT-X-ENDLIST")) return text
    if (text.contains("#EXT-X-STREAM-INF")) return text
    if (text.contains("#EXT-X-PLAYLIST-TYPE:VOD")) return text

    var firstSeq: Long? = null
    val durations = ArrayList<Double>()
    text.lineSequence().forEach { line ->
        when {
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                firstSeq = line.substringAfter(':').trim().toLongOrNull() ?: return text
            }

            line.startsWith("#EXTINF:") -> {
                val seconds = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull()
                    ?: return text
                durations.add(seconds)
            }
        }
    }
    if (durations.isEmpty()) return text
    val totalSeconds = durations.sum()
    if (totalSeconds <= 0) return text

    val baseSeq = firstSeq
    val endMs = if (baseSeq == null) {
        nowMs
    } else {
        val lastSeq = baseSeq + durations.size - 1
        synchronized(anchor) {
            val prevEnd = anchor.endMs
            val prevLast = anchor.lastSeq
            val next = when {
                prevEnd < 0 || lastSeq < prevLast -> nowMs
                lastSeq == prevLast -> prevEnd
                // 新增分片都在本清单里：按它们的真实时长推进，清单没动时锚点保持不动
                lastSeq - prevLast <= durations.size -> {
                    var added = 0.0
                    durations.forEachIndexed { index, seconds ->
                        if (baseSeq + index > prevLast) added += seconds
                    }
                    if (added > 0) prevEnd + Math.round(added * 1000) else nowMs
                }

                else -> nowMs
            }
            anchor.endMs = next
            anchor.lastSeq = lastSeq
            next
        }
    }

    val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(endMs - Math.round(totalSeconds * 1000)))

    val out = StringBuilder(text.length + 64)
    var inserted = false
    text.lineSequence().forEach { line ->
        if (!inserted && line.startsWith("#EXTINF:")) {
            out.append("#EXT-X-PROGRAM-DATE-TIME:").append(stamp).append('\n')
            inserted = true
        }
        out.append(line).append('\n')
    }
    return out.toString()
}
