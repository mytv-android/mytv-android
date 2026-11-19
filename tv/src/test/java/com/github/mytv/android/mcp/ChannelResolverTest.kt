package com.github.mytv.android.mcp

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLineList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelResolverTest {
    private fun channel(name: String, number: Int? = null, index: Int = -1, standardName: String = name) =
        Channel(
            name = name,
            standardName = standardName,
            lineList = ChannelLineList(emptyList()),
            index = index,
            channelNumber = number,
        )

    private val channels = listOf(
        channel("CCTV-1 综合", number = 1),
        channel("CCTV-5 体育", number = 5),
        channel("CCTV-5+ 体育赛事", number = 6),
        channel("浙江卫视", number = 22),
        channel("湖南卫视", number = 21),
        channel("江苏卫视", number = 23),
    )

    private fun resolve(query: String) = ChannelResolver.resolve(query, channels)

    @Test
    fun matchesByChannelNumber() {
        val result = resolve("5")
        assertTrue(result is ChannelResolver.Resolution.Found)
        assertEquals("CCTV-5 体育", (result as ChannelResolver.Resolution.Found).channel.name)
    }

    @Test
    fun matchesExactName() {
        val result = resolve("浙江卫视")
        assertTrue(result is ChannelResolver.Resolution.Found)
        assertEquals("浙江卫视", (result as ChannelResolver.Resolution.Found).channel.name)
    }

    @Test
    fun ambiguousContainsReturnsCandidates() {
        // 「卫视」命中 3 个不同的台：不能猜，回候选让模型选
        val result = resolve("卫视")
        assertTrue(result is ChannelResolver.Resolution.Ambiguous)
        assertEquals(3, (result as ChannelResolver.Resolution.Ambiguous).candidates.size)
    }

    @Test
    fun ambiguousIsCappedAtFive() {
        val many = (1..8).map { channel("少儿$it", number = it) }
        val result = ChannelResolver.resolve("少儿", many)
        assertTrue(result is ChannelResolver.Resolution.Ambiguous)
        assertEquals(5, (result as ChannelResolver.Resolution.Ambiguous).candidates.size)
    }

    @Test
    fun duplicateNameAcrossGroupsIsNotAmbiguous() {
        val duplicated = listOf(
            channel("CCTV-5 体育", number = 5),
            channel("CCTV-5 体育", number = 5),
        )
        assertTrue(ChannelResolver.resolve("CCTV", duplicated) is ChannelResolver.Resolution.Found)
    }

    @Test
    fun aliasNormalisationIsUsedForExactMatch() {
        val result = ChannelResolver.resolve(
            raw = "cctv5",
            channels = channels,
            standardName = { name -> if (name.equals("cctv5", true)) "CCTV-5 体育" else name },
        )
        assertTrue(result is ChannelResolver.Resolution.Found)
        assertEquals("CCTV-5 体育", (result as ChannelResolver.Resolution.Found).channel.name)
    }

    @Test
    fun numberFallsBackToListIndex() {
        val indexed = listOf(channel("某频道", index = 0), channel("另一个", index = 1))
        val result = ChannelResolver.resolve("2", indexed)
        assertTrue(result is ChannelResolver.Resolution.Found)
        assertEquals("另一个", (result as ChannelResolver.Resolution.Found).channel.name)
    }

    @Test
    fun unknownChannelNotFound() {
        assertTrue(resolve("不存在的台") is ChannelResolver.Resolution.NotFound)
        assertTrue(ChannelResolver.resolve("1", emptyList()) is ChannelResolver.Resolution.NotFound)
        assertTrue(ChannelResolver.resolve("  ", channels) is ChannelResolver.Resolution.NotFound)
    }
}
