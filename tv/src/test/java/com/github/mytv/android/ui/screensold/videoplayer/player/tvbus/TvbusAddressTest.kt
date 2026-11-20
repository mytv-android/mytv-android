package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tvbus 地址解码的 golden vector 测试。
 *
 * 前四组向量来自上游与第三方落地的既知结论（官方 demo 频道、NativeWasmTv 单测期望值），
 * 算法只要被改动就会在这里挂掉——改算法前先确认新向量，别直接改期望值。
 */
class TvbusAddressTest {

    @Test
    fun decodeGoldenVectors() {
        assertEquals(
            "sop://brk7mas2yv.livepocket.app:443/11",
            TvbusAddress.decode("tvbus://4ZACZkKJitMUWJmnmYe7gJb5koaGhv8b1JcvwSoCeT5936qBL14MEVGtaBefW"),
        )
        assertEquals(
            "sop://brk7mas2yv.livepocket.app:443/12",
            TvbusAddress.decode("tvbus://5EJDj97SMeKKB8MWLNTe1AenAPmJp38C72BTkvBvTvxfiBVnGBAnhuEEe8jdj"),
        )
        assertEquals(
            "sop://127.0.0.1:53812/6000",
            TvbusAddress.decode("tvbus://38TRb4vQYyBPj58zv1KcJv99R91XqmVfsdVpqmKkTZHoW8xd1k"),
        )
        assertEquals(
            "sop://broker.6868a.cc:443/23111",
            TvbusAddress.decode("tvbus://8NLd2KqJ344hKdRuGDAYc83JBWr6yihTGB8GhoswrKDXE3KGA6"),
        )
    }

    @Test
    fun decodePassesPlainSopThrough() {
        assertEquals("sop://host.example.com:80/123", TvbusAddress.decode("sop://host.example.com:80/123"))
    }

    @Test
    fun decodeRejectsBrokenAddresses() {
        // 0 不在 Base58 字母表里
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.decode("tvbus://invalid0") }
        // 太短，凑不出一个 8 字节块
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.decode("tvbus://111") }
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.decode("tvbus://") }
    }

    @Test
    fun matchesAcceptsTvbusAndSopOnly() {
        assertTrue(TvbusAddress.matches("tvbus://4ZACZkKJitMUWJmnmYe7gJb5koaGhv8b1JcvwSoCeT5936qBL14MEVGtaBefW"))
        assertTrue(TvbusAddress.matches("sop://host/123"))
        assertTrue(TvbusAddress.matches("TVBUS://4ZACZkKJitMUWJmnmYe7gJb5koaGhv8b1JcvwSoCeT5936qBL14MEVGtaBefW"))
        assertTrue(TvbusAddress.matches("SOP://host/123"))
        assertFalse(TvbusAddress.matches("http://host/live.m3u8"))
        assertFalse(TvbusAddress.matches("rtp://239.0.0.1:1234"))
        assertFalse(TvbusAddress.matches(null))
        assertFalse(TvbusAddress.matches(""))
        assertFalse(TvbusAddress.matches("   "))
    }

    @Test
    fun routePicksSchemeByPort() {
        val plain = TvbusAddress.route("sop://host.example.com:80/123")
        assertEquals("http://host.example.com:80", plain.broker)
        assertEquals("/123", plain.path)

        val tls = TvbusAddress.route("sop://host.example.com:443/123")
        assertEquals("https://host.example.com:443", tls.broker)
        assertEquals("/123", tls.path)

        val withQuery = TvbusAddress.route("sop://host.example.com:80/123?a=b")
        assertEquals("/123?a=b", withQuery.path)
    }

    @Test
    fun routeRejectsLoopbackSources() {
        // 公开列表里绝大多数地址解出来就是本机 broker：原 App 自己设备上的服务，拿过来也播不了
        assertThrows(TvbusAddressException::class.java) {
            TvbusAddress.route("tvbus://38TRb4vQYyBPj58zv1KcJv99R91XqmVfsdVpqmKkTZHoW8xd1k")
        }
        assertThrows(TvbusAddressException::class.java) {
            TvbusAddress.route("sop://127.0.0.1:53812/6000")
        }
        assertThrows(TvbusAddressException::class.java) {
            TvbusAddress.route("sop://localhost:53812/6000")
        }
    }

    @Test
    fun routeRejectsAuthAndUserInfoAddresses() {
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.route("sop://host:80/6000@app") }
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.route("sop://user:pass@host/123") }
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.route("sop://host:80") }
        assertThrows(TvbusAddressException::class.java) { TvbusAddress.route("http://host/123") }
    }
}
