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
 * 合法 XMLTV 常被服务器标成 text/plain、text/html（存成本地 xml 又能正常解析就是这种），
 * 所以 content-type 带 text 也按 XML 收下；gz 归 [XmlGzEpgFetcher]，其余类型不收。
 * 收下后再按内容嗅探一次，确认不是 XML 就明确报错，免得把错误页当成节目单。
 */
class XmlEpgFetcher : EpgFetcher {
    override fun isSupport(url: String, contentType: String?): Boolean {
        if (contentType == null) return url.split("?").first().endsWith(".xml")
        val type = contentType.lowercase()
        if (type.contains("gz")) return false
        return type.contains("xml") || type.contains("text")
    }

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
        // 跳过 UTF-8 BOM(0xFEFF) 与空白：有的服务器会在 XML 前带 BOM
        val text = head.dropWhile { it.code == 0xFEFF || it.isWhitespace() }
        return text.startsWith("<?xml") || text.contains("<tv")
    }

    private companion object {
        const val SNIFF_BYTES = 512
    }
}
