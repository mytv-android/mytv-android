package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.SharedFlow
import java.util.TreeMap

class PtsSubtitleStore {
    private val map = TreeMap<Long, String>()

    fun put(ptsUs: Long, text: String) {
        synchronized(map) {
            map[ptsUs] = text
            while (map.size > MAX_ENTRIES) map.pollFirstEntry()
        }
    }

    fun query(ptsUs: Long): String? = queryEntry(ptsUs)?.second

    /** 返回 floorEntry 的 (key, text)。调用方据 key 判断该字幕是否已过时。 */
    fun queryEntry(ptsUs: Long): Pair<Long, String>? {
        synchronized(map) {
            val entry = map.floorEntry(ptsUs) ?: return null
            if (ptsUs - entry.key > EXPIRY_US) {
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
