package com.github.mytv.android.ui.screensold.main.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ReloadSeekTargetPolicyTest {

    @Test
    fun finiteReplayKeepsSixtySecondTailGap() {
        val start = 1_790_553_600_000L
        val end = start + 3_840_000L

        assertEquals(
            end - 60_000L,
            resolveReloadSeekUpperBound(start, end, isVirtualPlayback = false),
        )
    }

    @Test
    fun finiteWindowNotLongerThanGapFallsBackToStart() {
        val start = 1_790_553_600_000L

        assertEquals(
            start,
            resolveReloadSeekUpperBound(start, start + 60_000L, isVirtualPlayback = false),
        )
        assertEquals(
            start,
            resolveReloadSeekUpperBound(start, start + 30_000L, isVirtualPlayback = false),
        )
        assertEquals(start, resolveReloadSeekUpperBound(start, start, isVirtualPlayback = false))
    }

    @Test
    fun liveTimeshiftKeepsOneStepEdgeGap() {
        val end = 1_790_553_600_000L
        val start = end - 172_800_000L

        assertEquals(
            end - 10_000L,
            resolveReloadSeekUpperBound(start, end, isVirtualPlayback = true),
        )
    }

    @Test
    fun dragToMaxCannotProduceDegenerateRange() {
        val start = 1_790_553_600_000L
        val end = start + 3_840_000L

        // 拖到最右：目标 == end（会生成 start == end 的 playseek，服务端 400），必须被夹回
        assertEquals(
            end - 60_000L,
            end.coerceIn(start, resolveReloadSeekUpperBound(start, end, isVirtualPlayback = false)),
        )
        assertEquals(
            end - 10_000L,
            end.coerceIn(start, resolveReloadSeekUpperBound(start, end, isVirtualPlayback = true)),
        )
    }

    @Test
    fun liveBackOneStepKeepsExactTarget() {
        val end = 1_790_553_600_000L
        val start = end - 172_800_000L
        val target = end - 10_000L

        assertEquals(
            target,
            target.coerceIn(start, resolveReloadSeekUpperBound(start, end, isVirtualPlayback = true)),
        )
    }
}
