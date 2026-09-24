package top.yogiczy.mytv.core.data.repositories.iptv.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvParserGroupConfigTest {

    @Test
    fun parseGroupConfig_splitsKeyValueByHash() {
        val config = IptvParser.parseGroupConfig("DE=1#SC=3#PBO=-30")

        assertEquals(mapOf("DE" to "1", "SC" to "3", "PBO" to "-30"), config)
    }

    @Test
    fun parseGroupConfig_uppercasesKeys() {
        val config = IptvParser.parseGroupConfig("de=1#Sc=3#pbostyle=x")

        assertEquals(mapOf("DE" to "1", "SC" to "3", "PBOSTYLE" to "x"), config)
    }

    @Test
    fun parseGroupConfig_normalizesLegacyScriptKeys() {
        val config = IptvParser.parseGroupConfig("SP=a.js#JS=b.js#PY=c.js")

        assertEquals(mapOf("SCRIPT" to "a.js"), config)
    }

    @Test
    fun parseGroupConfig_firstNonEmptyDeclarationWins() {
        val config = IptvParser.parseGroupConfig("DE=1#DE=2#SC=#SC=3")

        assertEquals(mapOf("DE" to "1", "SC" to "3"), config)
    }

    @Test
    fun parseGroupConfig_keepsJsonValue() {
        val config = IptvParser.parseGroupConfig(
            """HEADERS={"User-Agent":"Player","Referer":"https://a.com"}"""
        )

        assertEquals(
            mapOf("HEADERS" to """{"User-Agent":"Player","Referer":"https://a.com"}"""),
            config,
        )
    }

    @Test
    fun parseGroupConfig_ignoresMalformedSegments() {
        val config = IptvParser.parseGroupConfig("#DE=1#=2#NOT A PAIR#TSO=-1")

        assertEquals(mapOf("DE" to "1", "TSO" to "-1"), config)
    }

    @Test
    fun parseGroupConfig_emptyText() {
        assertTrue(IptvParser.parseGroupConfig("").isEmpty())
        assertTrue(IptvParser.parseGroupConfig("   ").isEmpty())
    }
}
