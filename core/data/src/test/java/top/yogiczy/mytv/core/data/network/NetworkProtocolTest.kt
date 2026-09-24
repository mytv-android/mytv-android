package top.yogiczy.mytv.core.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.File

class NetworkProtocolTest {

    @Before
    fun setUp() {
        Globals.cacheDir = File(System.getProperty("java.io.tmpdir"), "mytv_test_cache")
    }

    @Test
    fun `ftp url parse`() {
        val source = IptvSource(name = "a", url = "ftp://user:pass@192.168.1.2:2121/dir/tv.m3u")
        val endpoint = source.resolveNetworkEndpoint()!!

        assertEquals(NetworkProtocol.FTP, endpoint.protocol)
        assertEquals(false, endpoint.tls)
        assertEquals("192.168.1.2", endpoint.host)
        assertEquals(2121, endpoint.port)
        assertEquals("user", endpoint.userName)
        assertEquals("pass", endpoint.password)
        assertEquals("/dir/tv.m3u", endpoint.path)
    }

    @Test
    fun `ftp default port`() {
        val endpoint = IptvSource(url = "ftp://host/dir/tv.txt").resolveNetworkEndpoint()!!
        assertEquals(21, endpoint.port)
        assertEquals("/dir/tv.txt", endpoint.path)
    }

    @Test
    fun `ftps url parse`() {
        val endpoint = IptvSource(url = "ftps://host/tv.txt").resolveNetworkEndpoint()!!
        assertEquals(NetworkProtocol.FTP, endpoint.protocol)
        assertEquals(true, endpoint.tls)
        assertEquals(990, endpoint.port)
    }

    @Test
    fun `smb url parse with domain and share`() {
        val source = IptvSource(url = "smb://WORKGROUP\\user:pass@nas:445/share/dir/tv.m3u")
        val endpoint = source.resolveNetworkEndpoint()!!

        assertEquals(NetworkProtocol.SMB, endpoint.protocol)
        assertEquals("nas", endpoint.host)
        assertEquals(445, endpoint.port)
        assertEquals("user", endpoint.userName)
        assertEquals("pass", endpoint.password)
        assertEquals("WORKGROUP", endpoint.domain)
        assertEquals("/share/dir/tv.m3u", endpoint.path)
    }

    @Test
    fun `smb url parse with user at domain`() {
        val endpoint = IptvSource(url = "smb://user@domain:pass@nas/share/tv.m3u").resolveNetworkEndpoint()!!
        assertEquals("user", endpoint.userName)
        assertEquals("domain", endpoint.domain)
        assertEquals("pass", endpoint.password)
    }

    @Test
    fun `webdav url parse`() {
        val source = IptvSource(url = "webdav://user:pass@host/tv/tv.m3u")
        val endpoint = source.resolveNetworkEndpoint()!!

        assertEquals(NetworkProtocol.WEBDAV, endpoint.protocol)
        assertEquals(false, endpoint.tls)
        assertEquals(80, endpoint.port)
        assertEquals("/tv/tv.m3u", endpoint.path)
        assertEquals("http://host/tv/tv.m3u", endpoint.toHttpUrl())
    }

    @Test
    fun `webdavs url parse`() {
        val endpoint = IptvSource(url = "webdavs://host/tv.m3u").resolveNetworkEndpoint()!!
        assertEquals(NetworkProtocol.WEBDAV, endpoint.protocol)
        assertEquals(true, endpoint.tls)
        assertEquals(443, endpoint.port)
        assertEquals("https://host/tv.m3u", endpoint.toHttpUrl())
    }

    @Test
    fun `https url marked as webdav`() {
        val source = IptvSource(url = "https://host/tv.m3u", protocol = "webdav")
        val endpoint = source.resolveNetworkEndpoint()!!

        assertEquals(NetworkProtocol.WEBDAV, endpoint.protocol)
        assertEquals("https://host/tv.m3u", endpoint.toHttpUrl())
    }

    @Test
    fun `protocol field overrides url scheme`() {
        val endpoint = IptvSource(url = "ftp://host/tv.m3u", protocol = "ftps").resolveNetworkEndpoint()!!
        assertEquals(true, endpoint.tls)
    }

    @Test
    fun `http url without protocol is not a network protocol source`() {
        assertNull(IptvSource(url = "http://host/tv.m3u").resolveNetworkEndpoint())
        assertNull(IptvSource(url = "https://host/tv.m3u", protocol = "auto").resolveNetworkEndpoint())
        assertNull(IptvSource(url = "https://host/tv.m3u", protocol = "http").resolveNetworkEndpoint())
    }

    @Test
    fun `local source is never a network protocol source`() {
        assertNull(IptvSource(url = "/path/tv.m3u", sourceType = 1, protocol = "ftp").resolveNetworkEndpoint())
    }

    @Test
    fun `credentials from fields when url has none`() {
        val source = IptvSource(
            url = "ftp://host/dir/tv.m3u",
            userName = "fieldUser",
            password = "fieldPass",
            port = 2121,
        )
        val endpoint = source.resolveNetworkEndpoint()!!

        assertEquals("fieldUser", endpoint.userName)
        assertEquals("fieldPass", endpoint.password)
        assertEquals(2121, endpoint.port)
    }

    @Test
    fun `credentials in url win over fields`() {
        val source = IptvSource(
            url = "ftp://urlUser:urlPass@host/tv.m3u",
            userName = "fieldUser",
            password = "fieldPass",
        )
        val endpoint = source.resolveNetworkEndpoint()

        assertEquals("urlUser", endpoint!!.userName)
        assertEquals("urlPass", endpoint.password)
    }

    @Test
    fun `path is decoded and spaces kept encoded for http url`() {
        val endpoint = IptvSource(url = "webdav://host/tv%20dir/%E7%95%AA%E7%BB%84.m3u")
            .resolveNetworkEndpoint()!!

        assertEquals("/tv dir/番组.m3u", endpoint.path)
        assertEquals("http://host/tv%20dir/%E7%95%AA%E7%BB%84.m3u", endpoint.toHttpUrl())
    }

    @Test
    fun `non default port is kept in http url`() {
        val endpoint = IptvSource(url = "webdav://host:8081/tv.m3u").resolveNetworkEndpoint()!!
        assertEquals("http://host:8081/tv.m3u", endpoint.toHttpUrl())
    }

    @Test
    fun `cache file name is stable after new optional fields`() {
        val a = IptvSource(name = "源A", url = "http://a/tv.m3u")
        assertEquals(a.cacheFileName("txt"), a.copy(protocol = "webdav", port = 8080).cacheFileName("txt"))
    }

    @Test
    fun `ku9 json scheme detect`() {
        assertTrue(Ku9Json.isKu9Json("ku9-json://https://host/ch.json"))
        assertTrue(Ku9Json.isKu9Json("KU9-JSON://https://host/ch.json"))
    }
}
