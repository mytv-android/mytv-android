package top.yogiczy.mytv.core.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** 网络协议订阅源文件大小上限，避免异常文件占满内存 */
private const val MAX_FILE_BYTES = 32 * 1024 * 1024

/**
 * 网络协议（FTP/SMB/WebDAV）订阅源原始内容获取
 *
 * 返回 m3u/txt 原始文本，后续解析与普通 HTTP 网络源完全一致；
 * 代理仅对 WebDAV 有意义（基于 OkHttp），FTP/SMB 为独立协议实现不走代理
 */
suspend fun NetworkEndpoint.fetchRawText(source: IptvSource, proxyUri: String? = null): String {
    return when (protocol) {
        NetworkProtocol.FTP -> withContext(Dispatchers.IO) {
            FtpClient(this@fetchRawText).use { client ->
                client.connectAndLogin()
                client.retrieve(path).toString(Charsets.UTF_8)
            }
        }

        NetworkProtocol.WEBDAV -> WebDavClient.fetchText(this, source.httpUserAgent, proxyUri)

        NetworkProtocol.SMB -> SmbClient.fetchText(this)
    }
}

/** 读取不超过 [limit] 字节的内容，超出即失败 */
internal fun InputStream.readBytesBounded(limit: Int = MAX_FILE_BYTES): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > limit) throw IOException("文件超过大小限制（${limit / 1024 / 1024}MB）")
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
