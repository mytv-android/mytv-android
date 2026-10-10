package com.github.mytv.android.ui.screensold.classicchannel.components

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.DenseListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.android.ui.material.rememberDebounceState
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.max

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ClassicChannelItemList(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraExtraLarge,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    channelListProvider: () -> ChannelList = { ChannelList() },
    initialChannelProvider: () -> Channel = { Channel() },
    currentChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    onChannelFocused: (Channel) -> Unit = { },
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    inFavoriteModeProvider: () -> Boolean = { false },
    shouldRequestInitialChannelFocusProvider: () -> Boolean = { true },
    onInitialChannelFocusRequestConsumed: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val channelGroup = channelGroupProvider()
    val channelList = channelListProvider()
    val initialChannel = initialChannelProvider()
    val resolvedInitialChannel = remember(channelList, initialChannel) {
        channelList.firstOrNull { it.name == initialChannel.name }
            ?: channelList.firstOrNull()
            ?: Channel()
    }
    val resolvedInitialChannelIndex = channelList.indexOfFirst { it.name == resolvedInitialChannel.name }
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val itemFocusRequesterList =
        remember(channelList) { List(channelList.size) { FocusRequester() } }
    
    var focusedChannel by remember(channelList) {
        mutableStateOf(
            resolvedInitialChannel
        )
    }
    val onChannelFocusedDebounce = rememberDebounceState(wait = 100L) {
        onChannelFocused(focusedChannel)
    }

    val listState = remember(channelGroup, resolvedInitialChannel) {
        LazyListState(
            max(0, resolvedInitialChannelIndex - 2)
        )
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ ->
                onUserAction()
                onChannelFocusedDebounce.send()
            }
    }

    val coroutineScope = rememberCoroutineScope()
    val firstFocusRequester = remember(itemFocusRequesterList) { itemFocusRequesterList.firstOrNull() ?: FocusRequester.Default }
    val lastFocusRequester = remember(itemFocusRequesterList) { itemFocusRequesterList.lastOrNull() ?: FocusRequester.Default }
    val baseFlingBehavior = ScrollableDefaults.flingBehavior()
    val flingBehavior = remember {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                return if (initialVelocity.isFinite()) {
                    baseFlingBehavior.run { 
                        this@performFling.performFling(initialVelocity * 0.5f) 
                    }
                } else {
                    0f
                }
            }
        }
    }
    fun scrollToFirst() {
        coroutineScope.launch {
            listState.scrollToItem(0)
            firstFocusRequester.tryRequestFocus()
        }
    }
    fun scrollToLast() {
        coroutineScope.launch {
            listState.scrollToItem(channelList.lastIndex)
            lastFocusRequester.tryRequestFocus()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(280.dp)
            .ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer {
                    val index = channelList.indexOfFirst { it.name == focusedChannel.name }
                        .takeIf { it >= 0 } ?: 0
                    itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
                },
            ),
        state = listState,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { _ ->
        itemsIndexed(
            items = channelList,
            key = { _, channel -> channel.hash },
            contentType = { _, _ -> "channel" },
        ) { index, channel ->
            val initialFocused = index == resolvedInitialChannelIndex
            val recentEpgProgrammeProvider by rememberUpdatedState(
                newValue = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) }
            )

            ClassicChannelItem(
                modifier = Modifier
                    .ifElse(
                        index == 0,
                        Modifier
                            .handleKeyEvents(onUp = { scrollToLast() })
                    )
                    .ifElse(
                        index == channelList.lastIndex,
                        Modifier
                            .handleKeyEvents(onDown = { scrollToFirst() })
                    ),
                shape = shape,
                channelProvider = { channel },
                onChannelSelected = { onChannelSelected(channel) },
                onChannelFavoriteToggle = {
                    if (inFavoriteModeProvider()) {
                        if (channelList.size == 1) {
                            focusManager.moveFocus(FocusDirection.Left)
                        } else if (channelList.first().equals(channel)) {
                            focusManager.moveFocus(FocusDirection.Down)
                        } else if (channelList.last().equals(channel)) {
                            focusManager.moveFocus(FocusDirection.Up)
                        } else {
                            focusManager.moveFocus(FocusDirection.Down)
                        }
                    }
                    onChannelFavoriteToggle(channel)
                },
                onChannelFocused = {
                    focusedChannel = channel
                    onChannelFocusedDebounce.send()
                },
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                focusRequesterProvider = { itemFocusRequesterList[index] },
                initialFocusedProvider = { initialFocused },
                shouldRequestInitialFocusProvider = {
                    shouldRequestInitialChannelFocusProvider()
                },
                onInitialFocusRequested = onInitialChannelFocusRequestConsumed,
                isSelectedProvider = { channel.name == currentChannelProvider().name },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClassicChannelItem(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraExtraLarge,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    onChannelFocused: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    focusRequesterProvider: () -> FocusRequester = { FocusRequester() },
    initialFocusedProvider: () -> Boolean = { false },
    shouldRequestInitialFocusProvider: () -> Boolean = { true },
    onInitialFocusRequested: () -> Unit = {},
    isSelectedProvider: () -> Boolean = { false },
) {
    val channel = channelProvider()
    val isSelected = isSelectedProvider()
    val showEpgProgrammeProgress = showEpgProgrammeProgressProvider()
    val focusRequester = focusRequesterProvider()
    val interactionSource = remember { MutableInteractionSource() }
    var isFocused by remember { mutableStateOf(false) }
    val recentEpgProgramme = rememberEpgProgrammeRecent(
        provider = recentEpgProgrammeProvider,
        enabled = true,
    )
    val showFullItem = isFocused || isSelected
    val progress = recentEpgProgramme?.now?.progress() ?: 0f
    val colorScheme = MaterialTheme.colorScheme
    val backgroundColor = remember(isFocused, isSelected, colorScheme) {
        if (isFocused) colorScheme.primary.copy(alpha = 0.6f)
        else if (isSelected) colorScheme.secondary.copy(alpha = 0.6f)
        else Color.Transparent
    }
    val indicatorColor = remember(isFocused, isSelected, colorScheme) {
        if (isFocused) colorScheme.primary.copy(alpha = 0.9f)
        else if (isSelected) colorScheme.secondary.copy(alpha = 0.9f)
        else colorScheme.surfaceContainerHighest.copy(alpha = 0.9f)
    }
    val widthFraction = if (showEpgProgrammeProgress) progress else 0f

    val initialFocused = initialFocusedProvider()
    val shouldRequestInitialFocus = shouldRequestInitialFocusProvider()
    LaunchedEffect(initialFocused, shouldRequestInitialFocus) {
        if (initialFocused && shouldRequestInitialFocus) {
            focusRequester.tryRequestFocus()
            onInitialFocusRequested()
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val showChannelNo = Configs.uiClassicShowChannelNo
        Box(modifier = Modifier.width(if (showChannelNo) 120.dp else 60.dp).fillMaxHeight()) {
            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleLarge) {
                if (showChannelNo) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.35f),
                                shape = MaterialTheme.shapes.large,
                            )
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .background(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                    shape = MaterialTheme.shapes.extraLarge,
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                channel.no,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        ChannelsChannelItemLogo(
                            modifier = Modifier.weight(1f).fillMaxHeight().aspectRatio(16 / 9f),
                            channelProvider = { channel },
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                                    shape = MaterialTheme.shapes.large
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    channel.name.take(1),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onTertiary,
                                )
                            }
                        }
                    }
                } else {
                    ChannelsChannelItemLogo(
                        modifier = Modifier.align(Alignment.Center),
                        channelProvider = { channel },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                                shape = MaterialTheme.shapes.large
                            )
                        ) {
                            Text(
                                channel.no,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.align(Alignment.Center).padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = modifier.clip(shape)) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(backgroundColor)
            )
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(widthFraction)
                        .fillMaxHeight()
                        .background(indicatorColor)
                )
            }
            DenseListItem(
                modifier = Modifier
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        isFocused = it.isFocused
                        if (it.isFocused) onChannelFocused()
                    }
                    .handleKeyEvents(
                        onSelect = onChannelSelected,
                        onLongSelect = onChannelFavoriteToggle
                    ),
                color = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                selectedContainerColor = Color.Transparent,
                contentColor = colorScheme.onSurface,
                focusedContentColor = colorScheme.onPrimary,
                selectedContentColor = colorScheme.onSecondary,
                selected = isSelectedProvider(),
                headlineContent = {
                    Text(
                        channel.name,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
                    )
                },
                supportingContent = {
                    Text(
                        text = recentEpgProgramme?.now?.title ?: "",
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
                    )
                },
                interactionSource = interactionSource,
                isFocused = isFocused,
            )
            // if (showEpgProgrammeProgress) {
            //     recentEpgProgramme?.now?.let { nnNowEpgProgramme ->
            //         ProgressBar(
            //             progress = nnNowEpgProgramme.progress(),
            //             modifier = modifier.align(Alignment.BottomStart).height(5.dp),
            //             colors = ProgressBarColors(
            //                 barColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
            //                 progressColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            //             ),
            //             amplitude = { 0f },
            //         )
            //     }
            // }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ClassicChannelItemListPreview() {
    MyTvTheme {
        Row {
            ClassicChannelItemList(
                channelListProvider = { ChannelList.EXAMPLE },
                initialChannelProvider = { ChannelList.EXAMPLE.first() },
                epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
                showEpgProgrammeProgressProvider = { true },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ClassicChannelItemListWithChannelLogoPreview() {
    MyTvTheme {
        Row {
            ClassicChannelItemList(
                channelListProvider = { ChannelList.EXAMPLE },
                initialChannelProvider = { ChannelList.EXAMPLE.first() },
                epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
                showEpgProgrammeProgressProvider = { true },
            )
        }
    }
}
