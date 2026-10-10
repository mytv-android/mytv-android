package com.github.mytv.android.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList

class VoiceChannelMatcherTest {
    private val cctv1 = channel("CCTV-1 综合", "CCTV1")
    private val cctv10 = channel("CCTV-10 科教", "CCTV10")
    private val hunan = channel("湖南卫视", "湖南卫视")
    private val channels = listOf(cctv1, cctv10, hunan)

    @Test
    fun exactNameWinsOverPartialPrefix() {
        assertEquals(cctv1, VoiceChannelMatcher.match("CCTV1", channels))
        assertEquals(cctv10, VoiceChannelMatcher.match("CCTV10", channels))
    }

    @Test
    fun standardNameIsCaseInsensitive() {
        assertEquals(cctv1, VoiceChannelMatcher.match("cctv-1 综合", channels))
    }

    @Test
    fun fallsBackToContainsWhenNoExactMatch() {
        assertEquals(hunan, VoiceChannelMatcher.match("湖南", channels))
    }

    @Test
    fun blankOrUnknownReturnsNull() {
        assertNull(VoiceChannelMatcher.match("   ", channels))
        assertNull(VoiceChannelMatcher.match(null, channels))
        assertNull(VoiceChannelMatcher.match("不存在的台", channels))
        assertNull(VoiceChannelMatcher.match("CCTV1", emptyList()))
    }

    private fun channel(name: String, standardName: String): Channel = Channel(
        name = name,
        standardName = standardName,
        lineList = ChannelLineList(listOf(ChannelLine(url = "http://example/$standardName"))),
    )
}
