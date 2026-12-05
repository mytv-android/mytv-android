package com.github.mytv.android.ui.screensold.classicchannel

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassicChannelInitialGroupPolicyTest {
    private fun group(name: String, vararg channelNames: String) = ChannelGroup(
        name = name,
        channelList = ChannelList(channelNames.map { Channel(name = it) }),
    )

    @Test
    fun cursorLandsInTheGroupTheChannelWasSelectedIn() {
        val cctv = group("央视", "CCTV-1")
        val satellite = group("卫视", "CCTV-1", "湖南卫视")
        val fallback = group("央视", "CCTV-1")

        assertEquals(
            satellite,
            initialChannelGroup(
                groups = listOf(cctv, satellite),
                lastSelectedGroupName = "卫视",
                currentChannelName = "CCTV-1",
                fallbackGroup = fallback,
            ),
        )
    }

    @Test
    fun fallsBackToFirstGroupHoldingTheChannelWhenNothingWasRecorded() {
        val cctv = group("央视", "CCTV-1")
        val satellite = group("卫视", "CCTV-1")

        assertEquals(
            cctv,
            initialChannelGroup(
                groups = listOf(cctv, satellite),
                lastSelectedGroupName = "",
                currentChannelName = "CCTV-1",
                fallbackGroup = cctv,
            ),
        )
    }

    @Test
    fun fallsBackWhenRecordedGroupNoLongerHoldsTheCurrentChannel() {
        val cctv = group("央视", "CCTV-1")
        val satellite = group("卫视", "CCTV-1")
        val fallback = group("央视", "CCTV-1")

        assertEquals(
            fallback,
            initialChannelGroup(
                groups = listOf(cctv, satellite),
                lastSelectedGroupName = "卫视",
                currentChannelName = "湖南卫视",
                fallbackGroup = fallback,
            ),
        )
    }

    @Test
    fun fallsBackWhenRecordedGroupIsGone() {
        val cctv = group("央视", "CCTV-1")
        val fallback = group("央视", "CCTV-1")

        assertEquals(
            fallback,
            initialChannelGroup(
                groups = listOf(cctv),
                lastSelectedGroupName = "已删除的分组",
                currentChannelName = "CCTV-1",
                fallbackGroup = fallback,
            ),
        )
    }

    @Test
    fun fallsBackWhenThereIsNoGroupAtAll() {
        assertNull(
            initialChannelGroup(
                groups = emptyList(),
                lastSelectedGroupName = "卫视",
                currentChannelName = "CCTV-1",
                fallbackGroup = null,
            ),
        )
    }

    @Test
    fun matchesSyntheticFavoriteGroupThroughProvidedChannelNames() {
        // 收藏分组是面板里现拼的，channelList 为空；成员必须由调用方按实时收藏列表提供
        val favorite = ChannelGroup(name = "收藏")
        val cctv = group("央视", "CCTV-1")
        val favoriteNames = setOf("CCTV-1")

        assertEquals(
            favorite,
            initialChannelGroup(
                groups = listOf(favorite, cctv),
                lastSelectedGroupName = "收藏",
                currentChannelName = "CCTV-1",
                fallbackGroup = cctv,
                channelNamesOf = { if (it === favorite) favoriteNames else it.channelList.map { c -> c.name } },
            ),
        )
    }

    @Test
    fun syntheticGroupMissesWhenTheChannelWasNotSelectedFromIt() {
        val favorite = ChannelGroup(name = "收藏")
        val group4k = group("4K", "北京卫视4K")
        val favoriteNames = setOf("CCTV-1")

        assertEquals(
            group4k,
            initialChannelGroup(
                groups = listOf(favorite, group4k),
                lastSelectedGroupName = "4K",
                currentChannelName = "北京卫视4K",
                fallbackGroup = group4k,
                channelNamesOf = { if (it === favorite) favoriteNames else it.channelList.map { c -> c.name } },
            ),
        )
    }
}
