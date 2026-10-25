package com.github.mytv.android.ui.screensold.epg.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.max

@Composable
fun EpgProgrammeItemList(
    modifier: Modifier = Modifier,
    epgProgrammeListProvider: () -> EpgProgrammeList = { EpgProgrammeList() },
    epgProgrammeReserveListProvider: () -> EpgProgrammeReserveList = { EpgProgrammeReserveList() },
    supportPlaybackProvider: () -> Boolean = { false },
    currentPlaybackProvider: () -> EpgProgramme? = { null },
    onPlayback: (EpgProgramme) -> Unit = {},
    onReserve: (EpgProgramme) -> Unit = {},
    onLive: () -> Unit = {},
    shouldRequestInitialFocusProvider: () -> Boolean = { false },
    // 列表获得焦点时重定向到初始（当前播放/直播）节目；独立节目单页依赖它保持首焦语义。
    // 经典选台面板由外部在展开动画结束后显式请求，保持 false 避免与交接竞争。
    shouldRefocusOnListFocusProvider: () -> Boolean = { false },
    onInitialFocusRequested: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val epgProgrammeList = epgProgrammeListProvider()
    val currentPlayback = currentPlaybackProvider()
    val reservations = epgProgrammeReserveListProvider()
    val reservedTitles = remember(reservations) { reservations.mapTo(mutableSetOf()) { it.programme } }
    val shouldRequestInitialFocus = shouldRequestInitialFocusProvider()
    val shouldRefocusOnListFocus = shouldRefocusOnListFocusProvider()

    val initialFocusIndex = remember(epgProgrammeList, currentPlayback) {
        val playbackIndex = if (currentPlayback != null) epgProgrammeList.indexOf(currentPlayback) else -1
        if (playbackIndex != -1) playbackIndex else max(0, epgProgrammeList.indexOfFirst { it.isLive() })
    }

    val itemFocusRequesterList = remember(epgProgrammeList.size) {
        List(epgProgrammeList.size) { FocusRequester() }
    }

    // LazyListState 必须在重组之间保留；否则每次重组（含 hasFocus 变化）都会重置滚动位置。
    val listState = remember(epgProgrammeList) {
        LazyListState(max(0, initialFocusIndex - 2))
    }
    val scope = rememberCoroutineScope()

    fun requestProgrammeFocus(targetIndex: Int) {
        if (epgProgrammeList.size <= 1 || targetIndex !in epgProgrammeList.indices) return

        scope.launch {
            onUserAction()
            listState.scrollToItem(targetIndex)
            itemFocusRequesterList.getOrElse(targetIndex) { FocusRequester.Default }
                .tryRequestFocus()
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(hasFocus, initialFocusIndex, shouldRefocusOnListFocus) {
        if (hasFocus && shouldRefocusOnListFocus) {
            itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                .tryRequestFocus()
        }
    }

    LaunchedEffect(shouldRequestInitialFocus, initialFocusIndex, epgProgrammeList, itemFocusRequesterList) {
        if (shouldRequestInitialFocus && initialFocusIndex in epgProgrammeList.indices) {
            listState.scrollToItem(initialFocusIndex)
            // 聚焦失败（目标项尚未被列表布局出来时）不消费请求，待后续重组重试，避免焦点无人接管。
            if (itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                    .tryRequestFocus()
            ) {
                onInitialFocusRequested()
            }
        }
    }

    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyColumn(
            modifier = modifier
                .onFocusChanged { hasFocus = it.hasFocus }
                .ifElse(
                    Configs.uiFocusOptimize,
                    Modifier.saveFocusRestorer {
                        itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                    },
                )
                .scrollFadingEdges(listState),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(
                epgProgrammeList,
                key = { index, programme -> programme.hashCode() * 31 + index},
            ) { index, programme ->
                EpgProgrammeItem(
                    modifier = Modifier.focusRequester(
                        itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
                    ),
                    epgProgrammeProvider = { programme },
                    supportPlaybackProvider = supportPlaybackProvider,
                    isPlaybackProvider = { currentPlayback == programme },
                    hasReservedProvider = { programme.title in reservedTitles },
                    onPlayback = { onPlayback(programme) },
                    onReserve = { onReserve(programme) },
                    onLive = onLive,
                    onMoveUp = if (epgProgrammeList.size > 1 && index == 0) {
                        { requestProgrammeFocus(epgProgrammeList.lastIndex) }
                    } else null,
                    onMoveDown = if (epgProgrammeList.size > 1 && index == epgProgrammeList.lastIndex) {
                        { requestProgrammeFocus(0) }
                    } else null,
                    isSelected = index == initialFocusIndex,
                )
            }
        }
    }
}

@Preview
@Composable
private fun EpgProgrammeItemListPreview() {
    MyTvTheme {
        EpgProgrammeItemList(
            epgProgrammeListProvider = { EpgProgrammeList(Epg.example(Channel.EXAMPLE).programmeList) }
        )
    }
}
