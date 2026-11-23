package com.github.mytv.core.data.entities.channel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique

class ChannelGroupListTest {

    @Test
    fun channelListUnique_keepsSameChannelInDifferentGroups() {
        val sharedChannel = Channel(
            name = "CCTV13 新闻 HD",
            standardName = "CCTV13",
            epgName = "CCTV13 新闻 HD",
            lineList = ChannelLineList(
                listOf(ChannelLine(url = "https://example.com/live/cctv13.m3u8"))
            ),
            logo = "https://example.com/cctv13.png",
        )

        val groupList = ChannelGroupList(
            listOf(
                ChannelGroup(
                    name = "央视",
                    channelList = ChannelList(listOf(sharedChannel.copy(index = 0))),
                ),
                ChannelGroup(
                    name = "新闻",
                    channelList = ChannelList(listOf(sharedChannel.copy(index = 7))),
                ),
            )
        )

        // 不同分组的同名频道视为不同频道，各保留一条
        assertEquals(2, groupList.channelListUnique.size)
    }

    @Test
    fun channelListUnique_deduplicatesSameChannelWithinOneGroup() {
        val sharedChannel = Channel(
            name = "CCTV13 新闻 HD",
            standardName = "CCTV13",
            epgName = "CCTV13 新闻 HD",
            lineList = ChannelLineList(
                listOf(ChannelLine(url = "https://example.com/live/cctv13.m3u8"))
            ),
            logo = "https://example.com/cctv13.png",
        )

        val groupList = ChannelGroupList(
            listOf(
                ChannelGroup(
                    name = "央视",
                    channelList = ChannelList(
                        listOf(sharedChannel.copy(index = 0), sharedChannel.copy(index = 3))
                    ),
                ),
            )
        )

        // 同一分组内完全相同的频道仍只保留首次出现的那条
        assertEquals(1, groupList.channelListUnique.size)
        assertEquals(0, groupList.channelListUnique.single().index)
    }

    @Test
    fun withMetadata_preservesOrderAndLastEqualChannelIndex() {
        val shared = Channel(name = "Shared", hash = 42, channelNumber = 77)
        val first = Channel(name = "First", hash = 1)
        val last = Channel(name = "Last", hash = 2)
        val groups = ChannelGroupList(listOf(
            ChannelGroup(name = "A", channelList = ChannelList(listOf(first, shared))),
            ChannelGroup(name = "Empty"),
            ChannelGroup(name = "B", channelList = ChannelList(listOf(shared.copy(index = 9), last))),
        ))

        val actual = groups.withMetadata()

        assertEquals(listOf("A", "Empty", "B"), actual.map { it.name })
        assertEquals(listOf(listOf(0, 2), emptyList<Int>(), listOf(2, 3)),
            actual.map { group -> group.channelList.map { it.index } })
        assertEquals("77", actual[0].channelList[1].no)
        assertEquals(shared.hash, actual[0].channelList[1].hash)
        assertEquals(groups.map { it.hash }, actual.map { it.hash })
    }

    @Test
    fun withMetadata_handlesEmptyInput() {
        assertTrue(ChannelGroupList().withMetadata().isEmpty())
    }

    @Test
    fun withMetadata_visitsEachChannelTwiceRegardlessOfGroupCount() {
        for (groupCount in listOf(1, 15, 50)) {
            val channelsPerGroup = 20
            val total = groupCount * channelsPerGroup
            val lists = List(groupCount) { groupIndex ->
                CountingList(List(channelsPerGroup) { channelIndex ->
                    Channel(name = "Channel-$groupIndex-$channelIndex", hash = groupIndex * channelsPerGroup + channelIndex)
                })
            }
            val groups = ChannelGroupList(lists.mapIndexed { index, channels ->
                ChannelGroup(name = "Group-$index", channelList = ChannelList(channels))
            })
            lists.forEach { it.reads = 0 }

            val result = groups.withMetadata()

            // One pass builds the shared index; the other copies channels with their indices.
            assertEquals(total * 2, lists.sumOf { it.reads })
            assertEquals((0 until total).toList(), result.flatMap { group -> group.channelList.map { it.index } })
        }
    }

    private class CountingList<T>(private val items: List<T>) : AbstractList<T>() {
        var reads = 0
        override val size: Int get() = items.size
        override fun get(index: Int): T {
            reads++
            return items[index]
        }
    }
}
