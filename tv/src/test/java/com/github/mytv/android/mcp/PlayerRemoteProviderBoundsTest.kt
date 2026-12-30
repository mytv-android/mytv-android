package com.github.mytv.android.mcp

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRemoteProviderBoundsTest {

    @Test
    fun encodeBoundedAllowsNormalPayload() {
        val response = RemoteResponse(ok = true, payload = JsonPrimitive("ok"))
        val encoded = PlayerRemoteProvider.encodeBounded(response)
        val decoded = McpJson.decodeFromString(RemoteResponse.serializer(), encoded)
        assertTrue(decoded.ok)
    }

    @Test
    fun encodeBoundedRejectsOversizedPayloadBeforeBinderLimit() {
        val hugeText = "a".repeat(PlayerRemoteProvider.MAX_BINDER_JSON_BYTES + 1024)
        val response = RemoteResponse(ok = true, payload = JsonPrimitive(hugeText))
        val encoded = PlayerRemoteProvider.encodeBounded(response)
        assertTrue(encoded.toByteArray(Charsets.UTF_8).size < PlayerRemoteProvider.MAX_BINDER_JSON_BYTES)
        val decoded = McpJson.decodeFromString(RemoteResponse.serializer(), encoded)
        assertFalse(decoded.ok)
        assertTrue(decoded.error?.startsWith("too_large|") == true)
    }
}
