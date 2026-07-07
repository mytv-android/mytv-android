package top.yogiczy.mytv.tv.ui.screen.channels.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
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
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.ui.utils.dpadSpeedLimit
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.LocalListScrolling
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer
import top.yogiczy.mytv.tv.ui.utils.tryRequestFocus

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
) {
    val channelList = channelListProvider()

    val coroutineScope = rememberCoroutineScope()
    val childPadding = rememberChildPadding()
    val focusManager = LocalFocusManager.current

    val gridState = rememberLazyGridState()
    val firstItemFocusRequester = remember { FocusRequester() }
    var isFirstItemFocused by remember { mutableStateOf(false) }

    LaunchedEffect(channelList) {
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
            .dpadSpeedLimit()
            .backHandler {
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
            ChannelsChannelItem(
                modifier = Modifier
                    .ifElse(
                        index == 0,
                        Modifier
                            .focusRequester(firstItemFocusRequester)
                            .onFocusChanged { isFirstItemFocused = it.isFocused },
                    )
                    .then(if (Configs.uiListAnimation) Modifier.animateItem() else Modifier),
                channelProvider = { channel },
                onChannelSelected = { onChannelSelected(channel) },
                onChannelFavoriteToggle = {
                    if (inFavoriteMode) {
                        if (index % 5 == 0 && index == channelList.size - 1)
                            focusManager.moveFocus(FocusDirection.Up)
                    }

                    onChannelFavoriteToggle(channel)
                },
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                isCurrentPlaying = currentPlayingChannelProvider()?.name == channel.name,
                isFavorite = channel.name in favoriteChannelNameListProvider(),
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
