package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.CarouselDefaults
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.tv.ui.material.LazyRow
import top.yogiczy.mytv.tv.ui.material.itemsFirstFocused
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItem
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelImmersiveItem
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardFavoriteList(
    modifier: Modifier = Modifier,
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelUnFavorite: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    autoSwitchIntervalMillis: Long = 4000L,
) {
    val channelFavoriteList = channelFavoriteListProvider()

    val childPadding = rememberChildPadding()
    val epgSourceFollowIptv = settingsVM.epgSourceFollowIptv

    val state = rememberCarouselState { channelFavoriteList.count()}
    val focusRequesterList = remember(channelFavoriteList) { List(channelFavoriteList.size) { FocusRequester() } }
    val animationScope = rememberCoroutineScope()
    var currentItem by remember { mutableStateOf(0) }
    var direction by remember { mutableStateOf(1) } // -1 left, 1 right

    LaunchedEffect(channelFavoriteList) {
        while (isActive) {
            val count = channelFavoriteList.count()
            if (count <= 1) {
                delay(autoSwitchIntervalMillis)
                continue
            }
            if (state.isScrollInProgress) {
                delay(autoSwitchIntervalMillis)
                continue
            }
            direction = if (currentItem >= count - 1) -1 else if (currentItem <= 0) 1 else direction
            currentItem = currentItem + direction
            state.animateScrollToItem(currentItem)
            delay(autoSwitchIntervalMillis)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_favorites),
            style = MaterialTheme.typography.titleLarge,
            // modifier = Modifier.padding(horizontal = childPadding.start),
        )

        // LazyRow(
        //     modifier = modifier,
        //     horizontalArrangement = Arrangement.spacedBy(20.dp),
        //     contentPadding = PaddingValues(start = childPadding.start, end = childPadding.end),
        // ) { runtime ->
        //     itemsFirstFocused(channelFavoriteList, runtime) { itemModifier, channelFavorite ->
        //         val channel = channelFavorite.channel.copy(index = -1)

        //         ChannelsChannelItem(
        //             modifier = itemModifier,
        //             channelProvider = { channel },
        //             onChannelSelected = { onChannelSelected(channel) },
        //             onChannelFavoriteToggle = { onChannelUnFavorite(channel) },
        //             recentEpgProgrammeProvider = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) },
        //         )
        //     }
        // }
        HorizontalCenteredHeroCarousel(
            state = state,
            modifier = modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(top = 16.dp, bottom = 16.dp),
            maxItemWidth = 5f.gridColumns(),
            flingBehavior = CarouselDefaults.multiBrowseFlingBehavior(state = state),
            itemSpacing = 16.dp,
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) { i ->
            val channel = channelFavoriteList[i].channel.copy(index = -1)
            ChannelsChannelImmersiveItem(
                modifier = Modifier
                    .focusRequester(focusRequesterList.getOrElse(i) { FocusRequester.Default })
                    .handleKeyEvents(onLeft = {
                        val nextItem = if(i - 1 < 0) channelFavoriteList.count() - 1 else i - 1
                        animationScope.launch {
                            state.animateScrollToItem(nextItem)
                        }
                        focusRequesterList.getOrElse(nextItem) { null }?.requestFocus()
                        currentItem = nextItem
                    }, onRight = {
                        val nextItem = if(i + 1 >= channelFavoriteList.count()) 0 else i + 1
                        animationScope.launch {
                            state.animateScrollToItem(nextItem)
                        }
                        focusRequesterList.getOrElse(nextItem) { null }?.requestFocus()
                        currentItem = nextItem
                    }),
                channelProvider = { channel },
                onChannelFocused = {
                    animationScope.launch {
                        state.animateScrollToItem(i)
                        currentItem = i
                    }
                },
                onChannelSelected = { onChannelSelected(channel) },
                onChannelFavoriteToggle = { onChannelUnFavorite(channel) },
                recentEpgProgrammeProvider = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardFavoriteListPreview() {
    MyTvTheme {
        AppScreen {
            DashboardFavoriteList(
                modifier = Modifier.padding(vertical = 20.dp),
                channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
                epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
            )
        }
        PreviewWithLayoutGrids { }
    }
}