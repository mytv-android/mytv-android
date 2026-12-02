package com.github.mytv.android.ui.screen.channels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.utils.FusionNavigation
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.iptvsource.IptvSource

class FusionPickOpsTest {
    private val home = IptvSource(name = "家庭订阅", url = "http://home/tv.m3u")
    private val backup = IptvSource(name = "备用线路", url = "http://backup/tv.m3u", httpProxy = "socks5://10.0.0.2:1080")

    private val homeCctv5 = channel("CCTV-5 体育", ChannelLine("http://home/cctv5.m3u8"))
    private val video = FusionPickOps.sideOf(home, isCurrentSource = true, "央视", homeCctv5, homeCctv5.lineList.first())

    // ───── 播放器发来的导航 ─────

    @Test
    fun repeatedPickAudioKeepsPreviewAndBack() {
        val current = FusionPickOps.pickedVideo(FusionPickOps.startNew(), video)
            .copy(previewSource = backup, groupIdx = 3, draftId = "draft")

        val result = FusionPickOps.navigate(current, FusionNavigation.PickAudio(video))

        // 校准页「换一个声音」：原地不动，只清掉没保存的草稿
        assertEquals(current.copy(draftId = null), result.pick)
        assertEquals(FusionPickBack.ToPickVideo, result.pick?.back)
        assertNull(result.focusFusionId)
    }

    @Test
    fun pickAudioFromShortcutStartsFreshAndExitsOnBack() {
        val result = FusionPickOps.navigate(null, FusionNavigation.PickAudio(video))

        assertEquals(FusionPickStage.Audio, result.pick?.stage)
        assertEquals(video, result.pick?.video)
        assertEquals(FusionPickBack.Exit, result.pick?.back)
        assertNull(result.pick?.previewSource)
    }

    @Test
    fun pickAudioForAnotherVideoReplacesState() {
        val other = video.copy(lineUrl = "http://home/cctv5-backup.m3u8")
        val current = FusionPickOps.pickedVideo(FusionPickOps.startNew(), video).copy(groupIdx = 2)

        val result = FusionPickOps.navigate(current, FusionNavigation.PickAudio(other))

        assertEquals(other, result.pick?.video)
        assertEquals(0, result.pick?.groupIdx)
        assertEquals(FusionPickBack.Exit, result.pick?.back)
    }

    @Test
    fun replaceFromCalibrationBacksToGroup() {
        val audio = FusionPickOps.navigate(null, FusionNavigation.PickAudio(video, replaceId = "f1"))
        val videoPick = FusionPickOps.navigate(null, FusionNavigation.PickVideo("f1"))

        assertEquals(FusionPickBack.Group("f1"), audio.pick?.back)
        assertEquals(FusionPickStage.Video, videoPick.pick?.stage)
        assertEquals(FusionPickBack.Group("f1"), videoPick.pick?.back)
    }

    @Test
    fun repeatedPickVideoIsIdempotent() {
        val current = FusionPickOps.startReplaceVideo(fusion("f1")).copy(previewSource = backup)

        val result = FusionPickOps.navigate(current, FusionNavigation.PickVideo("f1"))

        assertSame(current, result.pick)
    }

    @Test
    fun fusionGroupExitsSelection() {
        val current = FusionPickOps.pickedVideo(FusionPickOps.startNew(), video)

        val result = FusionPickOps.navigate(current, FusionNavigation.FusionGroup("f1", saved = true))

        assertNull(result.pick)
        assertEquals("f1", result.focusFusionId)
        assertNull(result.drawerFusionId)
    }

    // ───── 返回键 ─────

    @Test
    fun backFromPickAudioReturnsToPickVideo() {
        val current = FusionPickOps.pickedVideo(FusionPickOps.startNew(), video).copy(previewSource = backup)

        val back = FusionPickOps.back(current).pick

        assertEquals(FusionPickStage.Video, back?.stage)
        assertNull(back?.video)
        assertEquals(FusionPickBack.Exit, back?.back)
        // 预览的源保留
        assertEquals(backup, back?.previewSource)
        assertNull(FusionPickOps.back(back!!).pick)
    }

    @Test
    fun backFromDrawerReplaceReopensDrawer() {
        val result = FusionPickOps.back(FusionPickOps.startReplaceAudio(fusion("f1")))

        assertNull(result.pick)
        assertEquals("f1", result.focusFusionId)
        assertEquals("f1", result.drawerFusionId)
    }

    // ───── 不能选的线路 / 台 ─────

    @Test
    fun webLinesAreBlocked() {
        val web = channel(
            "网页台",
            ChannelLine("http://web/a", hybridType = ChannelLine.HybridType.WebView),
            ChannelLine("http://web/b", hybridType = ChannelLine.HybridType.WebViewVideo),
        )

        assertEquals(FusionLineBlock.Web, FusionPickOps.channelBlock(web, FusionPickOps.startNew()))
    }

    @Test
    fun videoChannelStaysPickableWhenItHasAnotherLine() {
        val twoLines = homeCctv5.copy(
            lineList = ChannelLineList(homeCctv5.lineList + ChannelLine("http://home/cctv5-b.m3u8"))
        )
        val pickAudio = FusionPickOps.pickedVideo(FusionPickOps.startNew(), video)

        assertNull(FusionPickOps.channelBlock(twoLines, pickAudio))
        assertTrue(FusionPickOps.containsVideoLine(twoLines, pickAudio))
        assertEquals(FusionLineBlock.AsVideo, FusionPickOps.lineBlock(twoLines.lineList.first(), pickAudio))
        assertNull(FusionPickOps.lineBlock(twoLines.lineList.last(), pickAudio))
    }

    @Test
    fun singleLineVideoChannelIsBlockedOnlyWhenPickingAudio() {
        val pickAudio = FusionPickOps.pickedVideo(FusionPickOps.startNew(), video)

        assertEquals(FusionLineBlock.AsVideo, FusionPickOps.channelBlock(homeCctv5, pickAudio))
        assertNull(FusionPickOps.channelBlock(homeCctv5, FusionPickOps.startNew()))
        assertFalse(FusionPickOps.containsVideoLine(homeCctv5, FusionPickOps.startNew()))
    }

    // ───── 选中的一路 ─────

    @Test
    fun sideFromAnotherSourceInheritsItsProxy() {
        val backupCctv5 = channel("CCTV-5 赛事原声", ChannelLine("http://backup/cctv5.m3u8"))

        val side = FusionPickOps.sideOf(backup, isCurrentSource = false, "体育", backupCctv5, backupCctv5.lineList.first())

        assertEquals("备用线路", side.iptvSourceName)
        assertEquals("http://backup/tv.m3u", side.iptvSourceUrl)
        assertEquals("体育", side.groupName)
        assertEquals("http://backup/cctv5.m3u8", side.lineUrl)
        assertEquals("socks5://10.0.0.2:1080", side.channel.lineList.single().httpProxy)
        // 当前源不写代理，播放端会回落到当前源的代理
        assertNull(video.channel.lineList.single().httpProxy)
    }

    @Test
    fun replacingAudioResetsOffsetReplacingVideoKeepsIt() {
        val stored = fusion("f1").copy(audioOffsetMs = 800, autoAligned = true)
        val other = video.copy(lineUrl = "http://home/other.m3u8")

        val audio = FusionPickOps.replaced(stored, FusionPickStage.Audio, other)
        val replacedVideo = FusionPickOps.replaced(stored, FusionPickStage.Video, other)

        assertEquals(other, audio.audio)
        assertEquals(0, audio.audioOffsetMs)
        assertFalse(audio.autoAligned)
        assertEquals(other, replacedVideo.video)
        assertEquals(800, replacedVideo.audioOffsetMs)
        assertFalse(replacedVideo.autoAligned)
    }

    private fun fusion(id: String) = ChannelFusion(id = id, video = video, audio = video)

    private fun channel(name: String, vararg lines: ChannelLine) = Channel(
        name = name,
        lineList = ChannelLineList(lines.toList()),
    )
}
