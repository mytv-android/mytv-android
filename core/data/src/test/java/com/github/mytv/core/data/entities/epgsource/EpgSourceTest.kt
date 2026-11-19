package com.github.mytv.core.data.entities.epgsource

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.core.data.entities.iptvsource.IptvSource

class EpgSourceTest {
    @Test
    fun type_prefersExplicitFormatOverUrl() {
        val source = EpgSource(name = "sptv", url = "sptv://1.2.3.4/{name}", format = "SPTV")

        assertEquals(EpgSourceType.SPTV, source.type)
        // format 优先于 URL 探测：即使链接是 sptv://，显式指定 XML 也按 XML 解析
        assertEquals(
            EpgSourceType.XML,
            EpgSource(url = "sptv://1.2.3.4/{name}", format = "xml").type,
        )
    }

    @Test
    fun type_fallsBackToUrlWhenFormatMissingOrUnknown() {
        assertEquals(EpgSourceType.DIYP, EpgSource(url = "diyp://1.2.3.4/{name}/{date}").type)
        assertEquals(EpgSourceType.LOVETV, EpgSource(url = "lovetv://1.2.3.4/{name}/{date}").type)
        assertEquals(EpgSourceType.SPTV, EpgSource(url = "sptv://1.2.3.4/{name}").type)
        assertEquals(EpgSourceType.XML, EpgSource(url = "http://1.2.3.4/all.xml").type)
        assertEquals(EpgSourceType.XML_GZ, EpgSource(url = "http://1.2.3.4/all.xml.gz").type)

        // format 无法识别时视为未指定，回退按 URL 探测
        assertEquals(
            EpgSourceType.XML_GZ,
            EpgSource(url = "http://1.2.3.4/all.xml.gz", format = "unknown").type,
        )
        assertEquals(
            EpgSourceType.DIYP,
            EpgSource(url = "diyp://1.2.3.4/{name}/{date}", format = "  ").type,
        )
        assertNull(EpgSourceType.fromName(null))
    }

    @Test
    fun decode_keepsOldJsonWithoutNewFields() {
        // 旧版配置只有 name+url，新增字段必须能缺省解码
        val source = Json.decodeFromString(
            EpgSource.serializer(),
            """{"name":"默认节目单","url":"http://1.2.3.4/all.xml"}""",
        )

        assertEquals(EpgSource(name = "默认节目单", url = "http://1.2.3.4/all.xml"), source)
        assertNull(source.format)
        assertEquals(-1, source.cacheHour)
        assertEquals(0, source.timeZoneOffset)
        assertEquals(false, source.externalStorage)
    }

    @Test
    fun type_detectsStalkerPortal() {
        assertEquals(EpgSourceType.STALKER, EpgSource(url = "stalker://epg").type)
        assertEquals(
            EpgSourceType.STALKER,
            EpgSource(url = "stalker://epg/abc", format = "STALKER").type,
        )
    }

    @Test
    fun fromIptvSource_carriesStalkerIdentity() {
        val iptv = IptvSource(
            name = "portal",
            url = "http://host/c/",
            sourceType = 3,
            mac = "00:1A:79:00:00:00",
        )

        val epg = EpgSource.fromIptvSource(iptv, "stalker://epg")

        assertEquals("portal", epg.name)
        assertEquals(EpgSourceType.STALKER, epg.type)
        assertEquals("http://host/c/", epg.stalkerPortalUrl)
        assertEquals("00:1A:79:00:00:00", epg.stalkerMac)
        assertTrue(epg.url.startsWith("stalker://epg/"))
    }

    @Test
    fun fromIptvSource_carriesSourceProxy() {
        val iptv = IptvSource(
            name = "xtream",
            url = "http://host:8080",
            sourceType = 2,
            httpProxy = "socks5://127.0.0.1:1080",
        )

        val xmltv = EpgSource.fromIptvSource(iptv, "http://host:8080/xmltv.php?username=u&password=p")
        assertEquals("socks5://127.0.0.1:1080", xmltv.httpProxy)

        val stalker = EpgSource.fromIptvSource(iptv.copy(sourceType = 3), "stalker://epg")
        assertEquals("socks5://127.0.0.1:1080", stalker.httpProxy)
    }

    @Test
    fun decode_runtimeProxyIsNotPersisted() {
        // 订阅源代理是运行期字段，不参与持久化
        val source = Json.decodeFromString(
            EpgSource.serializer(),
            """{"name":"默认节目单","url":"http://1.2.3.4/all.xml"}""",
        )
        assertNull(source.httpProxy)
    }

    @Test
    fun cacheFileName_keepsLegacyInternalPath() {
        val source = EpgSource(name = "默认节目单", url = "http://1.2.3.4/all.xml")

        assertEquals(
            "epg_source_cache/epg_source_${source.hashCode().toUInt().toString(16)}.json",
            source.cacheFileName("json"),
        )
    }
}

