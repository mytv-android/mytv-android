package top.yogiczy.mytv.tv.ui.screensold.epg.components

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
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer
import top.yogiczy.mytv.tv.ui.utils.tryRequestFocus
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
    onInitialFocusRequested: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val epgProgrammeList = epgProgrammeListProvider()
    val currentPlayback = currentPlaybackProvider()
    val shouldRequestInitialFocus = shouldRequestInitialFocusProvider()

    val initialFocusIndex = remember(epgProgrammeList, currentPlayback) {
        val playbackIndex = if (currentPlayback != null) epgProgrammeList.indexOf(currentPlayback) else -1
        if (playbackIndex != -1) playbackIndex else max(0, epgProgrammeList.indexOfFirst { it.isLive() })
    }

    val itemFocusRequesterList = remember(epgProgrammeList.size) {
        List(epgProgrammeList.size) { FocusRequester() }
    }

    val listState = LazyListState(max(0, initialFocusIndex - 2))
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
    LaunchedEffect(hasFocus, initialFocusIndex) {
        if (hasFocus) {
            itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                .tryRequestFocus()
        }
    }

    LaunchedEffect(shouldRequestInitialFocus, initialFocusIndex, epgProgrammeList, itemFocusRequesterList) {
        if (shouldRequestInitialFocus && initialFocusIndex in epgProgrammeList.indices) {
            listState.scrollToItem(initialFocusIndex)
            itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                .tryRequestFocus()
            onInitialFocusRequested()
        }
    }

    LazyColumn(
        modifier = modifier
            .onFocusChanged { hasFocus = it.hasFocus }
            .ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer {
                    itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                },
            ),
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                hasReservedProvider = { epgProgrammeReserveListProvider().firstOrNull { it.programme == programme.title } != null },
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

@Preview
@Composable
private fun EpgProgrammeItemListPreview() {
    MyTvTheme {
        EpgProgrammeItemList(
            epgProgrammeListProvider = { EpgProgrammeList(Epg.example(Channel.EXAMPLE).programmeList) }
        )
    }
}
