package com.github.mytv.android.ui.screen.channels.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.dpadSpeedLimit
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.LocalListScrolling
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChannelsChannelGrid(
    modifier: Modifier = Modifier,
    channelListProvider: () -> ChannelList = { ChannelList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    inFavoriteMode: Boolean = false,
    updateTopBarVisibility: (Boolean) -> Unit = {},
    currentPlayingChannelProvider: () -> Channel? = { null },
    favoriteChannelNameListProvider: () -> List<String> = { emptyList() },
    // 不为空时长按卡片改走这里（收藏页弹出操作），不再切换收藏
    onChannelLongSelected: ((Channel) -> Unit)? = null,
    // 不为空时只在它变化时回到顶部（收藏页传分组），列表内容变了（排序）不跳回顶部
    scrollResetKey: Any? = null,
    gridState: LazyGridState = rememberLazyGridState(),
    // 每张卡片额外挂的 FocusRequester（收藏页按台名把焦点交给指定卡片）
    itemFocusRequesterProvider: ((Channel) -> FocusRequester)? = null,
    heldChannelNameProvider: () -> String? = { null },
    staleChannelNamesProvider: () -> Set<String> = { emptySet() },
    // 频道页频道融合：每张卡片的附加显示（置灰、第二行、「融合」角标、失效、正在播放）
    cardDecorProvider: ((Channel) -> ChannelsCardDecor?)? = null,
) {
    val channelList = channelListProvider()

    val coroutineScope = rememberCoroutineScope()
    val childPadding = rememberChildPadding()
    val focusManager = LocalFocusManager.current

    val firstItemFocusRequester = remember { FocusRequester() }
    var isFirstItemFocused by remember { mutableStateOf(false) }
    var hasGridFocus by remember { mutableStateOf(false) }

    LaunchedEffect(scrollResetKey ?: channelList) {
        gridState.scrollToItem(0)
    }

    val shouldShowTopBar by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset < 10
        }
    }
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    LaunchedEffect(shouldShowTopBar) {
        updateTopBarVisibility(shouldShowTopBar)
    }

    // 把"是否在滚动"以闭包形式提供给子树。AsyncImage 的 LaunchedEffect 用 snapshotFlow
    // 观察这个闭包返回值，列表停下来再开始加载图片。lambda 通过 remember(gridState)
    // 缓存，保持稳定引用，避免无谓的 CompositionLocal 重置。
    val isScrollingProvider = remember(gridState) { { gridState.isScrollInProgress } }

    CompositionLocalProvider(LocalListScrolling provides isScrollingProvider) {
        LazyVerticalGrid(
        modifier = modifier
            .onFocusChanged { hasGridFocus = it.hasFocus }
            .dpadSpeedLimit()
            .backHandler(condition = { hasGridFocus }) {
                if (!isFirstItemFocused) {
                    coroutineScope.launch {
                        gridState.scrollToItem(0)
                        firstItemFocusRequester.tryRequestFocus()
                    }
                } else {
                    focusManager.moveFocus(FocusDirection.Up)
                }
            }
            .ifElse(
                Configs.uiFocusOptimize && channelList.isNotEmpty(),
                Modifier.saveFocusRestorer { firstItemFocusRequester }
            ),
        state = gridState,
        columns = GridCells.Fixed(5),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = childPadding.copy(top = 10.dp).paddingValues,
    ) {
        itemsIndexed(
            items = channelList,
            // key 只用 channel.hash：之前 hash * 31 + index 在列表重排或筛选时会让相同 channel 的 key 变化，
            // 导致 LazyGrid 复用错误、item 重建、焦点丢失、图片重新加载。
            key = { _, channel -> channel.hash },
            // 显式 contentType 让 LazyGrid 知道所有 item 同类型，可在测量缓存中复用 slot，
            // 首次进入时一次性测量大量 item 的开销显著降低。
            contentType = { _, _ -> "channel" },
        ) { index, channel ->
            val recentEpgProgrammeProvider by rememberUpdatedState(
                newValue = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) }
            )
            val decor = cardDecorProvider?.invoke(channel)
            ChannelsChannelItem(
                modifier = Modifier
                    .ifElse(
                        index == 0,
                        Modifier
                            .focusRequester(firstItemFocusRequester)
                            .onFocusChanged { isFirstItemFocused = it.isFocused },
                    )
                    .then(itemFocusRequesterProvider?.let { Modifier.focusRequester(it(channel)) } ?: Modifier)
                    .then(if (Configs.uiListAnimation) Modifier.animateItem() else Modifier),
                channelProvider = { channel },
                onChannelSelected = { onChannelSelected(channel) },
                onChannelFavoriteToggle = {
                    if (onChannelLongSelected != null) {
                        // 收藏页长按弹出操作：不取消收藏，也就不用先挪焦点
                        onChannelLongSelected(channel)
                    } else {
                        if (inFavoriteMode) {
                            if (index % 5 == 0 && index == channelList.size - 1)
                                focusManager.moveFocus(FocusDirection.Up)
                        }

                        onChannelFavoriteToggle(channel)
                    }
                },
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                isCurrentPlaying = currentPlayingChannelProvider()?.name == channel.name || decor?.playing == true,
                isFavorite = channel.name in favoriteChannelNameListProvider(),
                isStale = channel.name in staleChannelNamesProvider() || decor?.stale == true,
                isHeld = channel.name == heldChannelNameProvider(),
                subtitle = decor?.subtitle,
                isDisabled = decor?.disabled == true,
                isFusion = decor?.fusionTag == true,
            )
        }
    }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelsChannelGridPreview() {
    MyTvTheme {
        AppScreen {
            ChannelsChannelGrid(
                modifier = Modifier.padding(vertical = 20.dp),
                channelListProvider = { ChannelList.EXAMPLE },
                epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
            )
        }
        PreviewWithLayoutGrids { }
    }
}
