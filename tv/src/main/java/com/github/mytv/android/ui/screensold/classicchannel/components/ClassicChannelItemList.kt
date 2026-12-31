package com.github.mytv.android.ui.screensold.classicchannel.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import com.github.mytv.android.MenuCache
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.DenseListItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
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
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.rememberDebounceState
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.screen.components.PlayingIndicator
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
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
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    channelSourceProvider: () -> IptvSource? = { null },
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
    val channelSource = channelSourceProvider()
    val channelList = channelListProvider()
    val initialChannel = initialChannelProvider()
    val firstIndexByName = remember(channelList) {
        buildMap {
            channelList.forEachIndexed { index, channel ->
                if (channel.name !in this) put(channel.name, index)
            }
        }
    }
    val resolvedInitialChannelIndex = firstIndexByName[initialChannel.name] ?: 0
    // 列表 DSL 只捕获这个 State、不捕获随防抖回传变化的索引值：回传时可见行不必全部重新执行，
    // 只有 initialFocused 翻转的两行重组。
    val initialChannelIndexState = rememberUpdatedState(resolvedInitialChannelIndex)
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val itemFocusRequesterList =
        remember(channelList) { List(channelList.size) { FocusRequester() } }

    val listState = rememberClassicChannelListState(
        channelSource, channelGroup, channelList, resolvedInitialChannelIndex,
    )
    // 焦点是实时选择，不是滚动状态的生命周期 key；目录切换才重新初始化。
    var focusedChannelIndex by remember(listState) { mutableIntStateOf(resolvedInitialChannelIndex) }
    val onChannelFocusedDebounce = rememberDebounceState(wait = 100L) {
        channelList.getOrNull(focusedChannelIndex)?.let(onChannelFocused)
    }
    val currentOnUserAction by rememberUpdatedState(onUserAction)
    val shouldRequestInitialFocus = shouldRequestInitialChannelFocusProvider()
    if (shouldRequestInitialFocus && resolvedInitialChannelIndex in channelList.indices) {
        LaunchedEffect(listState, resolvedInitialChannelIndex) {
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == resolvedInitialChannelIndex }) {
                // 只处理显式初焦点请求；挂载目标行后仍由原有行级 effect 交接焦点。
                listState.scrollToItem(max(0, resolvedInitialChannelIndex - 2))
            }
        }
    }
    LaunchedEffect(listState, onChannelFocusedDebounce) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ ->
                currentOnUserAction()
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

    val density = LocalDensity.current
    val anchorBringIntoViewSpec = remember(density) {
        // 与 LazyColumn 内部一致按整像素取内边距和行距，落点与 LazyListState(index - 2) 逐像素对齐
        with(density) {
            ClassicChannelAnchorBringIntoViewSpec(
                topPaddingPx = ClassicChannelListVerticalPadding.roundToPx().toFloat(),
                spacingPx = ClassicChannelListSpacing.roundToPx().toFloat(),
            )
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(280.dp)
            .ifElse(
                Configs.uiFocusOptimize,
                // saveFocusRestorer 在组合期就取兜底项：用防抖回传后的索引（与实时焦点只差一个防抖窗口），
                // 不读实时焦点 State，否则每按一次方向键整个列表容器都要重组。
                Modifier.saveFocusRestorer {
                    itemFocusRequesterList.getOrElse(resolvedInitialChannelIndex) { FocusRequester.Default }
                },
            )
            .scrollFadingEdges(listState),
        state = listState,
        contentPadding = PaddingValues(
            horizontal = ClassicListHorizontalPadding,
            vertical = ClassicChannelListVerticalPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(ClassicChannelListSpacing),
        bringIntoViewSpec = anchorBringIntoViewSpec,
    ) { _ ->
        itemsIndexed(
            items = channelList,
            key = { _, channel -> channel.hash },
            contentType = { _, _ -> "channel" },
        ) { index, channel ->
            val initialFocused by remember(index) {
                derivedStateOf { index == initialChannelIndexState.value }
            }
            val recentEpgProgrammeProvider by rememberUpdatedState(
                newValue = {
                    val guide = epgListProvider()
                    (MenuCache.read(guide, channel) as? EpgProgrammeRecent)
                        ?: guide.recentProgramme(channel, epgSourceFollowIptv)?.also { recent ->
                            recent.now?.let { now ->
                                MenuCache.store(guide, channel, recent, now.startAt, now.endAt)
                            }
                        }
                }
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
                    focusedChannelIndex = index
                    onChannelFocusedDebounce.send()
                },
                cachedProgramme = {
                    if (Configs.epgEnable) MenuCache.read(epgListProvider(), channel) as? EpgProgrammeRecent else null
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

@Composable
internal fun rememberClassicChannelListState(
    source: IptvSource?,
    group: ChannelGroup,
    channels: ChannelList,
    initialChannelIndex: Int,
): LazyListState = remember(source, group, channels) {
    // 不把实时焦点作为生命周期 key，也不对频道集合计算全量 hash。进入目录时初始项落在第 3 行；
    // 之后的移焦定位交给 ClassicChannelAnchorBringIntoViewSpec，按键当帧平滑滚到同一位置。
    LazyListState(firstVisibleItemIndex = max(0, initialChannelIndex - ClassicChannelAnchorRows))
}

private val ClassicChannelListVerticalPadding = 12.dp
private val ClassicChannelListSpacing = 12.dp

/** 聚焦行上方保留的行数：焦点固定在第 3 行 */
private const val ClassicChannelAnchorRows = 2

/**
 * 频道列的焦点滚动：把聚焦行固定在第 3 行（上方留两行），与进入目录时 [rememberClassicChannelListState] 的落点一致。
 * 由聚焦行的 bringIntoView 驱动，单按、长按都在按键当帧平滑滚到位，不再等防抖回传后瞬间跳行。
 * 行高按聚焦行自身估算；列表首尾滚不动时动画自行结束；容器放不下三行时退回让聚焦行完整可见。
 */
@OptIn(ExperimentalFoundationApi::class)
private class ClassicChannelAnchorBringIntoViewSpec(
    private val topPaddingPx: Float,
    private val spacingPx: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val anchor = topPaddingPx + ClassicChannelAnchorRows * (size + spacingPx)
        return offset - anchor.coerceIn(0f, max(0f, containerSize - size))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClassicChannelItem(
    modifier: Modifier = Modifier,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    onChannelFocused: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    cachedProgramme: () -> EpgProgrammeRecent? = { null },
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
    ) ?: cachedProgramme()
    val showFullItem = isFocused || isSelected
    val nowProgramme = recentEpgProgramme?.now
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay
    // 聚焦行里主题色元素用焦点强调色，次要文字用焦点内容色 74%
    val accentColor = if (isFocused) videoOverlay.focus.accent else videoOverlay.accent
    val supportingColor = if (isFocused) videoOverlay.focus.content.copy(alpha = 0.74f) else videoOverlay.contentVariant
    // 正在播放：三竖条（lambda 无条件创建，按状态决定是否传入）
    val playingIndicator: @Composable () -> Unit = { PlayingIndicator(color = accentColor) }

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
        // 台标直接放在渐变上，不加底板；没有台标时只显示文字
        val showChannelNo = Configs.uiClassicShowChannelNo
        Box(modifier = Modifier.width(if (showChannelNo) 120.dp else 60.dp).fillMaxHeight()) {
            if (showChannelNo) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        channel.no,
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = videoOverlay.contentVariant,
                        maxLines = 1,
                    )
                    ChannelsChannelItemLogo(
                        modifier = Modifier.weight(1f).fillMaxHeight().aspectRatio(16 / 9f),
                        channelProvider = { channel },
                    ) {
                        Text(
                            channel.name.take(1),
                            style = MaterialTheme.typography.titleMedium,
                            color = videoOverlay.contentVariant,
                        )
                    }
                }
            } else {
                ChannelsChannelItemLogo(
                    modifier = Modifier.align(Alignment.Center),
                    channelProvider = { channel },
                ) {
                    Text(
                        channel.no,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = videoOverlay.contentVariant,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }
            }
        }

        Box(modifier = modifier) {
            // 行不画框：焦点是焦点胶囊；正在播放 = 主题色加粗 + 三竖条，不填色块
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
                shape = shape,
                color = Color.Transparent,
                focusedContainerColor = videoOverlay.focus.container,
                selectedContainerColor = Color.Transparent,
                contentColor = videoOverlay.content,
                focusedContentColor = if (isSelected) videoOverlay.focus.accent else videoOverlay.focus.content,
                selectedContentColor = videoOverlay.accent,
                selected = isSelected,
                headlineContent = {
                    Text(
                        channel.name,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else null,
                        modifier = Modifier.heightIn(min = 21.dp).ifElse(isFocused, Modifier.basicMarquee()),
                    )
                },
                supportingContent = {
                    Column {
                        Text(
                            text = nowProgramme?.title ?: "",
                            maxLines = 1,
                            style = MaterialTheme.typography.bodyMedium,
                            color = supportingColor,
                            modifier = Modifier.heightIn(min = 19.dp).ifElse(isFocused, Modifier.basicMarquee()),
                        )
                        // 节目进度：2dp 细线，只画已播部分（单节点 drawBehind，替代 M3 指示器的轨道/语义/指示器开销）
                        if (showEpgProgrammeProgress) {
                            EpgProgressLine(
                                progress = nowProgramme?.progress() ?: 0f,
                                color = accentColor,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .width(120.dp)
                                    .height(2.dp),
                            )
                        }
                    }
                },
                trailingContent = if (isSelected) playingIndicator else null,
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

/**
 * 面板行内的节目进度细线：视觉与 [ProgressBar]（透明轨道、无端点）逐像素一致，
 * 但只有一个渲染节点、一条已播矩形绘制——面板里每行都挂一条，M3 指示器的
 * 轨道绘制/语义节点/指示器开销按行数放大，不值得。
 */
@Composable
private fun EpgProgressLine(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        label = "epgProgressLine",
    )
    Box(
        modifier = modifier.drawBehind {
            if (animated > 0f) {
                drawRect(color = color, size = Size(size.width * animated, size.height))
            }
        },
    )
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
