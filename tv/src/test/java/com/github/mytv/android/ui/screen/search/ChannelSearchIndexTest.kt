package com.github.mytv.android.ui.screen.search

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelSearchIndexTest {
    private val news = Channel(name = "新闻", hash = 1)
    private val hidden = Channel(name = "隐藏频道", hash = 2)
    private val locked = Channel(name = "加密新闻", hash = 3)
    private val groups = ChannelGroupList(listOf(
        ChannelGroup(name = "公开", channelList = ChannelList(listOf(news, hidden))),
        ChannelGroup(name = "加密_123", channelList = ChannelList(listOf(locked))),
    ))

    @Test
    fun preservesChineseAndInitialMatchingAcrossQueries() {
        val index = ChannelSearchIndex(groups, true, setOf("隐藏.*"))
        assertEquals(listOf(news), index.search("新闻").value)
        assertEquals(listOf(news), index.search("XW").value)
        assertTrue(index.search("").isEmpty())
        assertTrue(index.search("隐藏").isEmpty())
    }

    @Test
    fun includesEncryptedGroupsWhenDisabled() {
        val index = ChannelSearchIndex(groups, false, emptySet())
        assertEquals(listOf(news, locked), index.search("新闻").value)
    }
}
