package com.github.mytv.android.ui.screen.search.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItem
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchResult(
    modifier: Modifier = Modifier,
    keywordProvider: () -> String = { "" },
    channelListProvider: () -> ChannelList = { ChannelList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
) {
    val channelList = channelListProvider()
    val keyword = keywordProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    val childPadding = rememberChildPadding()
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv

    if (channelList.isEmpty()) {
        // Empty/no-result state: calm, with next-step guidance
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                color = dynamicCinema.pageCard,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = dynamicCinema.shapes.hero,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 40.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (keyword.isEmpty()) {
                        Text(
                            text = stringResource(R.string.ui_dashboard_module_search),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.ui_search_keyword_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.ui_search_no_result),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.ui_search_no_result_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    } else {
        val gridState = rememberLazyGridState()
        val firstItemFocusRequester = remember { FocusRequester() }
        var isFirstItemFocused by remember { mutableStateOf(false) }
        var hasGridFocus by remember { mutableStateOf(false) }

        LazyVerticalGrid(
            modifier = modifier
                .onFocusChanged { hasGridFocus = it.hasFocus }
                .backHandler(condition = { hasGridFocus }) {
                    if (!isFirstItemFocused) {
                        coroutineScope.launch {
                            gridState.scrollToItem(0)
                            firstItemFocusRequester.tryRequestFocus()
                        }
                    } else {
                        focusManager.moveFocus(FocusDirection.Left)
                    }
                },
            state = gridState,
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(
                top = 20.dp,
                end = childPadding.end,
                bottom = childPadding.bottom,
            ),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(items = channelList, key = { _, channel -> channel.hash }, contentType = { _, _ -> "channel" }) { index, channel ->
                val recentEpgProgrammeProvider by rememberUpdatedState(
                    newValue = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) }
                )
                ChannelsChannelItem(
                    modifier = Modifier
                        .ifElse(
                            index == 0,
                            Modifier
                                .focusRequester(firstItemFocusRequester)
                                .onFocusChanged { isFirstItemFocused = it.isFocused }
                                .ifElse(
                                    Configs.uiFocusOptimize,
                                    Modifier.saveFocusRestorer { firstItemFocusRequester },
                                ),
                        ),
                    channelProvider = { channel },
                    onChannelSelected = { onChannelSelected(channel) },
                    onChannelFavoriteToggle = { onChannelFavoriteToggle(channel) },
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SearchResultPreview() {
    MyTvTheme {
        SearchResult(
            modifier = Modifier.padding(vertical = 20.dp),
            channelListProvider = { ChannelList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
        )
    }
}