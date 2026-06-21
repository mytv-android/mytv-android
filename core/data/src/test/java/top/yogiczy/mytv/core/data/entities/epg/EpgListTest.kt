package top.yogiczy.mytv.core.data.entities.epg

import org.junit.Assert.assertEquals
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.filterByChannelKeys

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
}
