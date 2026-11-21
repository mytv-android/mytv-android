package com.github.mytv.core.data.repositories.epg.fetcher

import com.github.mytv.core.data.repositories.epg.epgContentTypeForFetcher
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun isSupport_xmlAndTextOnly() {
        // 合法 XMLTV 常被标成 text/plain、text/html，这两种要收
        assertTrue(fetcher.isSupport("http://a/epg", "text/plain"))
        assertTrue(fetcher.isSupport("http://a/epg", "text/xml"))
        assertTrue(fetcher.isSupport("http://a/epg", "text/html; charset=utf-8"))
        assertTrue(fetcher.isSupport("http://a/epg", "application/xml"))
        assertTrue(fetcher.isSupport("http://a/epg", "application/xhtml+xml"))
        // gz 归 XmlGzEpgFetcher，其余类型不收（由 DefaultEpgFetcher 兜底）
        assertFalse(fetcher.isSupport("http://a/epg", "application/gzip"))
        assertFalse(fetcher.isSupport("http://a/epg", "application/json"))
        assertFalse(fetcher.isSupport("http://a/epg", "application/octet-stream"))
        // content-type 缺失时按 URL 判断
        assertTrue(fetcher.isSupport("http://a/epg.xml", null))
        assertFalse(fetcher.isSupport("http://a/epg", null))
    }

    @Test
    fun contentTypeForFetcher_gzFirstThenXmlOrText() {
        // gz 优先，且线索可能只在 content-disposition 的文件名里
        assertEquals("application/gzip", epgContentTypeForFetcher("application/gzip", null))
        assertEquals(
            "attachment; filename=epg.xml.gz",
            epgContentTypeForFetcher("text/html", "attachment; filename=epg.xml.gz"),
        )
        // 补放行 text：这是原先被漏掉、导致节目单为空的那一类
        assertEquals("text/plain", epgContentTypeForFetcher("text/plain", null))
        assertEquals("application/xml", epgContentTypeForFetcher("application/xml", null))
        // 都不匹配时原样返回 content-type，由 fetcher 自行拒绝
        assertEquals("application/json", epgContentTypeForFetcher("application/json", null))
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
    fun fetch_skipsUtf8BomAndLeadingWhitespace() = runBlocking {
        // 有的服务器会在 XML 前带 UTF-8 BOM；用码点构造，源码里不出现不可见字符
        val bom = 0xFEFF.toChar().toString()
        val xml = bom + "\n  " + """<?xml version="1.0"?><tv></tv>"""
        val stream = fetcher.fetch(bodyOf(xml, "text/xml"))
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
