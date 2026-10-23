package com.github.mytv.android.ui.screensold.classicchannel.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.mytv.android.ui.material.DebounceState
import com.github.mytv.android.ui.material.rememberDebounceState
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicSwitchingStateTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun committedFocusKeepsStateAndRestoresTwoRowAnchor() {
        val channels = ChannelList(List(30) { Channel(name = "Channel-$it", hash = it) })
        val group = ChannelGroup(name = "Group", channelList = channels)
        val source = IptvSource(name = "Source", url = "https://example.com/source.m3u")
        var focusedIndex by mutableIntStateOf(4)
        lateinit var observed: LazyListState
        compose.setContent {
            val state = rememberClassicChannelListState(source, group, channels, focusedIndex)
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val original = observed
        assertEquals(2, original.firstVisibleItemIndex)
        for (next in (0..29) + (29 downTo 0) + listOf(29, 0)) {
            compose.runOnIdle { focusedIndex = next }
            compose.runOnIdle {
                assertSame(original, observed)
                assertEquals(maxOf(0, next - 2), observed.firstVisibleItemIndex)
                assertEquals(0, observed.firstVisibleItemScrollOffset)
            }
        }
    }

    @Test
    fun unrelatedRecompositionDoesNotRepeatFocusPositioning() {
        val channels = ChannelList(List(30) { Channel(name = "Channel-$it", hash = it) })
        val group = ChannelGroup(name = "Group", channelList = channels)
        var focusedIndex by mutableIntStateOf(8)
        var revision by mutableIntStateOf(0)
        var observedRevision = -1
        lateinit var observed: LazyListState
        compose.setContent {
            val currentRevision = revision
            val state = rememberClassicChannelListState(null, group, channels, focusedIndex)
            SideEffect {
                observed = state
                observedRevision = currentRevision
            }
        }
        compose.waitForIdle()
        val original = observed
        assertEquals(6, original.firstVisibleItemIndex)
        compose.runOnIdle { observed.requestScrollToItem(12, 9) }
        repeat(3) {
            compose.runOnIdle { revision++ }
            compose.runOnIdle {
                assertSame(original, observed)
                assertEquals(revision, observedRevision)
                assertEquals(12, observed.firstVisibleItemIndex)
                assertEquals(9, observed.firstVisibleItemScrollOffset)
            }
        }
        compose.runOnIdle { focusedIndex = 14 }
        compose.runOnIdle {
            assertSame(original, observed)
            assertEquals(12, observed.firstVisibleItemIndex)
            assertEquals(0, observed.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun touchFocusIsConsumedWithoutPullbackOrKeyboardReplay() {
        val channels = ChannelList(List(30) { Channel(name = "Channel-$it", hash = it) })
        val group = ChannelGroup(name = "Group", channelList = channels)
        var focusedIndex by mutableIntStateOf(8)
        var keyboardMode by mutableStateOf(false)
        lateinit var observed: LazyListState
        compose.setContent {
            val state = rememberClassicChannelListState(
                null, group, channels, focusedIndex, restoreFocusPosition = keyboardMode,
            )
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val original = observed
        compose.runOnIdle {
            observed.requestScrollToItem(16, 7)
            focusedIndex = 12
        }
        compose.runOnIdle {
            assertSame(original, observed)
            assertEquals(16, observed.firstVisibleItemIndex)
            assertEquals(7, observed.firstVisibleItemScrollOffset)
            keyboardMode = true
        }
        compose.runOnIdle {
            assertEquals(16, observed.firstVisibleItemIndex)
            assertEquals(7, observed.firstVisibleItemScrollOffset)
            focusedIndex = 13
        }
        compose.runOnIdle {
            assertSame(original, observed)
            assertEquals(11, observed.firstVisibleItemIndex)
            assertEquals(0, observed.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun channelComponentRetainsC15AcrossGroupFocusAndParentUpdates() {
        val channels = ChannelList(List(30) { Channel(name = "Channel-$it", hash = it) })
        val group = ChannelGroup(name = "Group", channelList = channels)
        val source = IptvSource(name = "Source", url = "https://example.com/source.m3u")
        var parentChannel by mutableStateOf(channels[14])
        var initialFocusPending by mutableStateOf(true)
        val groupFocus = FocusRequester()
        lateinit var focusManager: FocusManager
        val keyboardInput = object : InputModeManager {
            override val inputMode: InputMode get() = InputMode.Keyboard
            override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
        }
        val previousFocusOptimize = Configs.uiFocusOptimize
        val previousShowLogo = Configs.uiShowChannelLogo
        try {
            compose.runOnIdle {
                Configs.uiFocusOptimize = true
                Configs.uiShowChannelLogo = false
            }
            compose.setContent {
                val currentFocusManager = LocalFocusManager.current
                SideEffect { focusManager = currentFocusManager }
                CompositionLocalProvider(LocalInputModeManager provides keyboardInput) {
                    MaterialTheme {
                        Row(Modifier.size(440.dp, 360.dp)) {
                            Box(
                                Modifier.size(120.dp, 360.dp)
                                    .testTag("group")
                                    .focusRequester(groupFocus)
                                    .onFocusChanged {
                                        // Same parent update as focusFirstAvailableChannel for the playing group.
                                        if (it.isFocused) parentChannel = channels[0]
                                    }
                                    .focusable(),
                            )
                            ClassicChannelItemList(
                                modifier = Modifier.focusProperties { left = groupFocus },
                                channelGroupProvider = { group },
                                channelSourceProvider = { source },
                                channelListProvider = { channels },
                                initialChannelProvider = { parentChannel },
                                currentChannelProvider = { channels[0] },
                                onChannelFocused = { parentChannel = it },
                                shouldRequestInitialChannelFocusProvider = { initialFocusPending },
                                onInitialChannelFocusRequestConsumed = { initialFocusPending = false },
                            )
                        }
                    }
                }
            }
            compose.waitUntil { !initialFocusPending }
            val c15Focused = isFocused() and
                (hasText("Channel-14") or hasAnyDescendant(hasText("Channel-14")))
            compose.onNode(c15Focused).assertIsFocused()
            val anchorTop = compose.onNodeWithText("Channel-12", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top

            compose.runOnIdle { assertTrue(focusManager.moveFocus(FocusDirection.Left)) }
            compose.onNodeWithTag("group").assertIsFocused()
            compose.runOnIdle { assertEquals(channels[0], parentChannel) }
            assertEquals(anchorTop, compose.onNodeWithText("Channel-12", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 0.5f)
            // A second programmatic parent update while another column owns focus is consumed too.
            compose.runOnIdle { parentChannel = channels[4] }
            compose.onNodeWithTag("group").assertIsFocused()
            assertEquals(anchorTop, compose.onNodeWithText("Channel-12", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 0.5f)

            compose.runOnIdle { assertTrue(focusManager.moveFocus(FocusDirection.Right)) }
            compose.onNode(c15Focused).assertIsFocused()
            compose.waitUntil { parentChannel == channels[14] }
            assertEquals(anchorTop, compose.onNodeWithText("Channel-12", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 0.5f)
            compose.runOnIdle { assertTrue(focusManager.moveFocus(FocusDirection.Down)) }
            compose.waitUntil { parentChannel == channels[15] }
            compose.waitForIdle()
            assertEquals(anchorTop, compose.onNodeWithText("Channel-13", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 0.5f)
        } finally {
            compose.runOnIdle {
                Configs.uiFocusOptimize = previousFocusOptimize
                Configs.uiShowChannelLogo = previousShowLogo
            }
        }
    }

    @Test
    fun invalidFocusDoesNotRequestAnOutOfRangePosition() {
        val channels = ChannelList(List(4) { Channel(name = "Channel-$it", hash = it) })
        val group = ChannelGroup(name = "Group", channelList = channels)
        var focusedIndex by mutableIntStateOf(3)
        lateinit var observed: LazyListState
        compose.setContent {
            val state = rememberClassicChannelListState(null, group, channels, focusedIndex)
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val original = observed
        for (invalid in listOf(-1, channels.size)) {
            compose.runOnIdle { focusedIndex = invalid }
            compose.runOnIdle {
                assertSame(original, observed)
                assertEquals(1, observed.firstVisibleItemIndex)
            }
        }
    }

    @Test
    fun emptyDirectoryDoesNotPositionOnFocusUpdates() {
        val channels = ChannelList()
        val group = ChannelGroup(name = "Empty", channelList = channels)
        var focusedIndex by mutableIntStateOf(0)
        lateinit var observed: LazyListState
        compose.setContent {
            val state = rememberClassicChannelListState(null, group, channels, focusedIndex)
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val original = observed
        for (next in listOf(8, -1, 0)) {
            compose.runOnIdle { focusedIndex = next }
            compose.runOnIdle {
                assertSame(original, observed)
                assertEquals(0, observed.firstVisibleItemIndex)
            }
        }
    }

    @Test
    fun differentSourceOrDirectoryGetsOneNewInitialState() {
        val channels = ChannelList(List(12) { Channel(name = "Channel-$it", hash = it) })
        var group by mutableStateOf(ChannelGroup(name = "First", channelList = channels))
        var source by mutableStateOf(IptvSource(name = "A", url = "https://example.com/a.m3u"))
        lateinit var observed: LazyListState
        compose.setContent {
            val state = rememberClassicChannelListState(source, group, group.channelList, 5)
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val first = observed
        compose.runOnIdle { source = source.copy(name = "B", url = "https://example.com/b.m3u") }
        compose.runOnIdle {
            assertNotSame(first, observed)
            assertEquals(3, observed.firstVisibleItemIndex)
        }
        val second = observed
        compose.runOnIdle { group = group.copy(name = "Second") }
        compose.runOnIdle {
            assertNotSame(second, observed)
            assertEquals(3, observed.firstVisibleItemIndex)
        }
    }

    @Test
    fun replacingDirectoryContentReinitializesButEqualContentDoesNot() {
        var revision by mutableIntStateOf(0)
        var channels by mutableStateOf(ChannelList(List(10) { Channel(name = "Channel-$it", hash = it) }))
        val group = ChannelGroup(name = "Favorite")
        lateinit var observed: LazyListState
        compose.setContent {
            val current = revision
            val content = if (current == 0) channels else channels.copy(value = channels.value.toList())
            val state = rememberClassicChannelListState(null, group, content, 6)
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val first = observed
        compose.runOnIdle { revision = 1 }
        compose.runOnIdle { assertSame(first, observed) }
        compose.runOnIdle { channels = ChannelList(channels.drop(1)) }
        compose.runOnIdle {
            assertNotSame(first, observed)
            assertEquals(4, observed.firstVisibleItemIndex)
        }
    }

    @Test
    fun changingDebounceWaitReplacesOnlyItsOwnLifecycle() {
        var wait by mutableStateOf(60_000L)
        var delivered by mutableIntStateOf(0)
        lateinit var observed: DebounceState
        compose.setContent {
            val state = rememberDebounceState(wait = wait) { delivered++ }
            SideEffect { observed = state }
        }
        compose.waitForIdle()
        val first = observed
        compose.runOnIdle {
            first.send()
            wait = 0L
        }
        compose.waitUntil { delivered == 1 }
        compose.runOnIdle {
            assertNotSame(first, observed)
            // The old channel has no active observer after its effect is cancelled.
            first.send()
        }
        compose.runOnIdle { assertEquals(1, delivered) }
    }

    @Test
    fun debounceSurvivesRecompositionAndInvokesLatestCallback() {
        var callbackValue by mutableIntStateOf(0)
        var delivered by mutableIntStateOf(0)
        val values = mutableListOf<Int>()
        lateinit var observed: DebounceState
        compose.setContent {
            val value = callbackValue
            val state = rememberDebounceState(wait = 0L) {
                values += value
                delivered++
            }
            SideEffect { observed = state }
        }
        compose.waitUntil { delivered == 1 }
        val first = observed
        repeat(5) { index ->
            compose.runOnIdle { callbackValue = index + 1 }
            compose.runOnIdle {
                assertSame(first, observed)
                assertEquals(1, delivered)
            }
        }
        compose.runOnIdle { observed.send() }
        compose.waitUntil { delivered == 2 }
        compose.runOnIdle { assertEquals(listOf(0, 5), values) }
    }
}
