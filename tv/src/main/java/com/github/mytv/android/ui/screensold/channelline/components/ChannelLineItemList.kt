package com.github.mytv.android.ui.screensold.channelline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.android.ui.material.LazyColumn
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.max

@Composable
fun ChannelLineItemList(
    modifier: Modifier = Modifier,
    lineListProvider: () -> ChannelLineList = { ChannelLineList() },
    currentLineProvider: () -> ChannelLine = { ChannelLine() },
    onSelected: (ChannelLine) -> Unit = {},
    onLineLongPressed: (ChannelLine) -> Unit = {},
    onUserAction: () -> Unit = {},
    blockedReasonProvider: (ChannelLine) -> String? = { null },
) {
    val lineList = lineListProvider()

    val listState = rememberLazyListState(max(0, lineList.indexOf(currentLineProvider()) - 2))
    val coroutineScope = rememberCoroutineScope()
    val firstFocusRequester = remember { FocusRequester() }
    val lastFocusRequester = remember { FocusRequester() }

    fun scrollToFirst() {
        coroutineScope.launch {
            listState.scrollToItem(0)
            firstFocusRequester.tryRequestFocus()
        }
    }

    fun scrollToLast() {
        coroutineScope.launch {
            listState.scrollToItem(lineList.lastIndex)
            lastFocusRequester.tryRequestFocus()
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    LazyColumn(
        modifier = modifier.scrollFadingEdges(listState),
        state = listState,
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { _ ->
        itemsIndexed(lineList) { index, line ->
            ChannelLineItem(
                modifier = Modifier
                    .ifElse(
                        index == 0,
                        Modifier
                            .focusRequester(firstFocusRequester)
                            .handleKeyEvents(onUp = { scrollToLast() })
                    )
                    .ifElse(
                        index == lineList.lastIndex,
                        Modifier
                            .focusRequester(lastFocusRequester)
                            .handleKeyEvents(onDown = { scrollToFirst() })
                    ),
                lineProvider = { line },
                lineIdxProvider = { index },
                isSelectedProvider = { line == currentLineProvider() },
                onSelected = { onSelected(line) },
                onLongSelected = {
                    onUserAction()
                    onLineLongPressed(line)
                },
                blockedReason = blockedReasonProvider(line),
            )
        }
    }
}

@Preview
@Composable
private fun ChannelLineItemListPreview() {
    MyTvTheme {
        ChannelLineItemList(
            lineListProvider = { Channel.EXAMPLE.lineList },
            currentLineProvider = { Channel.EXAMPLE.lineList.first() },
        )
    }
}