package com.github.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TxtIptvParserCommaInNameTest {

    private val parser = TxtIptvParser()

    /** 频道名里带全角逗号，分隔符仍是半角逗号：名称不能被劈成两半、地址不能被丢掉 */
    @Test
    fun parse_channelNameWithFullWidthComma() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            你好，星期天,http://example.com/hello-sunday.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("你好，星期天", channels[0].name)
        assertEquals("http://example.com/hello-sunday.m3u8", channels[0].url)
    }

    /** 名称带逗号 + 多个 `#` 地址：每条线路都要用完整名称 */
    @Test
    fun parse_channelNameWithCommaAndMultipleUrls() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            你好，星期天,http://a.example.com/x.m3u8#http://b.example.com/x.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(listOf("你好，星期天", "你好，星期天"), channels.map { it.name })
        assertEquals(
            listOf("http://a.example.com/x.m3u8", "http://b.example.com/x.m3u8"),
            channels.map { it.url },
        )
    }

    /** 有的源用全角逗号当分隔符，名称本身没逗号 */
    @Test
    fun parse_fullWidthCommaAsSeparator() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            CCTV-1，http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("CCTV-1", channels[0].name)
        assertEquals("http://example.com/cctv1.m3u8", channels[0].url)
    }

    /** 地址里带逗号（query 参数）时不能按最后一个逗号拆 */
    @Test
    fun parse_urlContainingComma() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            CCTV-1,http://example.com/live.m3u8?token=a,b
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("CCTV-1", channels[0].name)
        assertEquals("http://example.com/live.m3u8?token=a,b", channels[0].url)
    }

    /** 没有协议头的地址（rtp2httpd 之类），名称带逗号时取最后一个逗号拆 */
    @Test
    fun parse_urlWithoutScheme() = runBlocking {
        val channels = parser.parse(
            """
            本地,#genre#
            你好，星期天,192.168.1.1:5140/rtp/239.253.93.86:5140
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("你好，星期天", channels[0].name)
        assertEquals("192.168.1.1:5140/rtp/239.253.93.86:5140", channels[0].url)
    }

    /** 分组名里带逗号也要整体保留 */
    @Test
    fun parse_groupNameWithComma() = runBlocking {
        val channels = parser.parse(
            """
            新闻，综合,#genre#
            CCTV-1,http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("新闻，综合", channels[0].groupName)
    }

    /** 特殊前缀线路同样要走完整名称 */
    @Test
    fun parse_specialPrefixLineWithCommaInName() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            你好，星期天,webview://https://example.com/live
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("你好，星期天", channels[0].name)
        assertEquals("https://example.com/live", channels[0].url)
        assertEquals(IptvParser.ChannelItem.HybridType.WebView, channels[0].hybridType)
    }

    /** 没有分隔符的行依旧跳过，不会多吐频道 */
    @Test
    fun parse_lineWithoutSeparatorIsSkipped() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#
            只有名称没有地址
            CCTV-1,http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals("CCTV-1", channels[0].name)
    }
}
