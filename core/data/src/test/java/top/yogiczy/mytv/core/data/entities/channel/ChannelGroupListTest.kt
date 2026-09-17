package top.yogiczy.mytv.core.data.entities.channel

import org.junit.Assert.assertEquals
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique

class ChannelGroupListTest {

    @Test
    fun channelListUnique_deduplicatesSameChannelAcrossGroups() {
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

        assertEquals(1, groupList.channelListUnique.size)
    }
}
