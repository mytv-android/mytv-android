package top.yogiczy.mytv.tv.ui.screensold.classicchannel.components

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import top.yogiczy.mytv.tv.ui.material.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.DenseListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import top.yogiczy.mytv.tv.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer
import top.yogiczy.mytv.tv.ui.utils.tryRequestFocus
import kotlin.math.max

private val ENCRYPTED_GROUP_REGEX = Regex(".*_\\d+$")

@Composable
fun ClassicChannelGroupItemList(
    modifier: Modifier = Modifier,
    channelSourceProvider: () -> IptvSource = { IptvSource() },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    initialChannelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    onChannelGroupFocused: (ChannelGroup) -> Unit = {},
    onChannelGroupSelected: (ChannelGroup) -> Unit = {},
    requestedFocusIndexProvider: () -> Int? = { null },
    onFocusRequestConsumed: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val channelGroupList = channelGroupListProvider()
    val channelSource = channelSourceProvider()
    val initialChannelGroup = initialChannelGroupProvider()
    val itemFocusRequesterList = remember(channelGroupList) { List(channelGroupList.size) { FocusRequester() } }
    var focusedChannelGroup by remember(channelSource) {
        mutableStateOf(
            initialChannelGroup
        )
    }
    val requestedFocusIndex = requestedFocusIndexProvider()

    val listState = rememberLazyListState(max(0, channelGroupList.indexOf(initialChannelGroup) - 2))

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ ->
                onUserAction()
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
                        this@performFling.performFling(initialVelocity * 0.7f) 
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
            listState.scrollToItem(channelGroupList.lastIndex)
            lastFocusRequester.tryRequestFocus()
        }
    }

    LaunchedEffect(requestedFocusIndex, channelGroupList, itemFocusRequesterList) {
        if (requestedFocusIndex != null && channelGroupList.isNotEmpty()) {
            val targetIndex = requestedFocusIndex.coerceIn(0, channelGroupList.lastIndex)
            listState.scrollToItem(targetIndex)
            yield()
            val requested = itemFocusRequesterList[targetIndex].tryRequestFocus().getOrDefault(false)
            if (requested) {
                onFocusRequestConsumed()
            } else {
                yield()
                if (itemFocusRequesterList[targetIndex].tryRequestFocus().getOrDefault(false)) {
                    onFocusRequestConsumed()
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .width(140.dp)
            .fillMaxHeight()
            .ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer {
                    val index = channelGroupList.indexOf(focusedChannelGroup).takeIf { it >= 0 } ?: 0
                    itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
                }
            ),
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { _ ->
        itemsIndexed(channelGroupList, key = { index, channelGroup -> channelGroup.hashCode() * 31 + index }) { index, channelGroup ->
            val isSelected = channelGroup == focusedChannelGroup
            val canFocus = channelGroup.name != stringResource(R.string.ui_channel_empty)
            ClassicChannelGroupItem(
                modifier = Modifier
                    .ifElse(
                        index == 0,
                        Modifier
                            .handleKeyEvents(onUp = { scrollToLast() })
                    )
                    .ifElse(
                        index == channelGroupList.lastIndex,
                        Modifier
                            .handleKeyEvents(onDown = { scrollToFirst() })
                    ),
                channelGroupProvider = { channelGroup },
                isSelectedProvider = { isSelected },
                canFocus = canFocus,
                focusRequesterProvider = { itemFocusRequesterList[index] },
                onFocused = {
                    focusedChannelGroup = channelGroup
                    onChannelGroupFocused(channelGroup)
                },
                onSelected = { onChannelGroupSelected(channelGroup) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClassicChannelGroupItem(
    modifier: Modifier = Modifier,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    isSelectedProvider: () -> Boolean = { false },
    canFocus: Boolean = true,
    focusRequesterProvider: () -> FocusRequester = { FocusRequester() },
    onFocused: () -> Unit = {},
    onSelected: () -> Unit = {},
) {
    val channelGroup = channelGroupProvider()

    val focusRequester = focusRequesterProvider()
    val interactionSource = remember { MutableInteractionSource() }
    var isFocused by remember { mutableStateOf(false) }

    DenseListItem(
        modifier = Modifier
            .focusRequester(focusRequester)
            .focusProperties { this.canFocus = canFocus }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .handleKeyEvents(
                onSelect = {
                    onFocused()
                    onSelected()
                },
                onLongSelect = onFocused,
            ),
        shape = MaterialTheme.shapes.extraLarge,
        selectedShape = MaterialTheme.shapes.large,
        focusedShape = MaterialTheme.shapes.extraExtraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f),
        selectedContentColor = MaterialTheme.colorScheme.onSecondary,
        selected = isSelectedProvider(),
        headlineContent = {
            if (channelGroup.name == stringResource(R.string.ui_channel_empty)) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                    LoadingIndicator()
                }
            } else {
                Text(
                    text = if (Configs.iptvChannelGroupEncrypted && channelGroup.name.matches(ENCRYPTED_GROUP_REGEX)) {
                        channelGroup.name.substringBeforeLast("_")
                    } else {
                        channelGroup.name
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .ifElse(isFocused, Modifier.basicMarquee()),
                )
            }
        },
        interactionSource = interactionSource,
        isFocused = isFocused,
    )
}

@Preview
@Composable
private fun ClassicChannelGroupItemListPreview() {
    MyTvTheme {
        ClassicChannelGroupItemList(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            initialChannelGroupProvider = { ChannelGroupList.EXAMPLE.first() },
        )
    }
}
