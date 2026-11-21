package com.github.mytv.core.data.repositories.epg.fetcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.util.zip.GZIPInputStream

/**
 * 节目单xml.gz数据获取
 */
class XmlGzEpgFetcher : EpgFetcher {
    override fun isSupport(url: String, contentType: String?): Boolean {
        if (url.split("?").first().endsWith(".gz", ignoreCase = true)) return true
        return contentType?.contains("gz", ignoreCase = true) == true
    }

    override suspend fun fetch(body: ResponseBody) = withContext(Dispatchers.IO) {
        val gzip = try {
            GZIPInputStream(BufferedInputStream(body.byteStream(), 8192))
        } catch (e: Exception) {
            body.close()
            throw e
        }
        object : FilterInputStream(gzip) {
            override fun close() {
                try { `in`.close() } finally { body.close() }
            }
        }
    }
}
