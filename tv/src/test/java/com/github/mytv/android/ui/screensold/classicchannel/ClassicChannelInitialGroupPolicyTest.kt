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
}
