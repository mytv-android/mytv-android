package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.TreeMap

class TranslationSentenceStore {
    private val map = TreeMap<Long, String>()

    fun put(ptsUs: Long, text: String) {
        synchronized(map) {
            map[ptsUs] = text
            while (map.size > MAX_ENTRIES) map.pollFirstEntry()
        }
    }

    fun query(ptsUs: Long): String? {
        synchronized(map) {
            val entry = map.floorEntry(ptsUs) ?: return null
            if (ptsUs - entry.key > EXPIRY_US) {
                map.remove(entry.key)
                return null
            }
            return entry.value
        }
    }

    fun queryExact(ptsUs: Long): String? {
        synchronized(map) {
            return map[ptsUs]
        }
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }

    companion object {
        private const val MAX_ENTRIES = 200
        private const val EXPIRY_US = 60_000_000L // 60s
    }
}
