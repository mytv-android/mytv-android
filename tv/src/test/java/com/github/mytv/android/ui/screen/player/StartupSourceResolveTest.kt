package com.github.mytv.android.ui.screen.player

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupSourceResolveTest {
    private val sourceA = IptvSource(name = "源A", url = "http://a/tv.txt")
    private val sourceB = IptvSource(name = "源B", url = "http://b/tv.txt")
    private val sources = listOf(sourceA, sourceB)

    private fun channel(name: String, url: String) =
        Channel(name = name, lineList = ChannelLineList(listOf(ChannelLine(url))))

    private fun favorite(name: String, url: String, source: String) = ChannelFavorite(
        channel = channel(name, url),
        iptvSourceName = source,
        groupName = "央视",
    )

    @Test
    fun favoriteFromAnotherSourceSwitchesToItsSource() {
        val channelB = channel("CCTV-1", "http://b/1.m3u8")

        val resolved = resolveStartupSource(
            lastPlay = channelB,
            favoriteList = ChannelFavoriteList(listOf(favorite("CCTV-1", "http://b/1.m3u8", "源B"))),
            sourceList = sources,
            currentSource = sourceA,
        )

        assertEquals(sourceB, resolved)
    }

    @Test
    fun sameNameButDifferentLineIsNotTreatedAsFavorite() {
        val resolved = resolveStartupSource(
            lastPlay = channel("CCTV-1", "http://a/1.m3u8"),
            favoriteList = ChannelFavoriteList(listOf(favorite("CCTV-1", "http://b/1.m3u8", "源B"))),
            sourceList = sources,
            currentSource = sourceA,
        )

        assertEquals(sourceA, resolved)
    }

    @Test
    fun favoriteWhoseSourceWasDeletedFallsBackToCurrent() {
        val resolved = resolveStartupSource(
            lastPlay = channel("CCTV-1", "http://b/1.m3u8"),
            favoriteList = ChannelFavoriteList(listOf(favorite("CCTV-1", "http://b/1.m3u8", "已删除的源"))),
            sourceList = sources,
            currentSource = sourceA,
        )

        assertEquals(sourceA, resolved)
    }
}
