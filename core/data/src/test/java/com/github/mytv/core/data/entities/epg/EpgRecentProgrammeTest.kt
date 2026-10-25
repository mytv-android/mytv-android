package com.github.mytv.core.data.entities.epg

import com.github.mytv.core.data.entities.epg.Epg.Companion.recentProgramme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgRecentProgrammeTest {
    private val first = EpgProgramme(startAt = 10L, endAt = 20L, title = "first")
    private val second = EpgProgramme(startAt = 30L, endAt = 40L, title = "second")
    private val epg = Epg(id = "test", programmeList = EpgProgrammeList(listOf(first, second)))

    @Test fun upcomingProgrammeIsAvailableBeforeStartAndInGap() {
        assertNull(epg.recentProgramme(0L).now)
        assertEquals(first, epg.recentProgramme(0L).next)
        assertNull(epg.recentProgramme(25L).now)
        assertEquals(second, epg.recentProgramme(25L).next)
    }
    @Test fun currentAndNextFollowBoundary() {
        assertEquals(first, epg.recentProgramme(20L).now)
        assertEquals(second, epg.recentProgramme(30L).now)
        assertNull(epg.recentProgramme(41L).next)
    }
}
