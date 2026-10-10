package com.github.mytv.android.ui.screen.epgguide

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.ui.screen.epgguide.components.findExactProgrammeForDay

class EpgGuideInitialSelectionTest {
    @Test
    fun normalizesPlaybackTimeToLocalDayAcrossYearBoundary() {
        val timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        val playbackTime = Calendar.getInstance(timeZone).apply {
            set(2026, Calendar.JANUARY, 1, 1, 30, 45)
            set(Calendar.MILLISECOND, 123)
        }.timeInMillis

        val expected = Calendar.getInstance(timeZone).apply {
            set(2026, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals(expected, startOfLocalDay(playbackTime, timeZone))
    }

    @Test
    fun findsPlaybackChannelInNonFirstGroup() {
        val target = Channel(name = "target", hash = 22)
        val groups = ChannelGroupList(
            listOf(
                ChannelGroup(name = "first", channelList = ChannelList(listOf(Channel(name = "other", hash = 11)))),
                ChannelGroup(name = "second", channelList = ChannelList(listOf(target))),
            )
        )

        assertEquals(InitialChannelLocation(1, 0), findInitialChannelLocation(groups, target.hash))
    }

    @Test
    fun returnsFirstLocationForDuplicateChannelHash() {
        val first = Channel(name = "first", hash = 33)
        val duplicate = Channel(name = "duplicate", hash = 33)
        val groups = ChannelGroupList(
            listOf(
                ChannelGroup(name = "first-group", channelList = ChannelList(listOf(first))),
                ChannelGroup(name = "second-group", channelList = ChannelList(listOf(duplicate))),
            )
        )

        assertEquals(InitialChannelLocation(0, 0), findInitialChannelLocation(groups, 33))
    }

    @Test
    fun returnsNullForMissingChannelOrEmptyTarget() {
        val groups = ChannelGroupList(
            listOf(
                ChannelGroup(
                    name = "only",
                    channelList = ChannelList(listOf(Channel(name = "channel", hash = 44))),
                )
            )
        )

        assertNull(findInitialChannelLocation(groups, 55))
        assertNull(findInitialChannelLocation(groups, null))
        assertNull(findInitialChannelLocation(ChannelGroupList(), 44))
    }

    @Test
    fun findsJuly15ReplayInsteadOfNewerProgramme() {
        val timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        val dayStart = Calendar.getInstance(timeZone).apply {
            set(2026, Calendar.JULY, 15, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val hour = 60 * 60 * 1000L
        val target = EpgProgramme(
            startAt = dayStart + 2 * hour,
            endAt = dayStart + 3 * hour,
            title = "July 15 replay",
        )
        val newer = EpgProgramme(
            startAt = dayStart + 2 * 24 * hour,
            endAt = dayStart + 2 * 24 * hour + hour,
            title = "July 17 latest",
        )

        assertEquals(
            target,
            findExactProgrammeForDay(
                programs = listOf(newer, target),
                targetStartAt = target.startAt,
                dayStart = dayStart,
                dayEnd = dayStart + 24 * hour,
            ),
        )
    }

    @Test
    fun doesNotSubstituteAdjacentProgrammeForMissingStart() {
        val dayStart = 1_700_000_000_000L
        val hour = 60 * 60 * 1000L
        val programs = listOf(
            EpgProgramme(startAt = dayStart + hour, endAt = dayStart + 2 * hour),
            EpgProgramme(startAt = dayStart + 3 * hour, endAt = dayStart + 4 * hour),
        )

        assertNull(
            findExactProgrammeForDay(
                programs = programs,
                targetStartAt = dayStart + 2 * hour,
                dayStart = dayStart,
                dayEnd = dayStart + 24 * hour,
            )
        )
    }

    @Test
    fun returnsNullForInvalidOrOutOfDayTarget() {
        val dayStart = 1_700_000_000_000L
        val dayEnd = dayStart + 24 * 60 * 60 * 1000L
        val outside = EpgProgramme(startAt = dayEnd, endAt = dayEnd + 1000L)
        val programs = listOf(outside)

        assertNull(findExactProgrammeForDay(programs, outside.startAt, dayStart, dayEnd))
        assertNull(findExactProgrammeForDay(programs, null, dayStart, dayEnd))
        assertNull(findExactProgrammeForDay(programs, 0L, dayStart, dayEnd))
        assertNull(findExactProgrammeForDay(emptyList(), outside.startAt, dayStart, dayEnd))
    }
}
