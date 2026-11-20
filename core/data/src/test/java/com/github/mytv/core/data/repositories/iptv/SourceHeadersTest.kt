package com.github.mytv.core.data.repositories.iptv

import com.github.mytv.core.data.entities.iptvsource.IptvSource
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceHeadersTest {
    @Test
    fun parseSourceHeaders_validJson() {
        val headers = parseSourceHeaders("""{"User-Agent":"UA","Referer":"https://a.com","Cookie":"k=v"}""")
        assertEquals(
            mapOf("User-Agent" to "UA", "Referer" to "https://a.com", "Cookie" to "k=v"),
            headers,
        )
    }

    @Test
    fun parseSourceHeaders_blankOrInvalid_returnsEmpty() {
        assertEquals(emptyMap<String, String>(), parseSourceHeaders(null))
        assertEquals(emptyMap<String, String>(), parseSourceHeaders("   "))
        assertEquals(emptyMap<String, String>(), parseSourceHeaders("not-json"))
    }

    @Test
    fun parseSourceHeaders_dropsBlankEntries() {
        val headers = parseSourceHeaders("""{"Referer":"https://a.com","Cookie":""," ":""}""")
        assertEquals(mapOf("Referer" to "https://a.com"), headers)
    }

    @Test
    fun resolvedHeaders_uaFieldWinsAndMerges() {
        val source = IptvSource(
            httpUserAgent = "FieldUA",
            httpHeaders = """{"User-Agent":"JsonUA","Referer":"https://a.com"}""",
        )
        val headers = source.resolvedHeaders()
        assertEquals("FieldUA", headers["User-Agent"])
        assertEquals("https://a.com", headers["Referer"])
    }

    @Test
    fun resolvedHeaders_jsonUaWhenNoField() {
        val source = IptvSource(httpHeaders = """{"User-Agent":"JsonUA"}""")
        assertEquals("JsonUA", source.resolvedHeaders()["User-Agent"])
    }

    @Test
    fun resolvedHeaders_empty() {
        assertEquals(emptyMap<String, String>(), IptvSource().resolvedHeaders())
        assertEquals(emptyMap<String, String>(), IptvSource(httpUserAgent = "").resolvedHeaders())
    }
}
