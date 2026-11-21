package com.github.mytv.core.data.repositories.epg.fetcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream

/**
 * 节目单xml数据获取
 *
 * 不再凭 Content-Type 拒绝下载：合法 XMLTV 被服务器标成 text/html、application/octet-stream
 * 很常见（存成本地 xml 又能正常解析就是这种），据此拦截只会让节目单为空。
 * 这里非 gz 一律收下，按内容做一次轻量嗅探，确认不是 XML 就明确报错。
 */
class XmlEpgFetcher : EpgFetcher {
    /** gz 由 [XmlGzEpgFetcher] 优先认走；其余一律当 xml 收下并尝试解析 */
    override fun isSupport(url: String, contentType: String?): Boolean = true

    override suspend fun fetch(body: ResponseBody): InputStream = withContext(Dispatchers.IO) {
        val raw = body.byteStream()
        // 只预读头部用于判定，读完再拼回流前，落盘的 xml 仍然完整
        val buf = ByteArray(SNIFF_BYTES)
        var read = 0
        while (read < SNIFF_BYTES) {
            val n = raw.read(buf, read, SNIFF_BYTES - read)
            if (n < 0) break
            read += n
        }
        if (!looksLikeXmltv(String(buf, 0, read, Charsets.UTF_8))) {
            runCatching { raw.close() }
            body.close()
            throw IOException("节目单内容不是 XMLTV（服务器 Content-Type 与实际内容不符）")
        }
        SequenceInputStream(ByteArrayInputStream(buf, 0, read), raw)
    }

    /** XMLTV 根元素 `<?xml` / `<tv` 出现得远比这早；粗判只为给出明确错误，真正校验在解析器 */
    private fun looksLikeXmltv(head: String): Boolean {
        val text = head.trimStart('\\uFEFF', ' ', '\n', '\r', '\t')
        return text.startsWith("<?xml") || text.contains("<tv")
    }

    private companion object {
        const val SNIFF_BYTES = 512
    }
}
