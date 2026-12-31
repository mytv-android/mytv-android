package com.github.mytv.android
import java.lang.ref.WeakReference
import java.util.LinkedHashMap

/** Only hold the recent programme pair, never a channel graph, guide or Activity. */
object MenuCache {
    private const val CAPACITY = 128
    private class Entry(guide: Any, channel: Any, val value: Any, val from: Long, val until: Long) {
        val guide = WeakReference(guide)
        val channel = WeakReference(channel)
    }
    private val values = LinkedHashMap<Int, Entry>(CAPACITY, 0.75f, true)

    @JvmStatic @Synchronized
    fun read(guide: Any, channel: Any): Any? {
        val id = System.identityHashCode(channel)
        val item = values[id] ?: return null
        if (item.guide.get() !== guide || item.channel.get() !== channel) return null
        val now = System.currentTimeMillis()
        if (now < item.from || now >= item.until) {
            values.remove(id)
            return null
        }
        return item.value
    }

    @JvmStatic @Synchronized
    fun store(guide: Any, channel: Any, value: Any, from: Long, until: Long) {
        val now = System.currentTimeMillis()
        if (from > now || until <= now) return
        values[System.identityHashCode(channel)] = Entry(guide,channel,value,from,minOf(until,now+300_000L))
        if (values.size > CAPACITY) values.remove(values.keys.iterator().next())
    }
}
