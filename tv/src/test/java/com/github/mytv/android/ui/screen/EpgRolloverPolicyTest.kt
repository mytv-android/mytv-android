package com.github.mytv.android.ui.screen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpgRolloverPolicyTest {
    @Test
    fun refreshesAfterDateChangesAndThresholdIsReached() {
        assertTrue(
            shouldRefreshEpgForRollover(
                epgEnabled = true,
                uiReady = true,
                refreshInProgress = false,
                lastCompletedDate = "2026-07-13",
                currentDate = "2026-07-14",
                refreshThresholdHour = 2,
                currentHour = 8,
            ),
        )
    }

    @Test
    fun waitsUntilThresholdAndIgnoresStartupOnlyMode() {
        assertFalse(
            shouldRefreshEpgForRollover(
                true,
                true,
                false,
                "2026-07-13",
                "2026-07-14",
                2,
                1,
            ),
        )
        assertFalse(
            shouldRefreshEpgForRollover(
                true,
                true,
                false,
                "2026-07-13",
                "2026-07-14",
                -1,
                8,
            ),
        )
    }

    @Test
    fun skipsSameDayDisabledUnreadyAndActiveRefreshes() {
        assertFalse(
            shouldRefreshEpgForRollover(
                true,
                true,
                false,
                "2026-07-14",
                "2026-07-14",
                2,
                8,
            ),
        )
        assertFalse(
            shouldRefreshEpgForRollover(
                false,
                true,
                false,
                "2026-07-13",
                "2026-07-14",
                2,
                8,
            ),
        )
        assertFalse(
            shouldRefreshEpgForRollover(
                true,
                false,
                false,
                "2026-07-13",
                "2026-07-14",
                2,
                8,
            ),
        )
        assertFalse(
            shouldRefreshEpgForRollover(
                true,
                true,
                true,
                "2026-07-13",
                "2026-07-14",
                2,
                8,
            ),
        )
    }
}
