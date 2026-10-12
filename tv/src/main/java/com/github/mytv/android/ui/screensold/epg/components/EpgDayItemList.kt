package com.github.mytv.android.ui.screensold.epg.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.max

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EpgDayItemList(
    modifier: Modifier = Modifier,
    dayListProvider: () -> ImmutableList<String> = { persistentListOf() },
    currentDayProvider: () -> String = { "" },
    onDaySelected: (String) -> Unit = {},
    onDayConfirmed: (String) -> Unit = onDaySelected,
    shouldRequestInitialFocusProvider: () -> Boolean = { false },
    onInitialFocusRequested: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val dayList = dayListProvider()
    val currentDay = currentDayProvider()
    val shouldRequestInitialFocus = shouldRequestInitialFocusProvider()

    val itemFocusRequesterList = remember(dayList.size) { List(dayList.size) { FocusRequester() } }
    val listState = rememberLazyListState(max(0, dayList.indexOf(currentDay) - 2))

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    LaunchedEffect(shouldRequestInitialFocus, currentDay, dayList, itemFocusRequesterList) {
        if (shouldRequestInitialFocus && dayList.isNotEmpty()) {
            val targetIndex = dayList.indexOf(currentDay).takeIf { it >= 0 } ?: 0
            listState.scrollToItem(targetIndex)
            // 聚焦失败（目标项尚未被列表布局出来时）不消费请求，待后续重组重试，避免焦点无人接管。
            if (itemFocusRequesterList.getOrElse(targetIndex) { FocusRequester.Default }
                    .tryRequestFocus()
            ) {
                onInitialFocusRequested()
            }
        }
    }

    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyColumn(
            modifier = modifier.ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer { itemFocusRequesterList.getOrElse(dayList.indexOf(currentDay)) { FocusRequester.Default } },
            ).scrollFadingEdges(listState),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(dayList, key = { _, day -> day }) { index, day ->
                EpgDayItem(
                    modifier = Modifier.focusRequester(itemFocusRequesterList[index]),
                    dayProvider = { day },
                    isSelectedProvider = { day == currentDay },
                    onDaySelected = { onDaySelected(day) },
                    onDayConfirmed = { onDayConfirmed(day) },
                )
            }
        }
    }
}

@Preview
@Composable
private fun EpgDayItemListPreview() {
    MyTvTheme {
        EpgDayItemList(
            modifier = Modifier.padding(20.dp),
            dayListProvider = {
                persistentListOf(
                    "周一 01-01",
                    "周二 02-02",
                    "周三 03-03",
                    "周四 04-04",
                    "周五 05-05",
                )
            },
            currentDayProvider = { "周二 02-02" },
        )
    }
}
