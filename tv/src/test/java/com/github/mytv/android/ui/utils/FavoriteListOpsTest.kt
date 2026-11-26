package com.github.mytv.android.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList

class FavoriteListOpsTest {
    private val home = "家里 IPTV"
    private val mobile = "移动组播"
    private val deleted = "网络源 A"
    private val sourceNames = listOf(home, mobile)

    private val cctv1 = favorite("CCTV-1 综合", home, "央视", standardName = "CCTV1")
    private val hunan = favorite("湖南卫视", mobile, "卫视")
    private val cctv5 = favorite("CCTV-5 体育", home, "央视", standardName = "CCTV5")
    private val zhejiang = favorite("浙江卫视", mobile, "卫视")
    private val dongfang = favorite("东方卫视", home, "卫视")
    private val list = ChannelFavoriteList(listOf(cctv1, hunan, cctv5, zhejiang, dongfang))

    /** 当前源（家里 IPTV）过滤后的目录 */
    private val currentCatalog = groupList(
        "央视" to listOf(
            channel("CCTV-1 综合", "CCTV1", "http://home/new-1.m3u8"),
            channel("CCTV-13 新闻", "CCTV13", "http://home/13.m3u8"),
        ),
        "卫视" to listOf(channel("湖南卫视", "湖南卫视", "http://home/hunan.m3u8")),
    )

    // ───── 排序 ─────

    @Test
    fun moveForwardInAllInsertsAfterTarget() {
        val moved = FavoriteListOps.move(list, null, "CCTV-1 综合", 2)

        assertEquals(listOf("湖南卫视", "CCTV-5 体育", "CCTV-1 综合", "浙江卫视", "东方卫视"), names(moved))
    }

    @Test
    fun moveBackwardInAllInsertsBeforeTarget() {
        val moved = FavoriteListOps.move(list, null, "浙江卫视", 1)

        assertEquals(listOf("CCTV-1 综合", "浙江卫视", "湖南卫视", "CCTV-5 体育", "东方卫视"), names(moved))
    }

    @Test
    fun moveForwardInsideSourceKeepsOtherSourcesOrder() {
        val moved = FavoriteListOps.move(list, home, "CCTV-1 综合", 2)

        assertEquals(listOf("湖南卫视", "CCTV-5 体育", "浙江卫视", "东方卫视", "CCTV-1 综合"), names(moved))
        assertEquals(listOf("CCTV-5 体育", "东方卫视", "CCTV-1 综合"), names(FavoriteListOps.visible(moved, home)))
        assertEquals(listOf("湖南卫视", "浙江卫视"), names(FavoriteListOps.visible(moved, mobile)))
    }

    @Test
    fun moveBackwardInsideSourceKeepsOtherSourcesOrder() {
        val moved = FavoriteListOps.move(list, home, "东方卫视", 0)

        assertEquals(listOf("东方卫视", "CCTV-1 综合", "湖南卫视", "CCTV-5 体育", "浙江卫视"), names(moved))
        assertEquals(listOf("湖南卫视", "浙江卫视"), names(FavoriteListOps.visible(moved, mobile)))
    }

    @Test
    fun moveToTopInsideSource() {
        val moved = FavoriteListOps.moveToTop(list, mobile, "浙江卫视")

        assertEquals(listOf("CCTV-1 综合", "浙江卫视", "湖南卫视", "CCTV-5 体育", "东方卫视"), names(moved))
        assertEquals(listOf("浙江卫视", "湖南卫视"), names(FavoriteListOps.visible(moved, mobile)))
    }

    @Test
    fun moveClampsTargetIndex() {
        val moved = FavoriteListOps.move(list, null, "湖南卫视", 99)

        assertEquals(listOf("CCTV-1 综合", "CCTV-5 体育", "浙江卫视", "东方卫视", "湖南卫视"), names(moved))
    }

    @Test
    fun moveWithoutChangeReturnsSameInstance() {
        assertSame(list, FavoriteListOps.move(list, null, "湖南卫视", 1))
        assertSame(list, FavoriteListOps.moveToTop(list, home, "CCTV-1 综合"))
        assertSame(list, FavoriteListOps.move(list, null, "CCTV-1 综合", -3))
        assertSame(list, FavoriteListOps.move(list, null, "不存在的台", 0))
        // 不在当前分组里的台不动
        assertSame(list, FavoriteListOps.move(list, mobile, "CCTV-1 综合", 0))
    }

    // ───── 刷新 ─────

    @Test
    fun refreshFallsBackToSameNameInAnotherGroup() {
        val movedCctv5 = channel("CCTV-5 体育", "CCTV5", "http://home/5-new.m3u8")
        val catalog = groupList(
            "央视" to listOf(cctv1.channel),
            "体育" to listOf(movedCctv5),
            "卫视" to listOf(dongfang.channel),
        )

        val refreshed = FavoriteListOps.refreshFromSource(list, home, catalog)

        assertEquals(movedCctv5, refreshed[2].channel)
        assertEquals("体育", refreshed[2].groupName)
        assertFalse(refreshed[2].missing)
        // 其它订阅源的收藏原样保留
        assertSame(hunan, refreshed[1])
        assertSame(zhejiang, refreshed[3])
    }

    @Test
    fun refreshPrefersFavoriteGroupWhenNameAppearsTwice() {
        val inSports = channel("CCTV-5 体育", "CCTV5", "http://home/5-sports.m3u8")
        val inCctv = channel("CCTV-5 体育", "CCTV5", "http://home/5-cctv.m3u8")
        val catalog = groupList("体育" to listOf(inSports), "央视" to listOf(inCctv))

        val refreshed = FavoriteListOps.refreshFromSource(ChannelFavoriteList(listOf(cctv5)), home, catalog)

        assertEquals(inCctv, refreshed[0].channel)
        assertEquals("央视", refreshed[0].groupName)
    }

    @Test
    fun refreshFallsBackToStandardName() {
        val renamed = favorite("CCTV-1高清", home, "央视", standardName = "CCTV1")
        val current = channel("CCTV-1 综合", "CCTV1", "http://home/1.m3u8")

        val refreshed = FavoriteListOps.refreshFromSource(
            ChannelFavoriteList(listOf(renamed)),
            home,
            groupList("央视频道" to listOf(current)),
        )

        assertEquals(current, refreshed[0].channel)
        assertEquals("央视频道", refreshed[0].groupName)
        assertFalse(refreshed[0].missing)
    }

    @Test
    fun refreshDoesNotMergeIntoAnotherFavoriteByStandardName() {
        val hd = favorite("CCTV-1高清", home, "央视", standardName = "CCTV1")
        val favorites = ChannelFavoriteList(listOf(hd, cctv1))

        val refreshed = FavoriteListOps.refreshFromSource(favorites, home, groupList("央视" to listOf(cctv1.channel)))

        assertEquals("CCTV-1高清", refreshed[0].channel.name)
        assertTrue(refreshed[0].missing)
        assertFalse(refreshed[1].missing)
    }

    @Test
    fun refreshMarksMissingAndClearsItLater() {
        val single = ChannelFavoriteList(listOf(cctv5))

        val missing = FavoriteListOps.refreshFromSource(single, home, groupList("央视" to listOf(cctv1.channel)))

        assertTrue(missing[0].missing)
        // 找不到时保留旧线路
        assertEquals(cctv5.channel, missing[0].channel)

        val back = channel("CCTV-5 体育", "CCTV5", "http://home/5-back.m3u8")
        val restored = FavoriteListOps.refreshFromSource(missing, home, groupList("央视" to listOf(back)))

        assertFalse(restored[0].missing)
        assertEquals(back, restored[0].channel)
    }

    @Test
    fun refreshWithEmptyCatalogLeavesListUntouched() {
        assertSame(list, FavoriteListOps.refreshFromSource(list, home, ChannelGroupList()))
        assertSame(list, FavoriteListOps.refreshFromSource(list, home, groupList("央视" to emptyList<Channel>())))
    }

    @Test
    fun refreshWithoutChangesReturnsSameInstance() {
        val catalog = groupList(
            "央视" to listOf(cctv1.channel, cctv5.channel),
            "卫视" to listOf(dongfang.channel),
        )

        assertSame(list, FavoriteListOps.refreshFromSource(list, home, catalog))
    }

    // ───── 失效判定 ─────

    @Test
    fun staleReasonPrefersDeletedSourceThenMissingFlag() {
        assertNull(FavoriteListOps.staleReason(cctv1, sourceNames))
        assertEquals(
            FavoriteStaleReason.MISSING_IN_SOURCE,
            FavoriteListOps.staleReason(cctv1.copy(missing = true), sourceNames),
        )
        assertEquals(
            FavoriteStaleReason.SOURCE_DELETED,
            FavoriteListOps.staleReason(favorite("凤凰中文", deleted, "港澳台"), sourceNames),
        )
        assertEquals(
            FavoriteStaleReason.SOURCE_DELETED,
            FavoriteListOps.staleReason(favorite("凤凰中文", deleted, "港澳台").copy(missing = true), sourceNames),
        )
    }

    // ───── 换成当前源的线路 ─────

    @Test
    fun replacementForOtherSourceFindsCurrentChannel() {
        val (group, channel) = FavoriteListOps.replacementFor(hunan, list, home, currentCatalog)!!

        assertEquals("卫视", group.name)
        assertEquals("http://home/hunan.m3u8", channel.lineList.first().url)
    }

    @Test
    fun replacementForMissingFavoriteOfCurrentSource() {
        assertNotNull(FavoriteListOps.replacementFor(cctv1.copy(missing = true), list, home, currentCatalog))
    }

    @Test
    fun replacementForReturnsNullWhenNothingToReplace() {
        // 已经是当前源的线路
        assertNull(FavoriteListOps.replacementFor(cctv1, list, home, currentCatalog))
        // 当前源里没有这个台
        assertNull(FavoriteListOps.replacementFor(zhejiang, list, home, currentCatalog))
        // 按标准名找到的台已被另一条收藏占用
        val hd = favorite("CCTV-1高清", deleted, "央视", standardName = "CCTV1")
        assertNull(FavoriteListOps.replacementFor(hd, ChannelFavoriteList(list + hd), home, currentCatalog))
        assertNotNull(FavoriteListOps.replacementFor(hd, ChannelFavoriteList(listOf(hd)), home, currentCatalog))
    }

    @Test
    fun replaceWithCurrentKeepsPosition() {
        val replaced = FavoriteListOps.replaceWithCurrent(list, hunan, home, currentCatalog) { "logo:${it.name}" }

        assertEquals(names(list), names(replaced))
        val entry = replaced[1]
        assertEquals(home, entry.iptvSourceName)
        assertEquals("卫视", entry.groupName)
        assertEquals("http://home/hunan.m3u8", entry.channel.lineList.first().url)
        assertEquals("logo:湖南卫视", entry.channel.logo)
        assertFalse(entry.missing)
        assertSame(list[0], replaced[0])
        assertSame(list[2], replaced[2])
    }

    @Test
    fun replaceWithCurrentWithoutReplacementReturnsSameInstance() {
        assertSame(list, FavoriteListOps.replaceWithCurrent(list, zhejiang, home, currentCatalog) { null })
        assertSame(list, FavoriteListOps.replaceWithCurrent(list, cctv1, home, currentCatalog) { null })
    }

    @Test
    fun tidyReplacesFixableAndRemovesTheRest() {
        val phoenix = favorite("凤凰中文", deleted, "港澳台")
        val cctv13 = favorite("CCTV-13 新闻", mobile, "央视频道", standardName = "CCTV13", missing = true)
        val cgtn = favorite("CGTN", deleted, "国际")
        // 当前源里同标准名的台已被 cctv1 占用，换不了
        val hd = favorite("CCTV-1高清", deleted, "央视", standardName = "CCTV1")
        val favorites = ChannelFavoriteList(listOf(cctv1, phoenix, cctv13, cgtn, hunan, hd))

        val (replaced, replacedCount) =
            FavoriteListOps.replaceAllStale(favorites, sourceNames, home, currentCatalog) { null }

        assertEquals(1, replacedCount)
        assertEquals(home, replaced[2].iptvSourceName)
        assertEquals("央视", replaced[2].groupName)
        assertFalse(replaced[2].missing)
        // 没失效的不动，哪怕当前源里也有
        assertSame(hunan, replaced[4])

        val (kept, removedCount) =
            FavoriteListOps.removeUnfixableStale(favorites, sourceNames, home, currentCatalog)

        assertEquals(3, removedCount)
        assertEquals(listOf("CCTV-1 综合", "CCTV-13 新闻", "湖南卫视"), names(kept))
    }

    @Test
    fun tidyWithNothingToDoReturnsSameInstance() {
        val (replaced, replacedCount) =
            FavoriteListOps.replaceAllStale(list, sourceNames, home, currentCatalog) { null }
        val (kept, removedCount) = FavoriteListOps.removeUnfixableStale(list, sourceNames, home, currentCatalog)

        assertEquals(0, replacedCount)
        assertSame(list, replaced)
        assertEquals(0, removedCount)
        assertSame(list, kept)
    }

    @Test
    fun replaceAllStaleNeverCreatesDuplicateNames() {
        val hd = favorite("CCTV-13高清", deleted, "央视", standardName = "CCTV13")
        val plain = favorite("CCTV13", deleted, "央视", standardName = "CCTV13")

        val (replaced, count) = FavoriteListOps.replaceAllStale(
            ChannelFavoriteList(listOf(hd, plain)), sourceNames, home, currentCatalog,
        ) { null }

        assertEquals(1, count)
        assertEquals(listOf("CCTV-13 新闻", "CCTV13"), names(replaced))
    }

    private fun names(favorites: List<ChannelFavorite>) = favorites.map { it.channel.name }

    private fun favorite(
        name: String,
        source: String,
        group: String,
        standardName: String = name,
        missing: Boolean = false,
    ) = ChannelFavorite(
        channel = channel(name, standardName, "http://$source/$name"),
        iptvSourceName = source,
        groupName = group,
        missing = missing,
    )

    private fun groupList(vararg groups: Pair<String, List<Channel>>) = ChannelGroupList(
        groups.map { (name, channels) ->
            ChannelGroup(name = name, channelList = ChannelList(channels))
        }
    )

    private fun channel(name: String, standardName: String, url: String) = Channel(
        name = name,
        standardName = standardName,
        lineList = ChannelLineList(listOf(ChannelLine(url))),
    )
}
