package com.github.mytv.android.sync.repositories

import kotlinx.serialization.encodeToString
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Loggable
import com.github.mytv.core.util.utils.ensureSuffix
import com.github.mytv.android.sync.CloudSyncData

class WebDavSyncRepository(
    private val url: String,
    private val username: String,
    private val password: String
) : CloudSyncRepository, Loggable("WebDavSyncRepository") {

    private val fullUrl by lazy {
        val hasFileName = url.split("/").last().contains(".")
        if (hasFileName) url
        else url.ensureSuffix("/") + "all_configs.json"
    }

    override suspend fun push(data: CloudSyncData): Boolean {
        if (url.isBlank()) throw Exception("请先填写 WebDAV 地址")
        val content = Globals.json.encodeToString(data)
        try {
            try {
                put(content)
            } catch (ex: Exception) {
                // 目录不存在时多数 WebDAV 服务对 PUT 返回 404/409，补建父目录后重试一次
                if (ex.httpStatusCode != 404 && ex.httpStatusCode != 409) throw ex
                log.i("上传被拒（HTTP ${ex.httpStatusCode}），补建远程目录后重试")
                createParentDirectories()
                put(content)
            }
            return true
        } catch (ex: Exception) {
            log.e("推送云端失败", ex)
            throw Exception(describeFailure(ex.httpStatusCode) ?: ex.message ?: "推送云端失败", ex)
        }
    }

    override suspend fun pull(): CloudSyncData {
        try {
            return fullUrl.request({ builder ->
                builder.header("Authorization", Credentials.basic(username, password))
            }) { body ->
                val text = body.string()
                if (text.isBlank()) CloudSyncData.EMPTY
                else Globals.json.decodeFromString<CloudSyncData>(text)
            } ?: CloudSyncData.EMPTY
        } catch (ex: Exception) {
            // 还没上传过：404 当成没有数据，不算失败
            if (ex.httpStatusCode == 404) return CloudSyncData.EMPTY
            log.e("拉取云端失败", ex)
            throw Exception(describeFailure(ex.httpStatusCode) ?: ex.message ?: "拉取云端失败", ex)
        }
    }

    private suspend fun put(content: String): Boolean {
        return fullUrl.request({ builder ->
            builder
                .header("Authorization", Credentials.basic(username, password))
                .put(content.toRequestBody(JSON_MEDIA_TYPE))
        }) { body ->
            body.close()
            true
        }!!
    }

    /** 逐级 MKCOL 创建目标文件的父目录；建不动（已存在 / 无权限）时忽略，交给 PUT 报出真实原因 */
    private suspend fun createParentDirectories() {
        try {
            val schemeEnd = fullUrl.indexOf("://")
            if (schemeEnd < 0) return
            val pathStart = fullUrl.indexOf('/', schemeEnd + 3)
            if (pathStart < 0) return
            // 最后一段是文件名，只建它前面的各级目录
            val segments = fullUrl.substring(pathStart).trim('/').split("/").filter { it.isNotEmpty() }
            var dirUrl = fullUrl.substring(0, pathStart)
            segments.dropLast(1).forEach { segment ->
                dirUrl += "/$segment"
                mkcol(dirUrl)
            }
        } catch (ex: Exception) {
            log.w("创建远程目录失败：${ex.message}")
        }
    }

    private suspend fun mkcol(dirUrl: String) {
        try {
            dirUrl.request({ builder ->
                builder
                    .header("Authorization", Credentials.basic(username, password))
                    .method("MKCOL", EMPTY_BODY)
            }) { body -> body.close() }
        } catch (ex: Exception) {
            // 405 = 目录已存在，409 = 服务端拒绝重复创建，都算已经到达目标状态
            if (ex.httpStatusCode != 405 && ex.httpStatusCode != 409) throw ex
        }
    }

    /** 常见 WebDAV 失败状态码换成可操作的中文提示；null 表示沿用原始消息 */
    private fun describeFailure(code: Int?): String? = when (code) {
        401, 403 -> "认证失败：请检查 WebDAV 用户名和密码"
        404 -> "地址不存在：$fullUrl"
        405 -> "服务器不允许上传到该地址"
        409 -> "目录不存在或路径冲突：$fullUrl"
        423 -> "文件被其他程序锁定"
        507 -> "服务端存储空间不足"
        else -> null
    }

    /** 共享 request() 在非 2xx 时抛出的消息形如 "409: Conflict"，取不出状态码时返回 null */
    private val Throwable.httpStatusCode: Int?
        get() = message?.substringBefore(':')?.trim()?.toIntOrNull()

    private companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val EMPTY_BODY = "".toRequestBody()
    }
}
