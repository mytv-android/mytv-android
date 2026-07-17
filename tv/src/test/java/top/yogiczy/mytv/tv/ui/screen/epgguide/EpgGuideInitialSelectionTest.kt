package top.yogiczy.mytv.tv.ui.screen.epgguide

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList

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
}
