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
    fun liveFocusChangesDoNotReplaceScrollState() {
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
        repeat(20) { next ->
            compose.runOnIdle { focusedIndex = next }
            compose.runOnIdle {
                assertSame(original, observed)
                assertEquals(2, observed.firstVisibleItemIndex)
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
