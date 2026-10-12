package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.github.mytv.core.data.entities.epg.EpgProgramme
import java.util.Calendar
import java.util.TimeZone

class VideoPlayerControllerEpgTimelineTest {
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalTimeZone)
    }

    private fun localTime(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    private fun programme(startAt: Long, endAt: Long, title: String = "节目") =
        EpgProgramme(startAt = startAt, endAt = endAt, title = title)

    @Test
    fun windowStartSnapsToFifteenMinuteGrid() {
        val anchor = localTime(2024, 1, 15, 20, 7) + 30_000L

        // 20:07:30 - 90 分钟 = 18:37:30，向下吸附到 18:30
        assertEquals(localTime(2024, 1, 15, 18, 30), epgTimelineWindowStart(anchor))
    }

    @Test
    fun windowStartKeepsPlayheadInsideTheWindow() {
        val anchor = localTime(2024, 1, 15, 0, 3)
        val start = epgTimelineWindowStart(anchor)
        val leadMs = anchor - start

        assertTrue(start <= anchor)
        // 向下吸附后播放位置的提前量落在 [90, 105) 分钟内
        assertTrue("提前量应在窗口半径与吸附步长之间: $leadMs", leadMs >= 90 * 60_000L)
        assertTrue("提前量不应超过窗口半径加吸附步长: $leadMs", leadMs < 105 * 60_000L)
    }

    @Test
    fun blocksOnlyIncludeProgrammesIntersectingWindow() {
        val windowStart = localTime(2024, 1, 15, 18, 0)
        val span = 3 * 60 * 60_000L
        val now = localTime(2024, 1, 15, 19, 30)
        val programmes = listOf(
            programme(localTime(2024, 1, 15, 17, 0), localTime(2024, 1, 15, 19, 0), "已播完"),
            programme(localTime(2024, 1, 15, 19, 0), localTime(2024, 1, 15, 20, 0), "正在播出"),
            programme(localTime(2024, 1, 15, 20, 0), localTime(2024, 1, 15, 21, 0), "未播出"),
            programme(localTime(2024, 1, 15, 20, 30), localTime(2024, 1, 15, 22, 30), "右溢出"),
            programme(localTime(2024, 1, 15, 16, 0), localTime(2024, 1, 15, 17, 0), "窗口前"),
            programme(localTime(2024, 1, 15, 22, 0), localTime(2024, 1, 15, 23, 0), "窗口后"),
            programme(localTime(2024, 1, 15, 21, 0), localTime(2024, 1, 15, 21, 0), "异常区间"),
        )

        val blocks = buildEpgTimelineBlocks(programmes, windowStart, span, now)

        assertEquals(
            listOf("已播完", "正在播出", "未播出", "右溢出"),
            blocks.map { it.programme.title },
        )
        // 左溢出块裁到窗口左缘：17:00–19:00 只显示 18:00–19:00，占 1/3 宽
        assertEquals(0f, blocks[0].leftFraction, 1e-6f)
        assertEquals(1f / 3f, blocks[0].widthFraction, 1e-6f)
        assertEquals(EpgTimelineProgrammeState.PAST, blocks[0].state)
        assertEquals(EpgTimelineProgrammeState.LIVE, blocks[1].state)
        assertEquals(EpgTimelineProgrammeState.FUTURE, blocks[2].state)
        // 19:00–20:00 在 18:00–21:00 窗口内占 1/3 宽
        assertEquals(1f / 3f, blocks[1].leftFraction, 1e-6f)
        assertEquals(1f / 3f, blocks[1].widthFraction, 1e-6f)
        assertEquals(2f / 3f, blocks[2].leftFraction, 1e-6f)
        assertEquals(1f / 3f, blocks[2].widthFraction, 1e-6f)
        // 右溢出块裁到窗口右缘：20:30–22:30 只显示 20:30–21:00，占 1/6 宽
        assertEquals(5f / 6f, blocks[3].leftFraction, 1e-6f)
        assertEquals(1f / 6f, blocks[3].widthFraction, 1e-6f)
        // 不变量：任何块都不越过窗口边界
        blocks.forEach { block ->
            assertTrue(
                "块超出窗口: ${block.programme.title}",
                block.leftFraction >= 0f && block.leftFraction + block.widthFraction <= 1f + 1e-6f,
            )
        }
    }

    @Test
    fun gridMarksFallOnLocalHalfHours() {
        val windowStart = localTime(2024, 1, 15, 18, 30)
        val span = 90 * 60_000L

        val marks = epgTimelineGridMarks(windowStart, span)

        assertEquals(4, marks.size)
        assertFalse(marks[0].isHour)
        assertTrue(marks[1].isHour)
        assertTrue(marks[3].isHour)
        assertEquals(0f, marks[0].fraction, 1e-6f)
        assertEquals(1f / 3f, marks[1].fraction, 1e-6f)
        marks.forEach { mark ->
            val minute = Calendar.getInstance().apply { timeInMillis = mark.timeMs }.get(Calendar.MINUTE)
            assertTrue("刻度须落在本地整点或半点: $minute", minute == 0 || minute == 30)
        }
    }

    @Test
    fun findProgrammeAtPicksLastStartedRunningProgramme() {
        // XMLTV 允许重叠：取后开始、且仍在播出的那一行
        val longRunning = programme(0, 100, "长节目")
        val inserted = programme(50, 60, "插播")
        val programmes = listOf(longRunning, inserted)

        assertEquals("插播", findEpgProgrammeAt(programmes, 55)?.title)
        assertEquals("长节目", findEpgProgrammeAt(programmes, 80)?.title)
        assertNull(findEpgProgrammeAt(programmes, 100))
        assertNull(findEpgProgrammeAt(programmes, -1))
    }

    @Test
    fun selectActionPlaysEndedProgrammeFromItsStart() {
        val now = 2_000_000L
        val ended = programme(0, 500, "已播完")
        val programmes = listOf(ended, programme(500, 3_000, "正在播出"))

        assertEquals(
            EpgTimelineSelectAction.PlayProgramme(ended),
            resolveEpgTimelineSelectAction(programmes, 400, now),
        )
    }

    @Test
    fun selectActionReturnsToLiveWhenTimeshifted() {
        val now = 2_000_000L
        val programmes = listOf(programme(0, 3_000_000, "正在播出"))

        assertEquals(
            EpgTimelineSelectAction.BackToLive,
            resolveEpgTimelineSelectAction(programmes, now - 5 * 60_000L, now),
        )
    }

    @Test
    fun selectActionDoesNothingAtLiveEdge() {
        val now = 2_000_000L
        val programmes = listOf(programme(0, 3_000_000, "正在播出"))

        assertEquals(
            EpgTimelineSelectAction.None,
            resolveEpgTimelineSelectAction(programmes, now, now),
        )
    }

    @Test
    fun selectActionDoesNothingInEpgGap() {
        val now = 2_000_000L
        val programmes = listOf(programme(0, 100, "已播完"))

        assertEquals(
            EpgTimelineSelectAction.None,
            resolveEpgTimelineSelectAction(programmes, 500, now),
        )
    }

    @Test
    fun tapOnEndedProgrammePlaysItWhilePlayheadIsLive() {
        val now = 2_000_000L
        val ended = programme(0, 500, "已播完")
        val programmes = listOf(ended, programme(500, 3_000_000, "正在播出"))

        assertEquals(
            EpgTimelineSelectAction.PlayProgramme(ended),
            resolveEpgTimelineSelectAction(programmes, positionMs = now, nowMs = now, targetMs = 200),
        )
    }

    @Test
    fun tapOnLiveProgrammeReturnsToLiveOnlyWhenTimeshifted() {
        val now = 2_000_000L
        val programmes = listOf(programme(0, 3_000_000, "正在播出"))

        // 点在直播节目还没播到的那段，是否回直播仍按播放位置判断
        assertEquals(
            EpgTimelineSelectAction.BackToLive,
            resolveEpgTimelineSelectAction(programmes, positionMs = now - 5 * 60_000L, nowMs = now, targetMs = 2_500_000),
        )
        assertEquals(
            EpgTimelineSelectAction.None,
            resolveEpgTimelineSelectAction(programmes, positionMs = now, nowMs = now, targetMs = 2_500_000),
        )
    }

    @Test
    fun tapOnFutureProgrammeReportsNotAired() {
        val now = 2_000_000L
        val programmes = listOf(programme(0, 3_000_000, "正在播出"), programme(3_000_000, 4_000_000, "未播出"))

        assertEquals(
            EpgTimelineSelectAction.NotAired,
            resolveEpgTimelineSelectAction(programmes, positionMs = now, nowMs = now, targetMs = 3_500_000),
        )
    }

    @Test
    fun timeAtMapsFractionAcrossWindowAndClampsOutside() {
        val windowStart = 1_000_000L

        assertEquals(windowStart, epgTimelineTimeAt(windowStart, 0f))
        assertEquals(windowStart + EPG_TIMELINE_WINDOW_HALF_SPAN_MS, epgTimelineTimeAt(windowStart, 0.5f))
        assertEquals(windowStart + EPG_TIMELINE_WINDOW_SPAN_MS, epgTimelineTimeAt(windowStart, 1f))
        assertEquals(windowStart, epgTimelineTimeAt(windowStart, -0.2f))
        assertEquals(windowStart + EPG_TIMELINE_WINDOW_SPAN_MS, epgTimelineTimeAt(windowStart, 1.3f))
    }
}
