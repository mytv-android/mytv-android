package com.github.mytv.android.mcp

import org.junit.Assert.assertEquals
import org.junit.Test

/** 与播放控制面板 reloadPlaybackControllerPosition 同一套语义（遥控 seek 用的也是它） */
class RemoteControlPlaybackPositionTest {
    private fun position(
        playbackStartAt: Long,
        isVirtual: Boolean,
        reloadStartAt: Long = -1L,
        playerPosition: Long,
        isPlaying: Boolean = true,
        now: Long = 1_795_091_400_000L,
        epochAnchorMs: Long = -1L,
    ) = RemoteControlHandler.playbackControllerPosition(
        playbackStartAt = playbackStartAt,
        isVirtualPlayback = isVirtual,
        reloadStartAt = reloadStartAt,
        playerPosition = playerPosition,
        isPlaying = isPlaying,
        now = now,
        epochAnchorMs = epochAnchorMs,
    )

    @Test
    fun realCatchupAddsOffsetToProgrammeStart() {
        val start = 1_795_000_000_000L
        assertEquals(start + 60_000L, position(start, isVirtual = false, playerPosition = 60_000L))
    }

    @Test
    fun reloadedTimeshiftUsesReloadStart() {
        val reloadStart = 1_795_090_000_000L
        assertEquals(
            reloadStart + 30_000L,
            position(playbackStartAt = 0L, isVirtual = true, reloadStartAt = reloadStart, playerPosition = 30_000L),
        )
    }

    @Test
    fun playingVirtualSessionFollowsWallClock() {
        val now = 1_795_091_400_000L
        assertEquals(now, position(0L, isVirtual = true, playerPosition = 5_000L, now = now))
    }

    @Test
    fun pausedVirtualSessionKeepsPlayerPositionWhenPlausible() {
        val start = 1_795_000_000_000L
        assertEquals(
            start + 5_000L,
            position(start, isVirtual = true, playerPosition = start + 5_000L, isPlaying = false),
        )
    }

    @Test
    fun epochPositionsAreNormalisedAgainstAnchor() {
        val anchor = 1_795_091_000_000L
        val start = 1_795_000_000_000L
        assertEquals(
            start + 15_000L,
            position(start, isVirtual = false, playerPosition = anchor + 15_000L, epochAnchorMs = anchor),
        )
    }
}
