package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvbusCoreTest {

    /**
     * 结构与真实 provider 配置（LinWei630718/iptvtw 的 YogurtTv `core` 段）一致，
     * so/broker/domain/sign 用占位值——不把可用的鉴权响应与证书抄进测试。
     */
    private val realConfig = """
        {"auth":"local://tvbus","name":"123","pass":"345",
         "resp":"{\"result_code\":\"0\",\"result\":\"ok\",\"keys\":{\"user_id\":\"0027000005f5c398\",\"peer_id\":\"0ec044591d9e1418\",\"session_key\":\"0a49662f37674af5\"}}",
         "so":"https://example.invalid/tvbus/tvbus.so",
         "pkg":"com.svc.vlive.home.ytv9x",
         "sign":"308203533082023b","broker":"https://br.example:443","domain":"sopplus.tv"}
    """.trimIndent()

    @Test
    fun parseRealProviderConfig() {
        val core = TvbusCore.parse(realConfig)!!
        assertEquals("https://example.invalid/tvbus/tvbus.so", core.so)
        assertEquals("123", core.name)
        assertEquals("345", core.pass)
        assertEquals("com.svc.vlive.home.ytv9x", core.pkg)
        assertEquals("308203533082023b", core.sign)
        assertEquals("https://br.example:443", core.broker)
        assertEquals("sopplus.tv", core.domain)
        // auth 是 local://tvbus，但 resp 非空时以 resp 为准
        assertEquals(
            "{\"result_code\":\"0\",\"result\":\"ok\",\"keys\":{\"user_id\":\"0027000005f5c398\"" +
                ",\"peer_id\":\"0ec044591d9e1418\",\"session_key\":\"0a49662f37674af5\"}}",
            core.authResp,
        )
        assertTrue(core.needsIdentity)
    }

    @Test
    fun parseRealProviderConfigKeepsRespVerbatim() {
        // resp 是嵌套 JSON，必须原样留着交给 TvbusAuthServer，不能被再解析一遍或截断
        val core = TvbusCore.parse(realConfig)!!
        assertEquals(
            """{"result_code":"0","result":"ok","keys":{"user_id":"0027000005f5c398",""" +
                """"peer_id":"0ec044591d9e1418","session_key":"0a49662f37674af5"}}""",
            core.authResp,
        )
    }

    @Test
    fun parseExpandsOptionValues() {
        val core = TvbusCore.parse(
            """{"option":[{"key":"a","values":["1","2"]},{"key":"b","values":["3"]}]}""",
        )!!
        assertEquals(listOf("a" to "1", "a" to "2", "b" to "3"), core.options)
    }

    @Test
    fun parseKeepsEmptyFieldsNullAndIgnoresUnknownKeys() {
        val core = TvbusCore.parse("""{"name":"","unknown":{"x":1}}""")!!
        assertNull(core.name)
        assertNull(core.so)
        assertNull(core.sign)
        assertTrue(core.options.isEmpty())
    }

    @Test
    fun parseRejectsBrokenJson() {
        assertNull(TvbusCore.parse("{"))
        assertNull(TvbusCore.parse("[]"))
        assertNull(TvbusCore.parse("not json"))
        assertNull(TvbusCore.parse(""))
        assertNull(TvbusCore.parse(null))
    }

    @Test
    fun identityOnlyNeededWhenBothPkgAndSignPresent() {
        assertTrue(TvbusCore.parse("""{"pkg":"a","sign":"b"}""")!!.needsIdentity)
        assertTrue(!TvbusCore.parse("""{"pkg":"a"}""")!!.needsIdentity)
        assertTrue(!TvbusCore.parse("""{"sign":"b"}""")!!.needsIdentity)
    }
}
