package com.github.mytv.android.ui.screensold.main.components

import com.github.mytv.core.data.entities.epg.EpgProgramme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class GuidePlaybackProgrammeTest {
    private val beforeSeek = EpgProgramme(startAt = 0L, endAt = 1_000L, title = "seek 前节目")
    private val afterSeek = EpgProgramme(startAt = 1_000L, endAt = 2_000L, title = "seek 后节目")
    private val programmes = listOf(beforeSeek, afterSeek)

    @Test
    fun virtualTimeshiftUsesProgrammeAtReloadStart() {
        val virtual = EpgProgramme(
            startAt = -1_000L,
            endAt = 2_000L,
            title = "直播回看",
            isVirtual = true,
        )

        assertEquals(
            afterSeek,
            resolveGuidePlaybackProgramme(virtual, reloadStartAt = 1_500L, programmes = programmes),
        )
    }

    @Test
    fun clearedVirtualSessionStillUsesProgrammeAtReloadStart() {
        assertEquals(
            afterSeek,
            resolveGuidePlaybackProgramme(null, reloadStartAt = 1_500L, programmes = programmes),
        )
    }

    @Test
    fun finiteReplayKeepsOriginalProgramme() {
        val replay = afterSeek.copy(startAt = 1_200L)

        assertSame(
            replay,
            resolveGuidePlaybackProgramme(replay, reloadStartAt = 500L, programmes = programmes),
        )
    }

    @Test
    fun liveWithoutSeekKeepsExistingEmptyState() {
        assertNull(resolveGuidePlaybackProgramme(null, reloadStartAt = -1L, programmes = programmes))
    }
}
