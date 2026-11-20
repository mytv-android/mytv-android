package com.github.mytv.core.data.repositories.iptv.parser

import com.github.mytv.core.data.repositories.iptv.parser.IptvParser.ChannelItem.Companion.toChannelGroupList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TxtIptvParserTvbusCoreTest {

    private val parser = TxtIptvParser()

    /** 配置 JSON 里带 `#`、逗号和冒号，必须整行收下，不能被当成频道行或参数拆开 */
    private val coreJson =
        """{"so":"https://example.com/tv.so","pkg":"com.a.b","sign":"30820353","resp":"{\"result\":\"ok\"}"}"""

    @Test
    fun parse_coreLineAppliesToFollowingChannels() = runBlocking {
        val channels = parser.parse(
            """
            #core#$coreJson
            央视,#genre#
            CCTV-1,tvbus://8DdZPqwc
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals(coreJson, channels[0].tvbusCore)
    }

    @Test
    fun parse_coreLineDoesNotBecomeAChannel() = runBlocking {
        val channels = parser.parse(
            """
            #core#$coreJson
            央视,#genre#
            CCTV-1,tvbus://8DdZPqwc
            """.trimIndent()
        )

        // #core# 行既不是分组也不是频道，不能多吐一条出来
        assertEquals(1, channels.size)
        assertEquals("CCTV-1", channels[0].name)
    }

    @Test
    fun parse_channelsBeforeCoreLineKeepNull() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            CCTV-1,http://example.com/cctv1.m3u8
            #core#$coreJson
            体育,#genre#
            CCTV-5,tvbus://8DdZPqwc
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertNull(channels[0].tvbusCore)
        assertEquals(coreJson, channels[1].tvbusCore)
    }

    @Test
    fun parse_coreLineReachesChannelLine() = runBlocking {
        val groupList = parser.parse(
            """
            #core#$coreJson
            央视,#genre#
            CCTV-1,tvbus://8DdZPqwc
            """.trimIndent()
        ).toChannelGroupList()

        val line = groupList.first().channelList.first().lineList.first()
        assertEquals(coreJson, line.tvbusCore)
    }

    @Test
    fun parse_emptyCoreLineClearsPreviousConfig() = runBlocking {
        val channels = parser.parse(
            """
            #core#$coreJson
            央视,#genre#
            CCTV-1,tvbus://8DdZPqwc
            #core#
            体育,#genre#
            CCTV-5,http://example.com/cctv5.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(coreJson, channels[0].tvbusCore)
        assertNull(channels[1].tvbusCore)
    }

    @Test
    fun parse_coreLineWithLeadingWhitespace() = runBlocking {
        val channels = parser.parse(
            """
              #core#$coreJson
            央视,#genre#
            CCTV-1,tvbus://8DdZPqwc
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertNotNull(channels[0].tvbusCore)
    }

    @Test
    fun parse_normalSourceHasNoCore() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            CCTV-1,http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertNull(channels[0].tvbusCore)
    }
}
