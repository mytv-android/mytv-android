package top.yogiczy.mytv.core.data.repositories.epg.fetcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * 节目单xml.gz数据获取
 */
class XmlGzEpgFetcher : EpgFetcher {
    override fun isSupport(url: String, contentType: String?): Boolean {
        if (contentType == null) return url.split("?").first().endsWith(".gz")
        return contentType.contains("gz", ignoreCase = true)
    }

    override suspend fun fetch(body: ResponseBody) = withContext(Dispatchers.IO) {
        val gzip = GZIPInputStream(BufferedInputStream(body.byteStream(), 8192))
        object : FilterInputStream(gzip) {
            override fun close() {
                try { `in`.close() } finally { body.close() }
            }
        }
    }
}