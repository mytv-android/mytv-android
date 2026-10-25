package com.github.mytv.android.ui.screen.epgguide

import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class EpgGuideDatesTest {
    @Test fun datesAreDeduplicatedSortedAndIncludeReplayAnchor() {
        val zone = TimeZone.getTimeZone("UTC")
        val day = 86_400_000L
        val epg = EpgList(listOf(Epg(programmeList = EpgProgrammeList(listOf(
            EpgProgramme(startAt = 2 * day + 100),
            EpgProgramme(startAt = 100),
            EpgProgramme(startAt = 200),
        )))))
        assertEquals(listOf(0L, day, 2 * day), buildEpgGuideDates(epg, day + 10, day, 10, zone))
        assertEquals(listOf(day), buildEpgGuideDates(EpgList(), null, 0, day + 10, zone))
    }

    @Test fun portraitDateBarCanAlwaysIncludeItsInitialDay() {
        val zone = TimeZone.getTimeZone("UTC")
        val day = 86_400_000L
        val epg = EpgList(listOf(Epg(programmeList = EpgProgrammeList(listOf(
            EpgProgramme(startAt = 2 * day + 100),
        )))))

        assertEquals(
            listOf(day, 2 * day),
            buildEpgGuideDates(epg, null, day, 10, zone, includeSelectedDate = true),
        )
        assertEquals(
            listOf(2 * day),
            buildEpgGuideDates(epg, null, day, 10, zone),
        )
    }
}
