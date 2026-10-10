package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Test

class Media3AsrPlaybackPositionTest {
    @Test
    fun noPdtLiveHlsUsesStablePeriodPositionForAsr() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(
                currentPositionMs = 2_386L,
                positionInFirstPeriodMs = 9_149L,
            ),
            nowMs = 100_000L,
        )

        assertEquals(2_386L, positions.playerPositionMs)
        assertEquals(11_535L, positions.asrPositionMs)
    }

    @Test
    fun pdtLiveUsesEpochPositionForPlayerAndAsr() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(currentLiveOffsetMs = 2_700L),
            nowMs = 100_000L,
        )

        assertEquals(97_300L, positions.playerPositionMs)
        assertEquals(97_300L, positions.asrPositionMs)
    }

    @Test
    fun zeroLiveOffsetIsValid() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(currentLiveOffsetMs = 0L),
            nowMs = 100_000L,
        )

        assertEquals(100_000L, positions.playerPositionMs)
        assertEquals(100_000L, positions.asrPositionMs)
    }

    @Test
    fun unsetLiveOffsetIsNotSubtracted() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(
                currentPositionMs = 2_386L,
                isHls = false,
                positionInFirstPeriodMs = null,
            ),
            nowMs = 100_000L,
        )

        assertEquals(2_386L, positions.playerPositionMs)
        assertEquals(2_386L, positions.asrPositionMs)
    }

    @Test
    fun nonHlsLiveKeepsRawPosition() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(isHls = false),
            nowMs = 100_000L,
        )

        assertEquals(2_386L, positions.playerPositionMs)
        assertEquals(2_386L, positions.asrPositionMs)
    }

    @Test
    fun initialHlsVodKeepsRawPosition() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(isLive = false),
            nowMs = 100_000L,
        )

        assertEquals(2_386L, positions.playerPositionMs)
        assertEquals(2_386L, positions.asrPositionMs)
    }

    @Test
    fun missingPeriodOffsetFallsBackToRawPosition() {
        val positions = Media3AsrPlaybackPosition.resolve(
            state(positionInFirstPeriodMs = null),
            nowMs = 100_000L,
        )

        assertEquals(2_386L, positions.playerPositionMs)
        assertEquals(2_386L, positions.asrPositionMs)
    }

    @Test
    fun noPdtLiveHlsSeekAddsPeriodOffsetOnlyToAsrAnchor() {
        val state = state(positionInFirstPeriodMs = 9_149L)

        assertEquals(
            11_535L,
            Media3AsrPlaybackPosition.resolveAsrSeekPositionMs(
                requestedPlayerPositionMs = 2_386L,
                state = state,
            ),
        )
    }

    @Test
    fun pdtAndVodSeekKeepRequestedPosition() {
        assertEquals(
            2_386L,
            Media3AsrPlaybackPosition.resolveAsrSeekPositionMs(
                requestedPlayerPositionMs = 2_386L,
                state = state(currentLiveOffsetMs = 2_700L),
            ),
        )
        assertEquals(
            2_386L,
            Media3AsrPlaybackPosition.resolveAsrSeekPositionMs(
                requestedPlayerPositionMs = 2_386L,
                state = state(isLive = false),
            ),
        )
    }

    private fun state(
        currentPositionMs: Long = 2_386L,
        currentLiveOffsetMs: Long = C.TIME_UNSET,
        isLive: Boolean = true,
        isHls: Boolean = true,
        positionInFirstPeriodMs: Long? = 9_149L,
    ) = Media3AsrPlaybackPositionState(
        currentPositionMs = currentPositionMs,
        currentLiveOffsetMs = currentLiveOffsetMs,
        isLive = isLive,
        isHls = isHls,
        positionInFirstPeriodMs = positionInFirstPeriodMs,
    )
}
