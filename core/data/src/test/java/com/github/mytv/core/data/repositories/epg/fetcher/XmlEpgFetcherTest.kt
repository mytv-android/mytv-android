package com.github.mytv.core.data.repositories.epg.fetcher

import com.github.mytv.core.data.repositories.epg.epgContentTypeForFetcher
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class XmlEpgFetcherTest {
    private val fetcher = XmlEpgFetcher()

    private fun bodyOf(text: String, contentType: String?): ResponseBody = object : ResponseBody() {
        override fun contentType() = contentType?.toMediaTypeOrNull()
        override fun source() = text.byteInputStream().source().buffer()
    }

    @Test
    fun isSupport_acceptsAnyContentType() {
        // 不再凭 Content-Type 拒绝下载：合法 XMLTV 被服务器标成 text/html 很常见
        assertTrue(fetcher.isSupport("http://a/epg", "text/html; charset=utf-8"))
        assertTrue(fetcher.isSupport("http://a/epg", "text/plain"))
        assertTrue(fetcher.isSupport("http://a/epg", "application/octet-stream"))
        assertTrue(fetcher.isSupport("http://a/epg", "application/json"))
        assertTrue(fetcher.isSupport("http://a/epg", null))
        assertTrue(fetcher.isSupport("http://a/epg.php", null))
    }

    @Test
    fun contentTypeForFetcher_gzHintFirstThenFallback() {
        // gz 在 content-type
        assertEquals("application/gzip", epgContentTypeForFetcher("application/gzip", null))
        // gz 只在 content-disposition（文件名带 .gz）
        assertEquals(
            "attachment; filename=epg.xml.gz",
            epgContentTypeForFetcher("text/html", "attachment; filename=epg.xml.gz"),
        )
        // 没有 gz：原样返回 content-type，由 fetcher 按内容判定
        assertEquals("text/html", epgContentTypeForFetcher("text/html", null))
        assertEquals(null, epgContentTypeForFetcher(null, null))
    }

    @Test
    fun fetch_readsXmltvWhenContentTypeIsHtml() = runBlocking {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><tv generator-info-name="test"></tv>"""
        val stream = fetcher.fetch(bodyOf(xml, "text/html"))
        assertEquals(xml, stream.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun fetch_shortXmltvBelowSniffLimit() = runBlocking {
        // 小于嗅探长度也不能抛 EOFException，要完整读回
        val xml = """<?xml version="1.0"?><tv></tv>"""
        val stream = fetcher.fetch(bodyOf(xml, "text/html"))
        assertEquals(xml, stream.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun fetch_longXmltvReassemblesHeadAndRest() = runBlocking {
        // 跨过嗅探长度：头部与剩余部分必须无缝拼回
        val filler = "x".repeat(2000)
        val xml = """<?xml version="1.0" encoding="UTF-8"?><tv generator-info-name="t"><!-- $filler --></tv>"""
        val stream = fetcher.fetch(bodyOf(xml, "text/html"))
        assertEquals(xml, stream.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun fetch_rejectsNonXml() = runBlocking {
        val body = bodyOf("<!DOCTYPE html><html><body>404 Not Found</body></html>", "text/html")
        try {
            fetcher.fetch(body).use { it.readBytes() }
            fail("应抛出 IOException")
        } catch (ex: IOException) {
            assertTrue(ex.message!!.contains("不是 XMLTV"))
        }
    }
}
