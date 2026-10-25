package com.github.mytv.android.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgrammeClockTest {
    @Test fun ticksAtMinuteAndEarlierProgrammeBoundary() {
        assertEquals(59_000L, nextProgrammeClockDelay(1_000L, null, null))
        assertEquals(500L, nextProgrammeClockDelay(1_000L, 1_500L, 5_000L))
        assertEquals(4_000L, nextProgrammeClockDelay(1_000L, 500L, 5_000L))
    }
    @Test fun elapsedBoundaryDoesNotCreateBusyLoop() {
        assertEquals(59_000L, nextProgrammeClockDelay(1_000L, 1_000L, 1_000L))
        assertEquals(60_000L, nextProgrammeClockDelay(60_000L, null, null))
    }
}
