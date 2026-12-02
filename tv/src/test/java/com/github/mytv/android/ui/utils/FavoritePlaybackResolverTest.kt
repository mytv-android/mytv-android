package com.github.mytv.android.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList

class FavoritePlaybackResolverTest {
    private val currentCctv1 = channel("CCTV-1 综合", "CCTV1", "http://a/1.m3u8")
    private val currentHunan = channel("湖南卫视", "湖南卫视", "http://a/hunan.m3u8")
    private val catalog = groupList(
        "央视" to listOf(currentCctv1),
        "卫视" to listOf(currentHunan),
    )

    @Test
    fun currentSourceWinsOverFavoriteLine() {
        val favoriteLine = channel("CCTV-1 综合", "CCTV1", "http://b/1.m3u8")

        val resolved = FavoritePlaybackResolver.resolve(
            channel = favoriteLine,
            channelGroupList = catalog,
            favoriteChannels = listOf(favoriteLine),
        )

        assertEquals(currentCctv1, resolved)
    }

    @Test
    fun fallsBackToFavoriteLineWhenCurrentSourceLacksChannel() {
        val taiwanNews = channel("台湾新闻台", "台湾新闻台", "http://b/news.m3u8")

        val resolved = FavoritePlaybackResolver.resolve(
            channel = taiwanNews,
            channelGroupList = catalog,
            favoriteChannels = listOf(taiwanNews),
        )

        assertEquals(taiwanNews, resolved)
    }

    @Test
    fun sameNameInAnotherGroupIsNotSwapped() {
        val otherGroupCctv1 = channel("CCTV-1 综合", "CCTV1", "http://a/1-other.m3u8")
        val groupList = groupList("央视" to listOf(currentCctv1, otherGroupCctv1))

        val resolved = FavoritePlaybackResolver.resolve(
            channel = otherGroupCctv1,
            channelGroupList = groupList,
            favoriteChannels = emptyList(),
        )

        assertEquals(otherGroupCctv1, resolved)
    }

    @Test
    fun standardNameMatchHitsCurrentSource() {
        val renamed = channel("CCTV-1高清", "CCTV1", "http://b/1hd.m3u8")

        val resolved = FavoritePlaybackResolver.resolve(
            channel = renamed,
            channelGroupList = catalog,
            favoriteChannels = listOf(renamed),
        )

        assertEquals(currentCctv1, resolved)
    }

    @Test
    fun fusionChannelIsNotSwappedForSameNameCatalogChannel() {
        val fusion = Channel(
            name = "CCTV-1 综合",
            standardName = "CCTV1",
            lineList = ChannelLineList(listOf(ChannelLine("http://a/1.m3u8", fusionId = "f1"))),
        )

        val resolved = FavoritePlaybackResolver.resolve(
            channel = fusion,
            channelGroupList = catalog,
            favoriteChannels = emptyList(),
        )

        assertEquals(fusion, resolved)
    }

    @Test
    fun unknownChannelWithoutFavoriteReturnsNull() {
        assertNull(
            FavoritePlaybackResolver.resolve(
                channel = channel("不存在的台", "不存在的台", "http://b/x.m3u8"),
                channelGroupList = catalog,
                favoriteChannels = emptyList(),
            )
        )
    }

    private fun groupList(vararg groups: Pair<String, List<Channel>>) = ChannelGroupList(
        groups.map { (name, channels) ->
            ChannelGroup(name = name, channelList = ChannelList(channels))
        }
    )

    private fun channel(name: String, standardName: String, url: String) = Channel(
        name = name,
        standardName = standardName,
        lineList = ChannelLineList(listOf(ChannelLine(url))),
    )
}
