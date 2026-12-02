package com.github.mytv.core.data.repositories.iptv

import org.junit.Assert.assertEquals
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList

class AggregatedChannelMergerTest {

    private fun groupList(vararg groups: Pair<String, List<Channel>>) = ChannelGroupList(
        groups.map { (name, channels) ->
            ChannelGroup(name = name, channelList = ChannelList(channels))
        }
    )

    private fun channel(
        name: String,
        standardName: String = name,
        urls: List<String> = listOf("https://example.com/$name.m3u8"),
        logo: String? = null,
        epgID: String = "",
    ) = Channel(
        name = name,
        standardName = standardName,
        epgID = epgID,
        lineList = ChannelLineList(urls.map { ChannelLine(url = it) }),
        logo = logo,
    )

    @Test
    fun merge_mergesSameStandardNameAcrossSources_inSourceOrder() {
        val sourceA = groupList("央视" to listOf(channel("CCTV1", urls = listOf("https://a/cctv1.m3u8"))))
        val sourceB = groupList("央视" to listOf(channel("CCTV-1 高清", standardName = "CCTV1", urls = listOf("https://b/cctv1.m3u8"))))

        val merged = AggregatedChannelMerger.merge(listOf(sourceA, sourceB))

        val mergedChannel = merged.single().channelList.single()
        assertEquals(listOf("https://a/cctv1.m3u8", "https://b/cctv1.m3u8"), mergedChannel.lineList.map { it.url })
    }

    @Test
    fun merge_keepsGroupOrderByFirstAppearance() {
        val sourceA = groupList("央视" to listOf(channel("CCTV1")), "卫视" to listOf(channel("湖南卫视")))
        val sourceB = groupList("新闻" to listOf(channel("CCTV13")), "央视" to listOf(channel("CCTV2")))

        val merged = AggregatedChannelMerger.merge(listOf(sourceA, sourceB))

        assertEquals(listOf("央视", "卫视", "新闻"), merged.map { it.name })
        assertEquals(listOf("CCTV1", "CCTV2"), merged.first().channelList.map { it.name })
    }

    @Test
    fun merge_sameChannelInDifferentGroups_mergesIntoFirstGroup() {
        val sourceA = groupList("体育" to listOf(channel("CCTV5", urls = listOf("https://a/cctv5.m3u8"))))
        val sourceB = groupList("高清" to listOf(channel("CCTV5", urls = listOf("https://b/cctv5.m3u8"))))

        val merged = AggregatedChannelMerger.merge(listOf(sourceA, sourceB))

        assertEquals(listOf("体育"), merged.map { it.name })
        assertEquals(2, merged.single().channelList.single().lineList.size)
    }

    @Test
    fun merge_deduplicatesSameUrlKeepingFirstSource() {
        val sourceA = groupList("央视" to listOf(channel("CCTV1", urls = listOf("https://same/cctv1.m3u8"))))
        val sourceB = groupList("央视" to listOf(channel("CCTV1", urls = listOf("https://same/cctv1.m3u8", "https://b/cctv1.m3u8"))))

        val merged = AggregatedChannelMerger.merge(listOf(sourceA, sourceB))

        assertEquals(listOf("https://same/cctv1.m3u8", "https://b/cctv1.m3u8"), merged.single().channelList.single().lineList.map { it.url })
    }

    @Test
    fun merge_fillsMissingMetadataFromLaterSource() {
        val sourceA = groupList("央视" to listOf(channel("CCTV1")))
        val sourceB = groupList("央视" to listOf(channel("CCTV1", logo = "https://b/logo.png", epgID = "cctv1-epg")))

        val merged = AggregatedChannelMerger.merge(listOf(sourceA, sourceB))

        val mergedChannel = merged.single().channelList.single()
        assertEquals("https://b/logo.png", mergedChannel.logo)
        assertEquals("cctv1-epg", mergedChannel.epgID)
        assertEquals("", mergedChannel.epgName)
    }

    @Test
    fun merge_singleSourceList_returnsSourceListUnchanged() {
        val sourceA = groupList("央视" to listOf(channel("CCTV1")))

        val merged = AggregatedChannelMerger.merge(listOf(sourceA))

        assertEquals(sourceA, merged)
    }

    @Test
    fun merge_recordsSubSourceNameOnEachLine_withoutAffectingUrlDedup() {
        val sourceA = groupList("央视" to listOf(channel("CCTV1", urls = listOf("https://same/cctv1.m3u8"))))
        val sourceB = groupList(
            "央视" to listOf(channel("CCTV1", urls = listOf("https://same/cctv1.m3u8", "https://b/cctv1.m3u8"))),
            "卫视" to listOf(channel("湖南卫视", urls = listOf("https://b/hunan.m3u8"))),
        )

        val merged = AggregatedChannelMerger.merge(listOf(sourceA, sourceB), listOf("家庭订阅", "备用线路"))

        val cctv1Lines = merged.first().channelList.single().lineList
        // 同地址只留先出现的子源那条，来源记的也是它
        assertEquals(listOf("https://same/cctv1.m3u8", "https://b/cctv1.m3u8"), cctv1Lines.map { it.url })
        assertEquals(listOf("家庭订阅", "备用线路"), cctv1Lines.map { it.subSourceName })
        assertEquals(listOf("备用线路"), merged[1].channelList.single().lineList.map { it.subSourceName })
    }

    @Test
    fun merge_singleLoadedSubSource_stillRecordsItsName() {
        val sourceB = groupList("央视" to listOf(channel("CCTV1", urls = listOf("https://b/cctv1.m3u8"))))

        val merged = AggregatedChannelMerger.merge(listOf(ChannelGroupList(), sourceB), listOf("家庭订阅", "备用线路"))

        assertEquals(listOf("备用线路"), merged.single().channelList.single().lineList.map { it.subSourceName })
    }

    @Test
    fun merge_emptyLists_returnsEmptyGroupList() {
        val merged = AggregatedChannelMerger.merge(listOf(ChannelGroupList(), ChannelGroupList()))

        assertEquals(0, merged.size)
    }
}
