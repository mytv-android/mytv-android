package com.github.mytv.android.mcp

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.github.mytv.core.data.utils.Logger

/**
 * `:player` 进程的同步 RPC 入口（MCP 用）。
 *
 * 只实现 `call()`：入参 `arg` 是 [RemoteRequest] 的 JSON，返回值是 [RemoteResponse] 的 JSON，
 * 放在 Bundle 的 [McpProtocol.KEY_JSON] 下。`query/insert/update/delete` 一律不可用。
 *
 * 声明 `exported="false"`：只有同应用的 MCP 端点能调，局域网侧没有直接入口。
 * 进程不在时整份代码都不会加载——主进程调用前自己判活，避免把 `:player` 空拉起来。
 */
class PlayerRemoteProvider : ContentProvider() {
    private val log = Logger.create("PlayerRemoteProvider")

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val response = try {
            when (method) {
                McpProtocol.METHOD_STATUS,
                McpProtocol.METHOD_CATALOG,
                McpProtocol.METHOD_EPG,
                McpProtocol.METHOD_COMMAND,
                -> {
                    val raw = extras?.getString(McpProtocol.KEY_JSON) ?: arg
                    if (raw.isNullOrBlank()) {
                        RemoteResponse(ok = false, error = "bad_request|缺少请求内容")
                    } else {
                        val request = McpJson.decodeFromString(RemoteRequest.serializer(), raw)
                        RemoteControlBridge.dispatch(request)
                    }
                }

                else -> RemoteResponse(ok = false, error = "bad_request|未知方法 $method")
            }
        } catch (e: Exception) {
            log.e("远程调用失败($method): ${e.message}", e)
            RemoteResponse(ok = false, error = "internal|${e.message}")
        }

        return Bundle().apply {
            putString(McpProtocol.KEY_JSON, McpJson.encodeToString(RemoteResponse.serializer(), response))
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
