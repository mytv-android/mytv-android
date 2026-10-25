package com.github.mytv.android.ui.screen.search

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.promeg.pinyinhelper.Pinyin

/** Prepared once per catalog/filter snapshot, never once per typed query. */
internal class ChannelSearchIndex(groups: ChannelGroupList, encrypted: Boolean, hiddenPatterns: Set<String>) {
    private class Entry(val channel: Channel, val name: String, val initials: String)

    private val entries: List<Entry> = buildList {
        val hidden = hiddenPatterns.map { it.toRegex() }
        for (group in groups) {
            if (encrypted && ENCRYPTED_GROUP.matches(group.name)) continue
            for (channel in group.channelList) {
                if (hidden.any { it.matches(channel.name) }) continue
                val initials = Pinyin.toPinyin(channel.name, ",").split(",")
                    .joinToString("") { it.firstOrNull()?.lowercase() ?: "" }
                add(Entry(channel, channel.name.lowercase(), initials))
            }
        }
    }

    fun search(keyword: String): ChannelList {
        if (keyword.isEmpty()) return ChannelList()
        val query = keyword.lowercase()
        val searchNames = query.any { it.code > 127 }
        return ChannelList(entries.filter {
            (if (searchNames) it.name else it.initials).contains(query)
        }.map { it.channel })
    }

    private companion object {
        val ENCRYPTED_GROUP = Regex(".*_\\d+$")
    }
}
