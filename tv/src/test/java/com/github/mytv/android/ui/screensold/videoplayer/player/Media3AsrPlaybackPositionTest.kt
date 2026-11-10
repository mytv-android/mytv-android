package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun vodAndNoPdtLiveHlsMediaTimeAlreadyOnAsrClock() {
        val vod = state(isLive = false)
        assertEquals(
            0L,
            Media3AsrPlaybackPosition.mediaTimeToAsrOffsetUs(vod, Media3AsrPlaybackPosition.resolve(vod, 100_000L)),
        )
        val noPdtLive = state()
        assertEquals(
            0L,
            Media3AsrPlaybackPosition.mediaTimeToAsrOffsetUs(
                noPdtLive,
                Media3AsrPlaybackPosition.resolve(noPdtLive, 100_000L),
            ),
        )
    }

    @Test
    fun pdtLiveMediaTimeOffsetAndAbsoluteTimeAtAsrZero() {
        val live = state(currentLiveOffsetMs = 2_700L, windowStartTimeMs = 94_000L)
        val positions = Media3AsrPlaybackPosition.resolve(live, 100_000L)

        // ASR 97_300 − 媒体时间（2_386 + 9_149 = 11_535）
        assertEquals(85_765_000L, Media3AsrPlaybackPosition.mediaTimeToAsrOffsetUs(live, positions))
        // 94_000 + 2_386 − 97_300
        assertEquals(-914_000L, Media3AsrPlaybackPosition.absoluteTimeAtAsrZeroUs(live, positions))
    }

    @Test
    fun nonHlsLiveWithoutOffsetMapsPeriodTimeBackToWindowPosition() {
        val live = state(isHls = false)
        val positions = Media3AsrPlaybackPosition.resolve(live, 100_000L)

        assertEquals(-9_149_000L, Media3AsrPlaybackPosition.mediaTimeToAsrOffsetUs(live, positions))
    }

    @Test
    fun clockHooksUnavailableWithoutPositionWindowStartOrLive() {
        val unset = state(currentPositionMs = C.TIME_UNSET, windowStartTimeMs = 94_000L)
        val unsetPositions = Media3PlaybackPositions(C.TIME_UNSET, C.TIME_UNSET)
        assertNull(Media3AsrPlaybackPosition.mediaTimeToAsrOffsetUs(unset, unsetPositions))
        assertNull(Media3AsrPlaybackPosition.absoluteTimeAtAsrZeroUs(unset, unsetPositions))

        val noWindowStart = state(currentLiveOffsetMs = 2_700L)
        assertNull(
            Media3AsrPlaybackPosition.absoluteTimeAtAsrZeroUs(
                noWindowStart,
                Media3AsrPlaybackPosition.resolve(noWindowStart, 100_000L),
            ),
        )

        val vod = state(isLive = false, windowStartTimeMs = 94_000L)
        assertNull(
            Media3AsrPlaybackPosition.absoluteTimeAtAsrZeroUs(vod, Media3AsrPlaybackPosition.resolve(vod, 100_000L)),
        )
    }

    private fun state(
        currentPositionMs: Long = 2_386L,
        currentLiveOffsetMs: Long = C.TIME_UNSET,
        isLive: Boolean = true,
        isHls: Boolean = true,
        positionInFirstPeriodMs: Long? = 9_149L,
        windowStartTimeMs: Long = C.TIME_UNSET,
    ) = Media3AsrPlaybackPositionState(
        currentPositionMs = currentPositionMs,
        currentLiveOffsetMs = currentLiveOffsetMs,
        isLive = isLive,
        isHls = isHls,
        positionInFirstPeriodMs = positionInFirstPeriodMs,
        windowStartTimeMs = windowStartTimeMs,
    )
}
