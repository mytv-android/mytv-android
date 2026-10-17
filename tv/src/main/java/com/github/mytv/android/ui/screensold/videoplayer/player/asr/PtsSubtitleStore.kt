package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.SharedFlow
import java.util.TreeMap

class PtsSubtitleStore {
    /** 一条字幕：文本 + 结束 PTS + token 级绝对 PTS(非空时渲染走词级卡拉OK)。 */
    data class Entry(
        val text: String,
        val endPtsUs: Long = -1L,
        val tokens: List<AsrToken> = emptyList(),
    )

    private val map = TreeMap<Long, Entry>()

    fun put(ptsUs: Long, text: String, endPtsUs: Long = -1L, tokens: List<AsrToken> = emptyList()) {
        synchronized(map) {
            map[ptsUs] = Entry(text, endPtsUs, tokens)
            while (map.size > MAX_ENTRIES) map.pollFirstEntry()
        }
    }

    fun query(ptsUs: Long): String? = queryEntry(ptsUs)?.second?.text

    /** 返回 floorEntry 的 (key, entry)。调用方据 key 判断该字幕是否已过时，
     *  据 entry.tokens 决定是否走词级高亮渲染。 */
    fun queryEntry(ptsUs: Long): Pair<Long, Entry>? {
        synchronized(map) {
            val entry = map.floorEntry(ptsUs) ?: return null
            // 云端流式 ASR 的 partial 会反复刷新同一个锚点的 endPts；按锚点计时会把
            // 仍在持续更新的长句误删（30s 后字幕永久消失）。以最近一次已知结束位置计时。
            val freshUntilUs = maxOf(entry.key, entry.value.endPtsUs)
            if (ptsUs - freshUntilUs > EXPIRY_US) {
                map.remove(entry.key)
                return null
            }
            return entry.key to entry.value
        }
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }

    companion object {
        private const val MAX_ENTRIES = 200
        private const val EXPIRY_US = 30_000_000L // 30s
    }
}
