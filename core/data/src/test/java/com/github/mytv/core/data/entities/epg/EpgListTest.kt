package com.github.mytv.core.data.entities.epg

import org.junit.Assert.assertEquals
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgList.Companion.filterByChannelKeys
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epgsource.EpgSource

class EpgListTest {
    @Test
    fun filterByChannelKeys_matchesIdsAndNamesCaseInsensitively() {
        val cctv1 = Epg(
            id = "CCTV-1",
            channelList = listOf("CCTV1", "CCTV-1 综合"),
            programmeList = EpgProgrammeList(listOf(EpgProgramme(title = "新闻"))),
        )
        val cctv2 = Epg(
            id = "cctv2",
            channelList = listOf("CCTV-2 财经"),
            programmeList = EpgProgrammeList(listOf(EpgProgramme(title = "财经"))),
        )

        val filtered = EpgList(listOf(cctv1, cctv2)).filterByChannelKeys(
            setOf(" cctv-1 ", "cctv-2 财经"),
        )

        assertEquals(listOf(cctv1, cctv2), filtered.value)
    }

    private fun programme(startHour: Int, title: String) =
        EpgProgramme(startAt = startHour * 3_600_000L, endAt = (startHour + 1) * 3_600_000L, title = title)

    private fun source(name: String) = EpgSource(name = name, url = "http://$name/all.xml")

    @Test
    fun merge_keepsSameIdWithDifferentNamesAsSeparateChannels() {
        val cctv16 = Epg(
            id = "16",
            channelList = listOf("CCTV16"),
            programmeList = EpgProgrammeList(listOf(programme(8, "奥运频道"))),
        )
        val cctv17 = Epg(
            id = "16",
            channelList = listOf("CCTV17"),
            programmeList = EpgProgrammeList(listOf(programme(8, "农业农村"))),
        )

        val merged = EpgList.mergeWithSources(
            listOf(source("a") to EpgList(listOf(cctv16)), source("b") to EpgList(listOf(cctv17))),
        )

        assertEquals(2, merged.epgList.size)
        // 名字不相交的两条各自记自己的源，落库时不会挤到同一个行 ID 上
        assertEquals(source("a"), merged.sourceOf(cctv16))
        assertEquals(source("b"), merged.sourceOf(cctv17))
    }

    @Test
    fun merge_combinesProgrammesOfSameChannelSortedAndDeduped() {
        val first = Epg(
            id = "cctv1",
            channelList = listOf("CCTV1"),
            programmeList = EpgProgrammeList(
                listOf(programme(8, "新闻"), programme(10, "综艺")),
            ),
        )
        val second = Epg(
            id = "CCTV1",
            channelList = listOf("cctv1"),
            programmeList = EpgProgrammeList(
                listOf(programme(8, "新闻"), programme(9, "广告")),
            ),
        )

        val merged = EpgList.mergeWithSources(
            listOf(source("a") to EpgList(listOf(first)), source("b") to EpgList(listOf(second))),
        ).epgList

        assertEquals(
            listOf(8 * 3_600_000L, 9 * 3_600_000L, 10 * 3_600_000L),
            merged.single().programmeList.map { it.startAt },
        )
        assertEquals("新闻", merged.single().programmeList.first().title)
        assertEquals(listOf("CCTV1", "cctv1"), merged.single().channelList)
    }

    @Test
    fun matchDoesNotReuseResultsAcrossEpgSnapshots() {
        val channel = Channel(name = "CCTV1", standardName = "CCTV1")
        val old = Epg(id = "old", channelList = listOf("CCTV1"))
        val updated = Epg(id = "new", channelList = listOf("CCTV1"))
        val oldList = EpgList(listOf(old))
        val newList = EpgList(listOf(updated))
        assertEquals(old, oldList.match(channel))
        assertEquals(updated, newList.match(channel))
        assertEquals(old, oldList.match(channel))
        assertEquals(updated, newList.match(channel))
    }

    @Test
    fun match_picksCandidateByChannelNameWhenIdCollides() {
        val cctv16 = Epg(id = "16", channelList = listOf("CCTV16"))
        val cctv17 = Epg(id = "16", channelList = listOf("CCTV17"))
        val merged = EpgList.mergeWithSources(
            listOf(source("a") to EpgList(listOf(cctv16)), source("b") to EpgList(listOf(cctv17))),
        ).epgList

        assertEquals(cctv16, merged.match(Channel(name = "CCTV16", epgID = "16")))
        assertEquals(cctv17, merged.match(Channel(name = "CCTV17", epgID = "16")))
    }
}
