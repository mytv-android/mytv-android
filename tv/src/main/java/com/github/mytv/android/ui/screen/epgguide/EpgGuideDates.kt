package com.github.mytv.android.ui.screen.epgguide

import com.github.mytv.core.data.entities.epg.EpgList
import java.util.Calendar
import java.util.TimeZone

internal fun buildEpgGuideDates(
    epgList: EpgList,
    initialPlaybackStartAt: Long?,
    initialSelectedDate: Long,
    now: Long,
    timeZone: TimeZone,
    includeSelectedDate: Boolean = false,
): List<Long> {
    val dates = mutableSetOf<Long>()
    val calendar = Calendar.getInstance(timeZone)
    epgList.forEach { epg ->
        epg.programmeList.forEach { program ->
            calendar.timeInMillis = program.startAt
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            dates.add(calendar.timeInMillis)
        }
    }
    if (initialPlaybackStartAt != null || includeSelectedDate) dates.add(initialSelectedDate)
    return if (dates.isEmpty()) listOf(startOfLocalDay(now, timeZone)) else dates.sorted()
}
