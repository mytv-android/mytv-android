package com.github.mytv.android.ui.screen.channels.components

import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgProgrammeBoundaryTest {
    @Test fun emptyDataDoesNotSchedulePolling() {
        assertNull(nextEpgProgrammeBoundary(null, 100L))
        assertNull(nextEpgProgrammeBoundary(EpgProgrammeRecent(), 100L))
    }
    @Test fun refreshesAfterCurrentEndWithoutBusyLoopAtBoundary() {
        val recent = EpgProgrammeRecent(now = EpgProgramme(startAt = 50L, endAt = 100L))
        assertEquals(101L, nextEpgProgrammeBoundary(recent, 100L))
        assertNull(nextEpgProgrammeBoundary(recent, 101L))
    }
    @Test fun waitsForNextShowAcrossGap() {
        val recent = EpgProgrammeRecent(next = EpgProgramme(startAt = 300L, endAt = 400L))
        assertEquals(300L, nextEpgProgrammeBoundary(recent, 100L))
    }
}
