package com.github.mytv.android.ui.utils

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionList
import com.github.mytv.core.data.entities.channel.ChannelFusionSource
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource

class FusionListOpsTest {
    private val home = IptvSource(name = "家庭订阅", url = "http://home/tv.m3u")
    private val backup = IptvSource(name = "备用线路", url = "http://backup/tv.m3u", httpProxy = "socks5://10.0.0.2:1080")

    /** 家庭订阅里的 CCTV-5 体育（画面） */
    private val homeCctv5 = channel("CCTV-5 体育", "CCTV5", "http://home/cctv5-uhd.m3u8?token=a")

    /** 备用线路里的 CCTV-5 赛事原声（声音） */
    private val backupCctv5 = channel("CCTV-5 赛事原声", "CCTV5", "http://backup/cctv5.m3u8")

    private val sportsFusion = fusionOf(
        id = "f1",
        video = side(home, "央视", homeCctv5),
        audio = side(backup, "体育", backupCctv5),
    )

    // ───── 在目录里找台 ─────

    @Test
    fun findPrefersSameGroupSameName() {
        val inSports = channel("CCTV-5 体育", "CCTV5", "http://home/5-sports.m3u8")
        val inCctv = channel("CCTV-5 体育", "CCTV5", "http://home/5-cctv.m3u8")

        val found = FusionListOps.findChannel(
            sportsFusion.video,
            groupList("体育" to listOf(inSports), "央视" to listOf(inCctv)),
        )

        assertEquals("央视", found?.first?.name)
        assertEquals("http://home/5-cctv.m3u8", found?.second?.lineList?.single()?.url)
    }

    @Test
    fun findFallsBackToSameNameInAnotherGroup() {
        val moved = channel("CCTV-5 体育", "CCTV5", "http://home/5-new.m3u8")

        val found = FusionListOps.findChannel(sportsFusion.video, groupList("体育" to listOf(moved)))

        assertEquals("体育", found?.first?.name)
        assertEquals(moved, found?.second)
    }

    @Test
    fun findFallsBackToPinnedLineIgnoringQuery() {
        val renamed = channel("CCTV5 超高清", "CCTV5", "http://home/cctv5-uhd.m3u8?token=b")

        val found = FusionListOps.findChannel(
            sportsFusion.video,
            groupList("4K" to listOf(channel("CCTV-1", "CCTV1", "http://home/cctv1.m3u8"), renamed)),
        )

        assertEquals(renamed, found?.second)
        assertEquals("4K", found?.first?.name)
    }

    @Test
    fun findNeverMatchesByStandardName() {
        // CCTV-5-UHD 和 CCTV-5 标准名都是 CCTV5，但不是同一路流
        val uhd = side(home, "央视", channel("CCTV-5-UHD", "CCTV5", "http://home/5-uhd.m3u8"))
        val plain = channel("CCTV-5", "CCTV5", "http://home/5.m3u8")

        assertNull(FusionListOps.findChannel(uhd, groupList("央视" to listOf(plain))))
    }

    @Test
    fun findByPinnedLineRefusesAmbiguousBaseUrl() {
        // 脚本源去掉查询参数后每个台地址都一样，认不出是哪个台
        val scripted = side(home, "央视", channel("CCTV-5 体育", "CCTV5", "http://home/live.php?id=cctv5"))
        val catalog = groupList(
            "央视" to listOf(
                channel("CCTV-1 综合", "CCTV1", "http://home/live.php?id=cctv1"),
                channel("CCTV-13 新闻", "CCTV13", "http://home/live.php?id=cctv13"),
            ),
        )

        assertNull(FusionListOps.findChannel(scripted, catalog))
    }

    // ───── 钉线路 ─────

    @Test
    fun pinKeepsPinnedLineWhenStillThere() {
        val cctv5 = channel("CCTV-5", "CCTV5", "http://a/1.m3u8", "http://a/2.m3u8")

        assertEquals("http://a/2.m3u8", FusionListOps.pinLine(cctv5, "http://a/2.m3u8", "http://a/1.m3u8"))
    }

    @Test
    fun pinFollowsTokenChange() {
        val cctv5 = channel("CCTV-5", "CCTV5", "http://a/1.m3u8?token=new", "http://a/2.m3u8?token=new")

        assertEquals(
            "http://a/2.m3u8?token=new",
            FusionListOps.pinLine(cctv5, "http://a/2.m3u8?token=old", null),
        )
    }

    @Test
    fun pinSkipsOtherSideLineWhenPinnedLineIsGone() {
        val cctv5 = channel("CCTV-5", "CCTV5", "http://a/1.m3u8", "http://a/3.m3u8")

        assertEquals("http://a/3.m3u8", FusionListOps.pinLine(cctv5, "http://a/2.m3u8", "http://a/1.m3u8"))
        // 另一路的 token 变了也认得出来
        assertEquals("http://a/3.m3u8", FusionListOps.pinLine(cctv5, "http://a/2.m3u8", "http://a/1.m3u8?t=old"))
        assertEquals("http://a/1.m3u8", FusionListOps.pinLine(cctv5, "http://a/2.m3u8", null))
    }

    @Test
    fun pinFallsBackToFirstLineWhenAllSkipped() {
        val cctv5 = channel("CCTV-5", "CCTV5", "http://a/1.m3u8")

        assertEquals("http://a/1.m3u8", FusionListOps.pinLine(cctv5, "http://a/2.m3u8", "http://a/1.m3u8"))
    }

    // ───── 订阅源加载完成时对账 ─────

    @Test
    fun refreshUpdatesSnapshotGroupAndLine() {
        val updated = channel("CCTV-5 体育", "CCTV5", "http://home/cctv5-uhd.m3u8?token=b", "http://home/cctv5-hd.m3u8")
        val list = ChannelFusionList(listOf(sportsFusion.copy(video = sportsFusion.video.copy(missing = true))))

        val refreshed = FusionListOps.refreshFromSource(list, home.name, home.url, groupList("体育" to listOf(updated)))

        val video = refreshed.single().video
        assertEquals(updated.lineList, video.channel.lineList)
        assertEquals("体育", video.groupName)
        assertEquals("http://home/cctv5-uhd.m3u8?token=b", video.lineUrl)
        assertFalse(video.missing)
        // 另一路来自别的源，原样保留
        assertSame(sportsFusion.audio, refreshed.single().audio)
    }

    @Test
    fun refreshMarksMissingAndKeepsSnapshot() {
        val list = ChannelFusionList(listOf(sportsFusion))

        val refreshed = FusionListOps.refreshFromSource(
            list, home.name, home.url,
            groupList("央视" to listOf(channel("CCTV-1 综合", "CCTV1", "http://home/cctv1.m3u8"))),
        )

        val video = refreshed.single().video
        assertTrue(video.missing)
        assertEquals(homeCctv5.lineList, video.channel.lineList)
        assertEquals(sportsFusion.video.lineUrl, video.lineUrl)
    }

    @Test
    fun refreshWithEmptyCatalogReturnsSameInstance() {
        val list = ChannelFusionList(listOf(sportsFusion))

        assertSame(list, FusionListOps.refreshFromSource(list, home.name, home.url, ChannelGroupList()))
        assertSame(
            list,
            FusionListOps.refreshFromSource(list, home.name, home.url, groupList("央视" to emptyList())),
        )
    }

    @Test
    fun refreshWithoutChangeReturnsSameInstance() {
        val list = ChannelFusionList(listOf(sportsFusion))

        assertSame(list, FusionListOps.refreshFromSource(list, home.name, home.url, groupList("央视" to listOf(homeCctv5))))
        // 已经失效、这次还是找不到
        val missing = ChannelFusionList(listOf(sportsFusion.copy(video = sportsFusion.video.copy(missing = true))))
        assertSame(missing, FusionListOps.refreshFromSource(missing, home.name, home.url, groupList("央视" to listOf(backupCctv5))))
    }

    @Test
    fun refreshDetectsLineChangeThatKeepsChannelHash() {
        // 聚合合并时 copy 沿用首个子源的 hash，后来子源的线路变了 equals 看不出来
        val merged = homeCctv5.copy(
            lineList = ChannelLineList(homeCctv5.lineList + ChannelLine("http://backup/cctv5-new.m3u8")),
        )
        assertEquals(homeCctv5, merged)
        val list = ChannelFusionList(listOf(sportsFusion))

        val refreshed = FusionListOps.refreshFromSource(list, home.name, home.url, groupList("央视" to listOf(merged)))

        assertEquals(2, refreshed.single().video.channel.lineList.size)
    }

    @Test
    fun refreshOnlyTouchesSidesOfThatSource() {
        // 同名不同地址的源不是同一个源
        val sameNameOtherUrl = fusionOf(
            id = "f2",
            video = side(IptvSource(name = home.name, url = "http://other/tv.m3u"), "央视", homeCctv5),
            audio = side(backup, "体育", backupCctv5),
        )
        val list = ChannelFusionList(listOf(sportsFusion, sameNameOtherUrl))

        val refreshed = FusionListOps.refreshFromSource(list, home.name, home.url, groupList("央视" to emptyList(), "卫视" to listOf(backupCctv5)))

        assertTrue(refreshed[0].video.missing)
        assertSame(sportsFusion.audio, refreshed[0].audio)
        assertSame(sameNameOtherUrl, refreshed[1])
    }

    @Test
    fun refreshAudioSkipsLinePinnedByVideoInSameChannel() {
        // 聚合里同一个台：画面用线路 1，声音用线路 2；刷新后线路 2 没了
        val aggregate = IptvSource(name = "聚合", sourceType = IptvSource.SOURCE_TYPE_AGGREGATE)
        val before = channel("CCTV-5 体育", "CCTV5", "http://a/1.m3u8", "http://b/2.m3u8")
        val sameChannel = fusionOf(
            id = "f3",
            video = side(aggregate, "央视", before, lineUrl = "http://a/1.m3u8"),
            audio = side(aggregate, "央视", before, lineUrl = "http://b/2.m3u8"),
        )
        val after = channel("CCTV-5 体育", "CCTV5", "http://a/1.m3u8", "http://c/3.m3u8")

        val refreshed = FusionListOps.refreshFromSource(
            ChannelFusionList(listOf(sameChannel)), aggregate.name, aggregate.url, groupList("央视" to listOf(after)),
        ).single()

        assertEquals("http://a/1.m3u8", refreshed.video.lineUrl)
        assertEquals("http://c/3.m3u8", refreshed.audio.lineUrl)
    }

    // ───── 改名迁移、删源 ─────

    @Test
    fun migrateMovesOnlySidesOfOldIdentity() {
        val list = ChannelFusionList(listOf(sportsFusion))

        val migrated = FusionListOps.migrateSourceRef(list, home.name, home.url, "家里 IPTV", "http://home/tv2.m3u")

        assertEquals("家里 IPTV", migrated.single().video.iptvSourceName)
        assertEquals("http://home/tv2.m3u", migrated.single().video.iptvSourceUrl)
        assertSame(sportsFusion.audio, migrated.single().audio)
    }

    @Test
    fun migrateWithoutMatchOrChangeReturnsSameInstance() {
        val list = ChannelFusionList(listOf(sportsFusion))

        assertSame(list, FusionListOps.migrateSourceRef(list, home.name, home.url, home.name, home.url))
        assertSame(list, FusionListOps.migrateSourceRef(list, "不存在的源", "http://x", "新名", "http://y"))
    }

    @Test
    fun markSourceDeletedFlagsItsSides() {
        val list = ChannelFusionList(listOf(sportsFusion))

        val marked = FusionListOps.markSourceDeleted(list, backup.name, backup.url)

        assertTrue(marked.single().audio.missing)
        assertSame(sportsFusion.video, marked.single().video)
        // 已经标过 / 不相关的源不再生成新列表
        assertSame(marked, FusionListOps.markSourceDeleted(marked, backup.name, backup.url))
        assertSame(list, FusionListOps.markSourceDeleted(list, "不存在的源", ""))
    }

    // ───── 展示用 Channel ─────

    @Test
    fun displayChannelTakesVideoMetadataAndTagsLines() {
        val video = channel("CCTV-5 体育", "CCTV5", "http://home/1.m3u8", "http://home/2.m3u8")
            .let { it.copy(lineList = ChannelLineList(it.lineList.map { line -> line.copy(playbackType = 1, playbackFormat = "fmt") })) }
            .copy(logo = "http://logo/cctv5.png", epgID = "cctv5", channelNumber = 5)
        val fusion = fusionOf(
            id = "f1",
            video = side(home, "央视", video, lineUrl = "http://home/2.m3u8"),
            audio = side(backup, "体育", backupCctv5),
        )

        val display = FusionListOps.toDisplayChannel(fusion)

        assertEquals("CCTV-5 体育", display.name)
        assertEquals("http://logo/cctv5.png", display.logo)
        assertEquals("cctv5", display.epgID)
        assertEquals(5, display.channelNumber)
        // 钉住的线路排第一
        assertEquals(listOf("http://home/2.m3u8", "http://home/1.m3u8"), display.lineList.map { it.url })
        assertTrue(display.lineList.all { it.fusionId == "f1" })
        assertTrue(display.lineList.all { it.playbackType == null && it.playbackFormat == null })
        // 不和画面源原频道、别的融合频道判成同一个台
        assertNotEquals(video, display)
        assertNotEquals(display, FusionListOps.toDisplayChannel(fusion.copy(id = "f2")))
        assertEquals("赛事", FusionListOps.toDisplayChannel(fusion.copy(name = "赛事")).name)
    }

    // ───── 解析一路 ─────

    @Test
    fun resolveCurrentSourceUsesCurrentCatalogWithoutProxy() = runBlocking {
        val updated = channel("CCTV-5 体育", "CCTV5", "http://home/cctv5-uhd.m3u8?token=b")
        var cacheReads = 0

        val resolved = FusionListOps.resolveSide(
            sportsFusion.video, sportsFusion.audio.lineUrl,
            currentSource = home.copy(httpProxy = "http://proxy:8080"),
            currentCatalog = groupList("央视" to listOf(updated)),
            sources = listOf(home, backup),
        ) { cacheReads++; null }

        // 当前源的 httpProxy 不同也按「名 + 地址」认成当前源
        assertEquals(0, cacheReads)
        assertEquals("http://home/cctv5-uhd.m3u8?token=b", resolved.lineUrl)
        assertNull(resolved.channel.lineList.single().httpProxy)
    }

    @Test
    fun resolveOtherSourceReadsCacheAndInheritsItsProxy() = runBlocking {
        val cached = channel("CCTV-5 赛事原声", "CCTV5", "http://backup/cctv5.m3u8")

        val resolved = FusionListOps.resolveSide(
            sportsFusion.audio, sportsFusion.video.lineUrl,
            currentSource = home,
            currentCatalog = groupList("央视" to listOf(homeCctv5)),
            sources = listOf(home, backup),
        ) { source -> if (source == backup) groupList("体育" to listOf(cached)) else null }

        assertEquals("socks5://10.0.0.2:1080", resolved.channel.lineList.single().httpProxy)
        assertEquals("http://backup/cctv5.m3u8", resolved.lineUrl)
    }

    @Test
    fun resolveFallsBackToSnapshot() = runBlocking {
        // 没有缓存：用快照，仍补上那个源的代理
        val noCache = FusionListOps.resolveSide(
            sportsFusion.audio, null, home, ChannelGroupList(), listOf(home, backup),
        ) { null }
        assertEquals(backupCctv5.lineList.map { it.url }, noCache.channel.lineList.map { it.url })
        assertEquals("socks5://10.0.0.2:1080", noCache.channel.lineList.single().httpProxy)

        // 源已被删：原样用快照
        val deleted = FusionListOps.resolveSide(
            sportsFusion.audio, null, home, ChannelGroupList(), listOf(home),
        ) { error("源已删除，不该读缓存") }
        assertSame(sportsFusion.audio, deleted)
    }

    @Test
    fun resolveWithGroupCarriesConfigOfTheGroupItWasFoundIn() = runBlocking {
        val cached = channel("CCTV-5 赛事原声", "CCTV5", "http://backup/cctv5.m3u8")
        val sportsConfig = mapOf("DE" to "1", "HEADERS" to """{"Referer":"http://backup/"}""")
        val catalog = ChannelGroupList(
            listOf(
                ChannelGroup(name = "央视", channelList = ChannelList(listOf(homeCctv5)), config = mapOf("DE" to "2")),
                ChannelGroup(name = "体育", channelList = ChannelList(listOf(cached)), config = sportsConfig),
            )
        )

        val resolved = FusionListOps.resolveSideWithGroup(
            sportsFusion.audio, sportsFusion.video.lineUrl,
            currentSource = home,
            currentCatalog = groupList("央视" to listOf(homeCctv5)),
            sources = listOf(home, backup),
        ) { source -> if (source == backup) catalog else null }

        // 声音一路自己那一组的参数，不是同目录里别的分组的
        assertEquals(sportsConfig, resolved.groupConfig)
        // 一路本身和 resolveSide 一样：非当前源照样补那个源的代理
        assertEquals("socks5://10.0.0.2:1080", resolved.side.channel.lineList.single().httpProxy)
        assertEquals("http://backup/cctv5.m3u8", resolved.side.lineUrl)
    }

    @Test
    fun resolveWithGroupUsesCurrentCatalogGroupConfig() = runBlocking {
        val moved = channel("CCTV-5 体育", "CCTV5", "http://home/5-new.m3u8")
        val config = mapOf("SCRIPT" to "javascript://ysp.js?url=")

        // 原来的分组里没有了，同名找到了别的分组：参数跟着找到它的那个分组走
        val resolved = FusionListOps.resolveSideWithGroup(
            sportsFusion.video, sportsFusion.audio.lineUrl,
            currentSource = home,
            currentCatalog = ChannelGroupList(
                listOf(ChannelGroup(name = "体育", channelList = ChannelList(listOf(moved)), config = config)),
            ),
            sources = listOf(home, backup),
        ) { error("当前源不该读缓存") }

        assertEquals(config, resolved.groupConfig)
        assertEquals("体育", resolved.side.groupName)
    }

    @Test
    fun resolveWithGroupFallsBackToSnapshotWithoutConfig() = runBlocking {
        // 没有缓存：快照兜底，没有分组参数
        val noCache = FusionListOps.resolveSideWithGroup(
            sportsFusion.audio, null, home, ChannelGroupList(), listOf(home, backup),
        ) { null }
        assertTrue(noCache.groupConfig.isEmpty())
        assertEquals(backupCctv5.lineList.map { it.url }, noCache.side.channel.lineList.map { it.url })

        // 缓存里找不到台：同样没有参数，即使目录里的分组声明了
        val notFound = FusionListOps.resolveSideWithGroup(
            sportsFusion.audio, null, home, ChannelGroupList(), listOf(home, backup),
        ) {
            ChannelGroupList(
                listOf(
                    ChannelGroup(
                        name = "体育",
                        channelList = ChannelList(listOf(channel("CCTV-1", "CCTV1", "http://backup/cctv1.m3u8"))),
                        config = mapOf("DE" to "1"),
                    ),
                ),
            )
        }
        assertTrue(notFound.groupConfig.isEmpty())

        // 源已被删：原样用快照
        val deleted = FusionListOps.resolveSideWithGroup(
            sportsFusion.audio, null, home, ChannelGroupList(), listOf(home),
        ) { error("源已删除，不该读缓存") }
        assertSame(sportsFusion.audio, deleted.side)
        assertTrue(deleted.groupConfig.isEmpty())
    }

    @Test
    fun resolveBothSidesReadsSharedSourceCacheOnce() = runBlocking {
        val aggregate = IptvSource(name = "聚合", sourceType = IptvSource.SOURCE_TYPE_AGGREGATE)
        val cctv5 = channel("CCTV-5 体育", "CCTV5", "http://a/1.m3u8", "http://b/2.m3u8")
        val fusion = fusionOf(
            id = "f4",
            video = side(aggregate, "央视", cctv5, lineUrl = "http://a/1.m3u8"),
            audio = side(aggregate, "央视", cctv5, lineUrl = "http://b/2.m3u8"),
        )
        var cacheReads = 0

        val resolved = FusionListOps.resolve(fusion, home, ChannelGroupList(), listOf(home, aggregate)) {
            cacheReads++
            groupList("央视" to listOf(cctv5))
        }

        assertEquals(1, cacheReads)
        assertEquals("http://a/1.m3u8", resolved.video.lineUrl)
        assertEquals("http://b/2.m3u8", resolved.audio.lineUrl)
    }

    // ───── 增删改 ─────

    @Test
    fun addUpdateRemoveFind() {
        val id = FusionListOps.newId()
        assertNotEquals(id, FusionListOps.newId())
        val added = FusionListOps.add(ChannelFusionList(), sportsFusion.copy(id = id))
        assertNotNull(FusionListOps.find(added, id))

        val renamed = FusionListOps.update(added, added.single().copy(name = "赛事", audioOffsetMs = 1200))
        assertEquals("赛事", renamed.single().name)
        assertEquals(1200, renamed.single().audioOffsetMs)
        assertSame(renamed, FusionListOps.update(renamed, sportsFusion.copy(id = "不存在")))

        assertSame(renamed, FusionListOps.remove(renamed, "不存在"))
        assertTrue(FusionListOps.remove(renamed, id).isEmpty())
        assertNull(FusionListOps.find(ChannelFusionList(), id))
    }

    private fun fusionOf(id: String, video: ChannelFusionSource, audio: ChannelFusionSource) =
        ChannelFusion(id = id, video = video, audio = audio)

    private fun side(
        source: IptvSource,
        group: String,
        channel: Channel,
        lineUrl: String = channel.lineList.first().url,
    ) = ChannelFusionSource(
        iptvSourceName = source.name,
        iptvSourceUrl = source.url,
        groupName = group,
        channel = channel,
        lineUrl = lineUrl,
    )

    private fun groupList(vararg groups: Pair<String, List<Channel>>) = ChannelGroupList(
        groups.map { (name, channels) ->
            ChannelGroup(name = name, channelList = ChannelList(channels))
        }
    )

    private fun channel(name: String, standardName: String, vararg urls: String) = Channel(
        name = name,
        standardName = standardName,
        lineList = ChannelLineList(urls.map { ChannelLine(it) }),
    )
}
