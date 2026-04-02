package top.yogiczy.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class M3uIptvParserTest {

    private val parser = M3uIptvParser()

    @Test
    fun parse_appliesGlobalHostsToEveryChannel() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            Host=live\\.example\\.com=1.1.1.1;cdn\\.example\\.com=2.2.2.2,2.2.2.3
            #EXTINF:-1 group-title="新闻",CCTV-1
            http://live.example.com/live.m3u8
            #EXTINF:-1 group-title="体育",CCTV-5
            http://cdn.example.com/live.m3u8
            """.trimIndent()
        )

        val expectedHosts = mapOf(
            "live\\.example\\.com" to "1.1.1.1",
            "cdn\\.example\\.com" to "2.2.2.2,2.2.2.3",
        )

        assertEquals(2, channels.size)
        assertEquals(expectedHosts, channels[0].hosts)
        assertEquals(expectedHosts, channels[1].hosts)
    }

    @Test
    fun parse_appliesEntryHostsOnlyToCurrentChannel() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            Host=global\\.example\\.com=1.1.1.1
            #EXTINF:-1 group-title="新闻",CCTV-1
            Host=global\\.example\\.com=2.2.2.2;entry\\.example\\.com=3.3.3.3
            http://global.example.com/live1.m3u8
            #EXTINF:-1 group-title="体育",CCTV-5
            http://global.example.com/live2.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(
            mapOf(
                "global\\.example\\.com" to "2.2.2.2",
                "entry\\.example\\.com" to "3.3.3.3",
            ),
            channels[0].hosts,
        )
        assertEquals(
            mapOf("global\\.example\\.com" to "1.1.1.1"),
            channels[1].hosts,
        )
    }
}