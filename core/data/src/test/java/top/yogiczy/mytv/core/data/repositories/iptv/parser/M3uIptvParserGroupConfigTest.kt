package top.yogiczy.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uIptvParserGroupConfigTest {

    private val parser = M3uIptvParser()

    @Test
    fun parse_appliesGroupConfigDeclaredAfterUrlLine() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTKU9OPT:DE=1#SC=3
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[0].groupConfig)
    }

    @Test
    fun parse_appliesGroupConfigDeclaredBeforeUrlLine() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            #EXTKU9OPT:DE=1#SC=3
            http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(1, channels.size)
        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[0].groupConfig)
    }

    @Test
    fun parse_groupConfigOnlyAppliesToOwnGroup() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTKU9OPT:DE=1
            #EXTINF:-1 group-title="体育",CCTV-5
            http://example.com/cctv5.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(mapOf("DE" to "1"), channels[0].groupConfig)
        assertTrue(channels[1].groupConfig.isEmpty())
    }

    @Test
    fun parse_groupConfigAppliesToWholeGroupAfterUrlLine() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTKU9OPT:DE=1#SC=3
            #EXTINF:-1 group-title="央视",CCTV-13
            http://example.com/cctv13.m3u8
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[0].groupConfig)
        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[1].groupConfig)
    }

    @Test
    fun parse_groupConfigFirstDeclarationWins() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTKU9OPT:DE=1
            #EXTKU9OPT:DE=2#SC=3
            """.trimIndent()
        )

        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[0].groupConfig)
    }

    @Test
    fun parse_groupConfigMergesMultipleDeclarations() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            #EXTKU9OPT:DE=1
            #EXTKU9OPT:SC=3
            http://example.com/cctv1.m3u8
            """.trimIndent()
        )

        assertEquals(mapOf("DE" to "1", "SC" to "3"), channels[0].groupConfig)
    }

    @Test
    fun parse_groupConfigSupportsMultiGroupTitle() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视;体育",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTKU9OPT:DE=1
            """.trimIndent()
        )

        assertEquals(2, channels.size)
        assertEquals(mapOf("DE" to "1"), channels[0].groupConfig)
        assertEquals(mapOf("DE" to "1"), channels[1].groupConfig)
    }

    @Test
    fun parse_groupConfigNormalizesLegacyScriptKey() = runBlocking {
        val channels = parser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            http://example.com/cctv1.m3u8
            #EXTKU9OPT:JS=http://example.com/a.js
            """.trimIndent()
        )

        assertEquals(mapOf("SCRIPT" to "http://example.com/a.js"), channels[0].groupConfig)
    }
}
