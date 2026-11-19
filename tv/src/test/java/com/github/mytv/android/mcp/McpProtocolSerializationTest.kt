package com.github.mytv.android.mcp

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 跨进程线格式：主进程编码、`:player` 解码，两边必须一致 */
class McpProtocolSerializationTest {
    @Test
    fun remoteCommandRoundTrip() {
        val command = RemoteCommand(
            kind = "seek",
            offsetSec = -300,
            time = "20:30",
            line = 1,
        )
        val raw = McpJson.encodeToString(RemoteCommand.serializer(), command)
        // 默认值不写，减少 Bundle 体积
        assertEquals(false, raw.contains("\"channel\""))

        val decoded = McpJson.decodeFromString(RemoteCommand.serializer(), raw)
        assertEquals(command, decoded)
    }

    @Test
    fun remoteResponseRoundTrip() {
        val response = RemoteResponse(
            ok = true,
            payload = buildJsonObject { put("result", JsonPrimitive("playing")) },
        )
        val raw = McpJson.encodeToString(RemoteResponse.serializer(), response)
        val decoded = McpJson.decodeFromString(RemoteResponse.serializer(), raw)

        assertEquals(true, decoded.ok)
        assertNull(decoded.error)
        assertEquals("playing", decoded.payload?.jsonObject?.get("result")?.jsonPrimitive?.content)
    }

    @Test
    fun remoteResponseCarriesErrorKind() {
        val raw = McpJson.encodeToString(
            RemoteResponse.serializer(),
            RemoteResponse(ok = false, error = "not_found|未找到频道「X」"),
        )
        val decoded = McpJson.decodeFromString(RemoteResponse.serializer(), raw)
        assertEquals("not_found", decoded.error?.substringBefore('|'))
        assertEquals("未找到频道「X」", decoded.error?.substringAfter('|'))
    }

    @Test
    fun playerStatusOmitsUnknownFields() {
        val status = PlayerStatus(
            now = "2026-11-19T20:00:00+08:00",
            timezone = "Asia/Shanghai",
            app = AppStatus(version = "1.0", screen = "home"),
            player = null,
        )
        val raw = McpJson.encodeToString(PlayerStatus.serializer(), status)
        // 播放器没跑时不带 player 字段，客户端读 null 即可
        assertEquals(false, raw.contains("\"player\""))
    }

    @Test
    fun statusDecodesIgnoringFutureFields() {
        val raw = """
            {"now":"2026-11-19T20:00:00+08:00","timezone":"Asia/Shanghai",
             "app":{"version":"1.0","screen":"player","unknownField":1},
             "player":null,"addedLater":true}
        """.trimIndent()
        val decoded = McpJson.decodeFromString(PlayerStatus.serializer(), raw)
        assertEquals("player", decoded.app.screen)
        assertNull(decoded.player)
    }
}
