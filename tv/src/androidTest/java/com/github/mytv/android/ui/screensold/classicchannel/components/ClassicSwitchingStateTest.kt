package com.github.mytv.android.ui.screensold.classicchannel.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.mytv.android.ui.material.DebounceState
import com.github.mytv.android.ui.material.rememberDebounceState
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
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
