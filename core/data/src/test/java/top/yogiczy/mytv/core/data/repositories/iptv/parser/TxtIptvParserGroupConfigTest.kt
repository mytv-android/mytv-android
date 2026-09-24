package top.yogiczy.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtIptvParserGroupConfigTest {

    private val parser = TxtIptvParser()

    @Test
    fun parse_appliesGroupConfigFromGenreLine() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#,DE=1#SC=3
            CCTV-1,http://example.com/cctv1.m3u8
            CCTV-13,http://example.com/cctv13.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[0].groupConfig)
        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[1].groupConfig)
    }

    @Test
    fun parse_groupConfigOnlyAppliesToOwnGroup() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#,DE=1
            CCTV-1,http://example.com/cctv1.m3u8
            体育,#genre#
            CCTV-5,http://example.com/cctv5.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(mapOf("DE" to "1"), channels[0].groupConfig)
        assertTrue(channels[1].groupConfig.isEmpty())
    }

    @Test
    fun parse_groupConfigIsScopedToGenreLine() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#,DE=1
            CCTV-1,http://example.com/cctv1.m3u8
            央视,#genre#,DE=2
            CCTV-13,http://example.com/cctv13.m3u8
            """.trimIndent()
        )

        assertEquals(mapOf("DE" to "1"), channels[0].groupConfig)
        assertEquals(mapOf("DE" to "2"), channels[1].groupConfig)
    }

    @Test
    fun parse_groupConfigFromGroupLineIsFallback() = runBlocking {
        val channels = parser.parse(
            """
            央视,#group#,DE=1#SC=3
            央视高清,#genre#,DE=2
            CCTV-1,http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals(mapOf("DE" to "2", "SC" to "3"), channels[0].groupConfig)
    }

    @Test
    fun parse_groupConfigSupportsJsonHeaders() = runBlocking {
        val channels = parser.parse(
            """
            央视,#genre#,HEADERS={"User-Agent":"Player"}#SCRIPT=http://example.com/a.js
            CCTV-1,http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        val expected = mapOf(
            "HEADERS" to """{"User-Agent":"Player"}""",
            "SCRIPT" to "http://example.com/a.js",
        )
        assertEquals(expected, channels[0].groupConfig)
    }
}
