package com.github.mytv.core.data.repositories.iptv.parser

import com.github.mytv.core.data.repositories.iptv.parser.IptvParser.ChannelItem.Companion.toChannelGroupList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class M3uIptvParserTvbusCoreTest {

    private val parser = M3uIptvParser()

    /** 配置 JSON 里带 `#`、逗号和冒号，必须整行收下，不能被当成频道地址拆开 */
    private val coreJson =
        """{"so":"https://example.com/tv.so","pkg":"com.a.b","sign":"30820353","resp":"{\"result\":\"ok\"}"}"""

    @Test
    fun parse_coreLineAppliesToFollowingChannels() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #core#$coreJson
            #EXTINF:-1 group-title="直播",CCTV-1
            tvbus://8DdZPqwc
            #EXTINF:-1 group-title="直播",CCTV-5
            tvbus://8DdZPqwd
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(coreJson, channels[0].tvbusCore)
        assertEquals(coreJson, channels[1].tvbusCore)
    }

    @Test
    fun parse_channelsBeforeCoreLineKeepNull() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="其他",CCTV-1
            http://example.com/cctv1.m3u8
            #core#$coreJson
            #EXTINF:-1 group-title="直播",CCTV-5
            tvbus://8DdZPqwc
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
            #EXTM3U
            #core#$coreJson
            #EXTINF:-1 group-title="直播",CCTV-1
            tvbus://8DdZPqwc
            """.trimIndent()
        ).toChannelGroupList()

        val line = groupList.first().channelList.first().lineList.first()
        assertEquals(coreJson, line.tvbusCore)
    }

    @Test
    fun parse_normalSourceHasNoCore() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="其他",CCTV-1
            http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertNull(channels[0].tvbusCore)
    }

    @Test
    fun parse_coreLineDoesNotSwallowNextChannelName() = runBlocking {
        // #core# 必须是独立一行；写进 #EXTINF 之后的地址位会按普通地址处理
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="直播",CCTV-1
            #core#$coreJson
            tvbus://8DdZPqwc
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("CCTV-1", channels[0].name)
        assertEquals("tvbus://8DdZPqwc", channels[0].url)
        assertNotNull(channels[0].tvbusCore)
    }
}
