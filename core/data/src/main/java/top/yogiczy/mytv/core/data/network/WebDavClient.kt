package top.yogiczy.mytv.core.data.network

import android.util.Base64
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * WebDAV 订阅源获取：本质是一次带 Basic 认证的 GET，订阅源地址需直接指向 m3u/txt 文件
 *
 * - webdav/dav 默认 http，webdavs/davs 默认 https，url 为 https 时同样走 https
 * - 账号密码优先取 url 中附带的 user:pass@，其次订阅源字段；Basic 认证头直接构造，
 *   避免特殊字符拼进地址导致解析失败
 */
object WebDavClient {

    private val log = Logger.create("WebDavClient")

    suspend fun fetchText(
        endpoint: NetworkEndpoint,
        userAgent: String?,
        proxyUri: String?,
    ): String = withContext(Dispatchers.IO) {
        val url = endpoint.toHttpUrl()
        val userAgentValue = userAgent?.takeIf { it.isNotBlank() }

        val body = url.request(Globals.context, { builder ->
            userAgentValue?.let { builder.addHeader("User-Agent", it) }
            builder.addHeader("Accept", "*/*")
            if (!endpoint.userName.isNullOrBlank() || !endpoint.password.isNullOrBlank()) {
                val credentials = "${endpoint.userName.orEmpty()}:${endpoint.password.orEmpty()}"
                val authorization = Base64.encodeToString(
                    credentials.toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP,
                )
                builder.addHeader("Authorization", "Basic $authorization")
            }
            builder
        }, proxyUri) { responseBody ->
            responseBody.byteStream().bufferedReader().use { it.readText() }
        }

        if (body.isNullOrBlank()) throw java.io.IOException("WebDAV 响应为空")
        log.i("WebDAV 获取完成（${endpoint.originalUrl}）：${body.length}字节")
        body
    }
}
