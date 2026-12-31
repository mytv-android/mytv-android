package com.github.mytv.android
import org.junit.Test
import org.junit.Assert.*
class MenuCacheTest {
    private val guide = Any()
    private val channel = Any()
    private val recent = Any()
    private val now = System.currentTimeMillis()
    private fun store(c: Any = channel, start: Long=now-1000, end: Long=now+60000) =
        MenuCache.store(guide,c,recent,start,end)
    @Test fun warmOpen() {
        store()
        assertSame(recent, MenuCache.read(guide,channel))
        assertNull(MenuCache.read(Any(),channel))
        assertNull(MenuCache.read(guide,Any()))
    }
    @Test fun rejectInvalidTime() {
        store(end=now-1)
        store(start=now+30000)
        assertNull(MenuCache.read(guide,channel))
    }
    @Test fun expiry() {
        store(end=now+50)
        Thread.sleep(75)
        assertNull(MenuCache.read(guide,channel))
    }
    @Test fun bounded() {
        val list=List(129) { Any() }
        list.forEach { store(it) }
        assertNull(MenuCache.read(guide,list.first()))
        assertSame(recent,MenuCache.read(guide,list[1]))
    }
}
