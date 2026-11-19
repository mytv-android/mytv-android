package com.github.mytv.android.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class McpTimeTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")

    @Test
    fun formatsWithColonSeparatedOffset() {
        // 2026-11-19T20:30:00+08:00
        val epoch = 1_795_091_400_000L
        assertEquals("2026-11-19T20:30:00+08:00", McpTime.format(epoch, zone))
    }

    @Test
    fun parsesIsoWithOffset() {
        val epoch = McpTime.parse("2026-11-19T20:30:00+08:00")
        assertNotNull(epoch)
        assertEquals(1_795_091_400_000L, epoch)
    }

    @Test
    fun parsesUtcZulu() {
        val epoch = McpTime.parse("2026-11-19T12:30:00Z")
        assertNotNull(epoch)
        assertEquals(1_795_091_400_000L, epoch)
    }

    @Test
    fun parsesClockTimeAsToday() {
        val now = 1_795_091_400_000L // 2026-11-19 20:30 +08:00
        val expected = McpTime.parse("2026-11-19T08:15:00+08:00")
        assertNotNull(expected)

        withDefaultZone(zone) {
            val parsed = McpTime.parse("08:15", now)
            assertNotNull(parsed)
            assertEquals(expected, parsed)
        }
    }

    /** HH:mm 按设备默认时区解释「当天」，测试里要显式指定才能跨机器稳定 */
    private fun <T> withDefaultZone(zone: TimeZone, block: () -> T): T {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(zone)
        return try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun rejectsGarbage() {
        assertNull(McpTime.parse("tomorrow"))
        assertNull(McpTime.parse("25:00", 0L))
        assertNull(McpTime.parse(null))
        assertNull(McpTime.parse("  "))
    }
}
