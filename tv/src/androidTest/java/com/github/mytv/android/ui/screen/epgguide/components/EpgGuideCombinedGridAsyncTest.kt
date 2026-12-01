package com.github.mytv.android.ui.screen.epgguide.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.android.R
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import java.util.Calendar
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 节目行在工作线程上准备布局：匹配 / 布局未就绪时不提前显示「暂无节目」，
 * 刷新时保留已发布的节目块直到替换就绪，换日期立即藏起旧日期的块。
 */
@RunWith(AndroidJUnit4::class)
class EpgGuideCombinedGridAsyncTest {
    @get:Rule val compose = createComposeRule()

    private val worker = PausedDispatcher()
    private val channel = Channel(name = "Channel A", epgID = "a", hash = 1)
    private val day = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 2)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val nextDay = Calendar.getInstance().apply {
        timeInMillis = day
        add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis
    private val first = EpgProgramme(startAt = day, endAt = day + 1_800_000L, title = "First")
    private val second = EpgProgramme(startAt = first.endAt, endAt = day + 3_600_000L, title = "Second")
    private val catalog = buildEpgGuideCatalog(
        ChannelGroupList(listOf(ChannelGroup(name = "Group", channelList = ChannelList(listOf(channel))))),
        emptySet(),
        "Favorites",
    )
    private val state = EpgGuideGridState(LazyListState(), ScrollState(0))
    private var selectedDay by mutableLongStateOf(day)
    private var originalShowLogo = false
    private val noProgramText get() = InstrumentationRegistry.getInstrumentation()
        .targetContext.getString(R.string.ui_no_program)

    @Before fun disableLogoRequests() {
        originalShowLogo = Configs.uiShowChannelLogo
        Configs.uiShowChannelLogo = false
    }

    @After fun restoreLogoRequests() {
        Configs.uiShowChannelLogo = originalShowLogo
    }

    @Test fun pendingRowDoesNotClaimNoProgramsBeforePreparationFinishes() {
        showGrid()
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishMatch() // 匹配已确认没有节目，行布局还在准备
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishNext()
        compose.onNodeWithText(noProgramText).assertExists()
    }

    @Test fun refreshKeepsPublishedBlocksUntilReplacementIsPrepared() {
        showGrid()
        publishMatch(first, second)
        publishNext()
        compose.onNodeWithText(second.title).assertExists()

        publishMatch()
        compose.onNodeWithText(second.title).assertExists()
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishNext()
        compose.onNodeWithText(second.title).assertDoesNotExist()
        compose.onNodeWithText(noProgramText).assertExists()
    }

    @Test fun dateChangeHidesOldLayoutAndDiscardsInFlightRow() {
        val tomorrow = first.copy(startAt = nextDay, endAt = nextDay + 1_800_000L, title = "Next day")
        showGrid()
        publishMatch(first, second, tomorrow)
        publishNext()
        publishMatch(first.copy(title = "Old refresh"), second, tomorrow) // 旧日期的行刷新排队，不发布
        compose.runOnIdle { selectedDay = nextDay }
        assertOldDayAbsent()
        publishNext() // 已取消的旧日期行
        assertOldDayAbsent()
        publishNext() // 新日期的行
        compose.onNodeWithText(tomorrow.title).assertExists()
        assertOldDayAbsent()
    }

    private fun showGrid() {
        compose.setContent {
            // 让频道列和两个半小时节目块在小屏测试设备上都可见
            CompositionLocalProvider(LocalDensity provides Density(0.5f)) {
                MaterialTheme {
                    EpgGuideGrid(
                        state = state,
                        catalog = catalog,
                        dayStart = selectedDay,
                        metrics = EpgGuideGridMetrics.Landscape,
                        style = rememberEpgGuideGridStyle(bare = false),
                        showFocus = { false },
                        dateLabel = {},
                        onCellTap = { _, _ -> },
                        onCellLongPress = { _, _ -> },
                        modifier = Modifier.size(640.dp, 320.dp),
                        workerDispatcher = worker,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun publishMatch(vararg programs: EpgProgramme) {
        compose.runOnIdle {
            val epg = if (programs.isEmpty()) null else Epg(id = channel.epgID, programmeList = EpgProgrammeList(programs.toList()))
            state.match = EpgGuideMatch(catalog, mapOf(channel to epg))
        }
        compose.waitForIdle()
    }

    private fun publishNext() {
        compose.runOnIdle { worker.runNext() }
        compose.waitForIdle()
    }

    private fun assertOldDayAbsent() {
        compose.onNodeWithText(first.title).assertDoesNotExist()
        compose.onNodeWithText(second.title).assertDoesNotExist()
        compose.onNodeWithText("Old refresh").assertDoesNotExist()
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
    }

    private class PausedDispatcher : CoroutineDispatcher() {
        private val pending = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.add(block) }
        fun runNext() { checkNotNull(pending.poll()) { "No queued EPG preparation" }.run() }
    }
}
