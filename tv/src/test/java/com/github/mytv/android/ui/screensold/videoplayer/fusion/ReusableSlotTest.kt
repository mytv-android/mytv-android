package com.github.mytv.android.ui.screensold.videoplayer.fusion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 声音一路 Media3 复用池的借还规则：跨会话复用一个实例、同时只借给一个会话、播放页销毁时才销毁 */
class ReusableSlotTest {
    private class Player

    private var created = 0
    private val resets = mutableListOf<Player>()
    private val destroyed = mutableListOf<Player>()

    private val slot = ReusableSlot(
        create = {
            created++
            Player()
        },
        reset = { resets += it },
        destroy = { destroyed += it },
    )

    @Test
    fun reusesOneInstanceAcrossBorrows() {
        val first = slot.acquire()
        slot.recycle(first)
        val second = slot.acquire()
        slot.recycle(second)

        assertSame(first, second)
        assertEquals(1, created)
        // 每次交还都清一遍，从不销毁
        assertEquals(listOf(first, first), resets)
        assertTrue(destroyed.isEmpty())
    }

    @Test
    fun lazyUntilFirstBorrow() {
        slot.release()

        assertEquals(0, created)
        assertTrue(destroyed.isEmpty())
    }

    @Test
    fun secondBorrowerGetsTemporaryInstanceDestroyedOnReturn() {
        val pooled = slot.acquire()
        // 旧会话还没交还就又来借：不共用
        val temporary = slot.acquire()
        assertNotSame(pooled, temporary)

        slot.recycle(temporary)
        assertEquals(listOf(temporary), destroyed)
        assertTrue(resets.isEmpty())

        // 池里那个不受影响，还回来照样复用
        slot.recycle(pooled)
        assertSame(pooled, slot.acquire())
        assertEquals(listOf(pooled), resets)
    }

    @Test
    fun releaseDestroysIdleInstanceOnce() {
        val pooled = slot.acquire()
        slot.recycle(pooled)

        slot.release()
        slot.release()

        assertEquals(listOf(pooled), destroyed)
    }

    @Test
    fun releaseWhileLentDestroysOnReturnWithoutReset() {
        val pooled = slot.acquire()
        slot.release()
        assertTrue(destroyed.isEmpty())

        slot.recycle(pooled)

        assertEquals(listOf(pooled), destroyed)
        assertTrue(resets.isEmpty())
    }

    @Test
    fun borrowsAfterReleaseAreTemporary() {
        slot.release()

        val late = slot.acquire()
        slot.recycle(late)
        val again = slot.acquire()

        assertNotSame(late, again)
        assertEquals(listOf(late), destroyed)
        assertEquals(2, created)
    }
}
