package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AheadSegmentCacheTest {
    private var now = 1_000L

    @Test
    fun wholeResourceEntryServesFullAndPartialReads() {
        val cache = cache()
        assertTrue(cache.put(cache.generation, SEG1, 0L, body(100), completeResource = true, contentType = "video/mp2t"))

        assertHit(cache.lookup(SEG1, 0L, UNSET), 0, 100)
        assertEquals("video/mp2t", cache.lookup(SEG1, 0L, UNSET)?.entry?.contentType)
        assertHit(cache.lookup(SEG1, 10L, 20L), 10, 30)
        assertHit(cache.lookup(SEG1, 90L, 10L), 90, 100)
        // 整资源条目从中间读到末尾也能满足
        assertHit(cache.lookup(SEG1, 10L, UNSET), 10, 100)

        assertNull(cache.lookup(SEG1, 90L, 11L))
        assertNull(cache.lookup(SEG1, 100L, UNSET))
        assertNull(cache.lookup(SEG1, 0L, 0L))
        assertNull(cache.lookup(SEG2, 0L, UNSET))
    }

    @Test
    fun rangeEntryOnlyServesRangesInsideItsBody() {
        val cache = cache()
        assertTrue(cache.put(cache.generation, SEG1, 1_000L, body(100), completeResource = false))

        assertHit(cache.lookup(SEG1, 1_000L, 100L), 0, 100)
        assertHit(cache.lookup(SEG1, 1_050L, 50L), 50, 100)

        // 资源总长未知：读到末尾的请求不能用一段范围满足
        assertNull(cache.lookup(SEG1, 1_000L, UNSET))
        assertNull(cache.lookup(SEG1, 999L, 10L))
        assertNull(cache.lookup(SEG1, 1_050L, 51L))
        assertNull(cache.lookup(SEG1, 0L, 100L))
    }

    @Test
    fun rangeLookupPicksTheCoveringEntryAndMissesAcrossEntries() {
        val cache = cache()
        assertTrue(cache.put(cache.generation, SEG1, 0L, body(100), completeResource = false))
        assertTrue(cache.put(cache.generation, SEG1, 100L, body(100), completeResource = false))

        val hit = cache.lookup(SEG1, 150L, 50L)
        assertHit(hit, 50, 100)
        assertEquals(100L, hit?.entry?.offset)
        // 跨两条拼接不支持，交回网络
        assertNull(cache.lookup(SEG1, 50L, 100L))
    }

    @Test
    fun putRejectsInvalidBodies() {
        val cache = cache()
        assertFalse(cache.put(cache.generation, SEG1, 10L, body(10), completeResource = true))
        assertFalse(cache.put(cache.generation, SEG1, 0L, ByteArray(0), completeResource = true))
        assertFalse(cache.put(cache.generation, SEG1, -1L, body(10), completeResource = false))
        assertEquals(0, cache.entryCount)
        assertEquals(0L, cache.sizeBytes)
    }

    @Test
    fun consumeRemovesEntryAndFreesBytes() {
        val cache = cache()
        cache.put(cache.generation, SEG1, 0L, body(100), completeResource = true)
        cache.put(cache.generation, SEG2, 0L, body(50), completeResource = true)
        assertEquals(150L, cache.sizeBytes)

        val entry = requireNotNull(cache.lookup(SEG1, 0L, UNSET)).entry
        cache.consume(entry)
        assertEquals(1, cache.entryCount)
        assertEquals(50L, cache.sizeBytes)
        assertNull(cache.lookup(SEG1, 0L, UNSET))

        // 重复消费不会多扣
        cache.consume(entry)
        assertEquals(1, cache.entryCount)
        assertEquals(50L, cache.sizeBytes)
    }

    @Test
    fun consumeIgnoresEntryThatWasReplaced() {
        val cache = cache()
        cache.put(cache.generation, SEG1, 0L, body(100), completeResource = true)
        val old = requireNotNull(cache.lookup(SEG1, 0L, UNSET)).entry
        cache.put(cache.generation, SEG1, 0L, body(80, seed = 7), completeResource = true)
        assertEquals(1, cache.entryCount)
        assertEquals(80L, cache.sizeBytes)

        cache.consume(old)
        assertEquals(1, cache.entryCount)
        assertEquals(80L, cache.sizeBytes)
        assertEquals(80, cache.lookup(SEG1, 0L, UNSET)?.entry?.body?.size)
    }

    @Test
    fun entryCountCapEvictsLeastRecentlyUsed() {
        val cache = cache(maxEntries = 3)
        cache.put(cache.generation, "http://h/a.ts", 0L, body(10), completeResource = true)
        cache.put(cache.generation, "http://h/b.ts", 0L, body(10), completeResource = true)
        cache.put(cache.generation, "http://h/c.ts", 0L, body(10), completeResource = true)
        // 读一次 a：最近最少使用变成 b
        assertNotNull(cache.lookup("http://h/a.ts", 0L, UNSET))

        assertTrue(cache.put(cache.generation, "http://h/d.ts", 0L, body(10), completeResource = true))

        assertEquals(3, cache.entryCount)
        assertEquals(30L, cache.sizeBytes)
        assertNull(cache.lookup("http://h/b.ts", 0L, UNSET))
        assertNotNull(cache.lookup("http://h/a.ts", 0L, UNSET))
        assertNotNull(cache.lookup("http://h/c.ts", 0L, UNSET))
        assertNotNull(cache.lookup("http://h/d.ts", 0L, UNSET))
    }

    @Test
    fun byteCapEvictsOldestUntilNewEntryFits() {
        val cache = cache(maxBytes = 300L, maxEntryBytes = 300L)
        cache.put(cache.generation, "http://h/a.ts", 0L, body(100), completeResource = true)
        cache.put(cache.generation, "http://h/b.ts", 0L, body(100), completeResource = true)
        cache.put(cache.generation, "http://h/c.ts", 0L, body(100), completeResource = true)
        assertEquals(300L, cache.sizeBytes)

        // 300 + 150 超限；淘汰 a 后 200 + 150 = 350 仍超，再淘汰 b 后 100 + 150 = 250 放得下
        assertTrue(cache.put(cache.generation, "http://h/d.ts", 0L, body(150), completeResource = true))

        assertEquals(2, cache.entryCount)
        assertEquals(250L, cache.sizeBytes)
        assertNull(cache.lookup("http://h/a.ts", 0L, UNSET))
        assertNull(cache.lookup("http://h/b.ts", 0L, UNSET))
        assertNotNull(cache.lookup("http://h/c.ts", 0L, UNSET))
        assertNotNull(cache.lookup("http://h/d.ts", 0L, UNSET))
    }

    @Test
    fun oversizeEntriesAreRejectedWithoutEvictingOthers() {
        val cache = cache(maxBytes = 300L, maxEntryBytes = 200L)
        assertEquals(200L, cache.entryLimitBytes)
        assertTrue(cache.put(cache.generation, SEG1, 0L, body(200), completeResource = true))
        assertFalse(cache.put(cache.generation, SEG2, 0L, body(201), completeResource = true))
        assertEquals(1, cache.entryCount)
        assertEquals(200L, cache.sizeBytes)

        // 单条上限不超过总量上限
        val small = cache(maxBytes = 150L, maxEntryBytes = 200L)
        assertEquals(150L, small.entryLimitBytes)
        assertFalse(small.put(small.generation, SEG1, 0L, body(151), completeResource = true))
        assertTrue(small.put(small.generation, SEG1, 0L, body(150), completeResource = true))
    }

    @Test
    fun entriesExpireAfterTtl() {
        val cache = cache()
        cache.put(cache.generation, SEG1, 0L, body(100), completeResource = true)

        now = 1_000L + 119_999L
        assertNotNull(cache.lookup(SEG1, 0L, UNSET))

        now = 1_000L + 120_000L
        assertNull(cache.lookup(SEG1, 0L, UNSET))
        assertEquals(0, cache.entryCount)
        assertEquals(0L, cache.sizeBytes)
    }

    @Test
    fun putPurgesExpiredEntries() {
        val cache = cache()
        cache.put(cache.generation, SEG1, 0L, body(100), completeResource = true)
        now += 120_000L
        cache.put(cache.generation, SEG2, 0L, body(40), completeResource = true)

        assertEquals(1, cache.entryCount)
        assertEquals(40L, cache.sizeBytes)
    }

    @Test
    fun clearDropsEntriesAndRejectsStaleGenerationWrites() {
        val cache = cache()
        val oldGeneration = cache.generation
        assertTrue(cache.put(oldGeneration, SEG1, 0L, body(100), completeResource = true))

        cache.clear()

        assertEquals(0, cache.entryCount)
        assertEquals(0L, cache.sizeBytes)
        assertEquals(oldGeneration + 1, cache.generation)
        assertFalse(cache.isCurrent(oldGeneration))
        assertTrue(cache.isCurrent(cache.generation))
        assertFalse(cache.put(oldGeneration, SEG1, 0L, body(100), completeResource = true))
        assertTrue(cache.put(cache.generation, SEG1, 0L, body(100), completeResource = true))
    }

    @Test
    fun defaultCapsFollowHeapSize() {
        assertEquals(16L * MB, AheadSegmentCache.defaultMaxBytes(512L * MB))
        assertEquals(16L * MB, AheadSegmentCache.defaultMaxBytes(256L * MB))
        assertEquals(8L * MB, AheadSegmentCache.defaultMaxBytes(128L * MB))
        assertEquals(16L * MB, AheadSegmentCache.defaultMaxBytes(Long.MAX_VALUE))

        val large = AheadSegmentCache(maxBytes = AheadSegmentCache.defaultMaxBytes(512L * MB)) { now }
        assertEquals(8L * MB, large.entryLimitBytes)
        // 小堆：总量 4 MB，单条也只能到 4 MB
        val tiny = AheadSegmentCache(maxBytes = AheadSegmentCache.defaultMaxBytes(64L * MB)) { now }
        assertEquals(4L * MB, tiny.maxBytes)
        assertEquals(4L * MB, tiny.entryLimitBytes)
    }

    @Test
    fun defaultEntryCapIsSix() {
        val cache = AheadSegmentCache(maxBytes = 16L * MB) { now }
        for (i in 0 until 7) {
            assertTrue(cache.put(cache.generation, "http://h/$i.ts", 0L, body(1), completeResource = true))
        }

        assertEquals(6, cache.entryCount)
        assertNull(cache.lookup("http://h/0.ts", 0L, UNSET))
        assertNotNull(cache.lookup("http://h/6.ts", 0L, UNSET))
    }

    @Test
    fun onlyPlainHttpGetWithoutGzipFlagIsCacheable() {
        val get = DataSpec.HTTP_METHOD_GET
        assertTrue(AheadSegmentCache.isCacheableSegmentRequest("https", get, false, 0))
        assertTrue(
            AheadSegmentCache.isCacheableSegmentRequest(
                "HTTP",
                get,
                false,
                DataSpec.FLAG_MIGHT_NOT_USE_FULL_NETWORK_SPEED,
            ),
        )

        // 清单、播放列表、密钥都带 FLAG_ALLOW_GZIP
        assertFalse(AheadSegmentCache.isCacheableSegmentRequest("https", get, false, DataSpec.FLAG_ALLOW_GZIP))
        assertFalse(
            AheadSegmentCache.isCacheableSegmentRequest(
                "https",
                get,
                false,
                DataSpec.FLAG_ALLOW_GZIP or DataSpec.FLAG_MIGHT_NOT_USE_FULL_NETWORK_SPEED,
            ),
        )
        assertFalse(AheadSegmentCache.isCacheableSegmentRequest("https", DataSpec.HTTP_METHOD_POST, false, 0))
        assertFalse(AheadSegmentCache.isCacheableSegmentRequest("https", get, true, 0))
        assertFalse(AheadSegmentCache.isCacheableSegmentRequest("file", get, false, 0))
        assertFalse(AheadSegmentCache.isCacheableSegmentRequest(null, get, false, 0))
    }

    private fun cache(
        maxBytes: Long = 1_000L,
        maxEntries: Int = 6,
        maxEntryBytes: Long = 500L,
        ttlMs: Long = 120_000L,
    ) = AheadSegmentCache(maxBytes, maxEntries, maxEntryBytes, ttlMs) { now }

    private fun body(size: Int, seed: Int = 0) = ByteArray(size) { (it + seed).toByte() }

    private fun assertHit(hit: AheadSegmentCache.Hit?, start: Int, end: Int) {
        requireNotNull(hit)
        assertEquals(start, hit.start)
        assertEquals(end, hit.end)
    }

    private companion object {
        const val SEG1 = "https://cdn.example/live/seg1.ts"
        const val SEG2 = "https://cdn.example/live/seg2.ts"
        val UNSET: Long = C.LENGTH_UNSET.toLong()
        const val MB = 1024L * 1024L
    }
}
