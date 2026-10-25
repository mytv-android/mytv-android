package com.github.mytv.android.ui.screen.epgguide.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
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
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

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
    private var channels by mutableStateOf(directory(channel))
    private var epgs by mutableStateOf(schedule(channel, first, second))
    private var selectedDate by mutableStateOf(day)
    private val focused = mutableListOf<Pair<Channel, EpgProgramme?>>()
    private var originalShowLogo = false
    private val noProgramText get() = InstrumentationRegistry.getInstrumentation()
        .targetContext.getString(R.string.ui_no_program)

    @Before fun disableLogoRequests() {
        originalShowLogo = Configs.uiShowChannelLogo
        Configs.uiShowChannelLogo = false
    }

    @After fun restoreLogoRequests() {
        // Remove the rows before restoring the setting so teardown cannot request a logo.
        try {
            compose.runOnIdle { channels = ChannelGroupList() }
            compose.waitForIdle()
        } finally {
            Configs.uiShowChannelLogo = originalShowLogo
        }
    }

    @Test fun nonemptyRefreshRetainsFocusedNodeThroughMapAndRowPreparation() {
        showGrid()
        publishNext() // initial map
        publishNext() // initial row
        requestFocus(channel.name)
        requestFocus(second.title)
        val originalNode = focusable(second.title).assertIsFocused().fetchSemanticsNode().id
        compose.runOnIdle {
            focused.clear()
            epgs = schedule(channel, first.copy(title = "First refreshed"), second.copy(description = "new"))
        }
        assertFocusedNode(second.title, originalNode) // map pending
        compose.onNodeWithText(first.title).assertExists()
        publishNext()
        assertFocusedNode(second.title, originalNode) // row pending
        compose.onNodeWithText(first.title).assertExists()
        publishNext()
        assertFocusedNode(second.title, originalNode)
        compose.onNodeWithText("First refreshed").assertExists()
        compose.onNodeWithText(first.title).assertDoesNotExist()
        compose.runOnIdle {
            // The name was focused earlier, but its refresh must not overwrite the second block.
            assertTrue(focused.isEmpty())
        }
    }

    @Test fun initialPendingDoesNotClaimNoProgramsBeforeBothStagesFinish() {
        epgs = EpgList()
        showGrid()
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishNext() // matching has confirmed no match; row preparation is still pending
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishNext()
        compose.onNodeWithText(noProgramText).assertExists()
    }

    @Test fun focusedNameReceivesDelayedAndRefreshedInfoWithoutRefocusOrScroll() {
        showGrid()
        requestFocus(channel.name)
        val originalNode = focusable(channel.name).assertIsFocused().fetchSemanticsNode().id
        val midnight = SimpleDateFormat("HH:mm", Locale.getDefault()).format(day)
        val originalLeft = compose.onNodeWithText(midnight, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        compose.runOnIdle { assertEquals(listOf(channel to null), focused) }
        publishNext()
        assertFocusedNode(channel.name, originalNode)
        compose.runOnIdle { assertEquals(listOf(channel to null, channel to first), focused) }
        publishNext()
        compose.runOnIdle { assertEquals(2, focused.size) }

        val refreshed = first.copy(title = "First refreshed")
        compose.runOnIdle { epgs = schedule(channel, refreshed, second) }
        compose.runOnIdle { assertEquals(2, focused.size) }
        publishNext()
        compose.runOnIdle {
            assertEquals(channel to refreshed, focused.last())
            assertEquals(3, focused.size)
        }
        publishNext()
        assertFocusedNode(channel.name, originalNode)
        assertEquals(originalLeft, compose.onNodeWithText(midnight, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left, 0.5f)
        compose.runOnIdle { assertEquals(3, focused.size) }
    }

    @Test fun emptyRefreshReplacesPublishedBlocksOnlyAfterPreparation() {
        showGrid()
        publishNext()
        publishNext()
        requestFocus(second.title)
        val originalNode = focusable(second.title).assertIsFocused().fetchSemanticsNode().id
        compose.runOnIdle { epgs = EpgList() }
        assertFocusedNode(second.title, originalNode)
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishNext()
        assertFocusedNode(second.title, originalNode)
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
        publishNext()
        compose.onNodeWithText(second.title).assertDoesNotExist()
        compose.onNodeWithText(noProgramText).assertExists()
    }

    @Test fun dateChangeHidesOldLayoutAndDiscardsInFlightRow() {
        val tomorrow = first.copy(startAt = nextDay, endAt = nextDay + 1_800_000L, title = "Next day")
        epgs = schedule(channel, first, second, tomorrow)
        showGrid()
        publishNext()
        publishNext()
        requestFocus(second.title)
        compose.runOnIdle { epgs = schedule(channel, first.copy(title = "Old refresh"), second, tomorrow) }
        publishNext() // queue the old day's row without publishing it
        compose.runOnIdle { selectedDate = nextDay }
        assertOldDayAbsent()
        publishNext() // cancelled old-day row
        assertOldDayAbsent()
        publishNext() // new-day map
        assertOldDayAbsent()
        publishNext() // new-day row
        compose.onNodeWithText(tomorrow.title).assertExists()
        assertOldDayAbsent()
    }

    @Test fun channelChangeDoesNotExposeOrPublishInFlightOldMatch() {
        showGrid()
        publishNext()
        publishNext()
        requestFocus(channel.name)
        compose.runOnIdle { epgs = schedule(channel, first.copy(title = "Old refresh"), second) }
        compose.waitForIdle() // leave the old channel's map queued
        val replacement = Channel(name = "Channel B", epgID = "b", hash = 2)
        val replacementProgram = first.copy(title = "Replacement")
        compose.runOnIdle {
            channels = directory(replacement)
            epgs = schedule(replacement, replacementProgram)
            focused.clear()
        }
        requestFocus(replacement.name)
        compose.runOnIdle { assertEquals(listOf(replacement to null), focused) }
        assertOldDayAbsent()
        publishNext() // cancelled old-channel map
        assertOldDayAbsent()
        compose.runOnIdle { assertEquals(listOf(replacement to null), focused) }
        publishNext() // replacement map
        compose.runOnIdle { assertEquals(replacement to replacementProgram, focused.last()) }
        assertOldDayAbsent()
        publishNext()
        compose.onNodeWithText(replacementProgram.title).assertExists()
        focusable(replacement.name).assertIsFocused()
        compose.runOnIdle { assertTrue(focused.all { it.first == replacement }) }
    }

    private fun showGrid() {
        val keyboardInput = object : InputModeManager {
            override val inputMode: InputMode get() = InputMode.Keyboard
            override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalInputModeManager provides keyboardInput,
                // Keep the channel column and two half-hour blocks visible on small test devices.
                LocalDensity provides Density(0.5f),
            ) {
                MaterialTheme {
                    EpgGuideCombinedGrid(
                        modifier = Modifier.size(640.dp, 320.dp),
                        channelGroupListProvider = { channels },
                        epgListProvider = { epgs },
                        selectedDateProvider = { selectedDate },
                        onProgramFocused = { channel, program -> focused += channel to program },
                        workerDispatcher = worker,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun publishNext() {
        compose.runOnIdle { worker.runNext() }
        compose.waitForIdle()
    }

    private fun focusable(text: String) = compose.onNode(
        SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus) and
            (hasText(text) or hasAnyDescendant(hasText(text))),
    )

    private fun requestFocus(text: String) {
        focusable(text).performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
        focusable(text).assertIsFocused()
    }

    private fun assertFocusedNode(text: String, id: Int) {
        assertEquals(id, focusable(text).assertIsFocused().fetchSemanticsNode().id)
    }

    private fun assertOldDayAbsent() {
        compose.onNodeWithText(first.title).assertDoesNotExist()
        compose.onNodeWithText(second.title).assertDoesNotExist()
        compose.onNodeWithText("Old refresh").assertDoesNotExist()
        compose.onNodeWithText(noProgramText).assertDoesNotExist()
    }

    private fun directory(channel: Channel) = ChannelGroupList(
        listOf(ChannelGroup(name = "Group", channelList = ChannelList(listOf(channel)))),
    )

    private fun schedule(channel: Channel, vararg programs: EpgProgramme) = EpgList(
        listOf(Epg(id = channel.epgID, programmeList = EpgProgrammeList(programs.toList()))),
    )

    private class PausedDispatcher : CoroutineDispatcher() {
        private val pending = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.add(block) }
        fun runNext() { checkNotNull(pending.poll()) { "No queued EPG preparation" }.run() }
    }
}
