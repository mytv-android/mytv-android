package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Card
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.ProvideTvBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.screen.components.PlayingIndicator
import com.github.mytv.android.ui.screen.live.channels.components.FavoriteStarIcon
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.ProvideListScrolling
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.abs
import kotlin.math.max

/** 频道面板左列的两个列表 */
enum class ChannelSideTab { Favorite, History }

/** 左列宽度（两列磁贴 84 × 2 + 12） */
internal val ChannelSideListWidth: Dp = 180.dp

/** 按钮组焦点停留多久才切换列表：遥控器横扫过去时不来回重建磁贴 */
private const val SegmentSwitchDwellMillis = 150L

/**
 * 频道面板左列：收藏 / 最近 连接式按钮组（XS，高 32）+ 两列台标磁贴。
 * 只显示开启了的列表对应的那一段；两段都没开或都为空时由调用方整列不放（[ChannelScreen] 里判断）。
 *
 * 按键：按钮组 ←/→ 在两段间移（焦点停留 150ms 才切换列表），↓ 进第一行磁贴，从「最近」按 → 回货架；
 * 磁贴右列按 → 回货架（货架的 focusRestorer 恢复上次焦点），首行按 ↑ 回按钮组（落在已选那一段）。
 * 确认换台、长按收藏 / 取消收藏。
 *
 * 宽度含四边 [ChannelItemFocusBleed]：调用方给 [ChannelSideListWidth] + 2 × bleed，左缘再往外让 bleed。
 *
 * @param initialTab 打开时显示的列表
 * @param requestInitialFocus 打开时焦点落在 [initialTab] 里正在播放的那块磁贴（调用方已确认它在列表里）
 * @param onChannelSelected 换台，带上来自哪个列表（调用方据此记下换台循环用的列表）
 */
@Composable
fun ChannelSideList(
    modifier: Modifier = Modifier,
    favoriteEnabled: Boolean = true,
    historyEnabled: Boolean = true,
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    initialTab: ChannelSideTab = ChannelSideTab.Favorite,
    requestInitialFocus: Boolean = false,
    onChannelSelected: (Channel, ChannelSideTab) -> Unit = { _, _ -> },
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    var tab by remember { mutableStateOf(initialTab) }
    var focusedTab by remember { mutableStateOf<ChannelSideTab?>(null) }
    var initialFocusPending by remember { mutableStateOf(requestInitialFocus) }

    val favoriteRequester = remember { FocusRequester() }
    val historyRequester = remember { FocusRequester() }

    fun channelListOf(target: ChannelSideTab): ChannelList =
        if (target == ChannelSideTab.Favorite) favoriteChannelListProvider() else historyChannelListProvider()

    // 焦点在某一段上停够了才切过去；期间移走（focusedTab 变了）就作罢
    LaunchedEffect(focusedTab) {
        val target = focusedTab ?: return@LaunchedEffect
        if (target == tab) return@LaunchedEffect
        delay(SegmentSwitchDwellMillis)
        tab = target
        onUserAction()
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .padding(horizontal = ChannelItemFocusBleed)
                .fillMaxWidth()
                .height(32.dp)
                .focusProperties {
                    // 从磁贴按 ↑（或从货架按 ←）进来时落在已选那一段，不落在几何上最近的那段（否则停留 150ms 就把列表切了）。
                    // 与 focusRestorer 同一做法：onEnter 里 requestFocus 即重定向，不再 cancelFocusChange（那样按键会算作未消费）
                    onEnter = {
                        (if (tab == ChannelSideTab.Favorite) favoriteRequester else historyRequester).tryRequestFocus()
                    }
                    // 上面是正在播放区，没有可聚焦的东西；列表为空时 ↓ 会斜着跳进货架，一并拦下
                    onExit = {
                        val direction = requestedFocusDirection
                        if (direction == FocusDirection.Up ||
                            (direction == FocusDirection.Down && channelListOf(tab).isEmpty())
                        ) {
                            cancelFocusChange()
                        }
                    }
                }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val tabs = buildList {
                if (favoriteEnabled) add(ChannelSideTab.Favorite)
                if (historyEnabled) add(ChannelSideTab.History)
            }
            tabs.forEachIndexed { index, segmentTab ->
                val isFavorite = segmentTab == ChannelSideTab.Favorite
                ChannelSideSegment(
                    modifier = Modifier.weight(1f),
                    icon = if (isFavorite) FavoriteStarIcon else HistoryIcon,
                    label = stringResource(
                        if (isFavorite) R.string.ui_dashboard_module_favorites else R.string.ui_channel_screen_recent_short
                    ),
                    count = channelListOf(segmentTab).size,
                    selected = segmentTab == tab,
                    isFirst = index == 0,
                    isLast = index == tabs.lastIndex,
                    focusRequester = if (isFavorite) favoriteRequester else historyRequester,
                    onFocusedChange = { focused ->
                        if (focused) {
                            focusedTab = segmentTab
                            onUserAction()
                        } else if (focusedTab == segmentTab) {
                            focusedTab = null
                        }
                    },
                    onSelect = {
                        tab = segmentTab
                        onUserAction()
                    },
                )
            }
        }

        Spacer(Modifier.height(8.dp - ChannelItemFocusBleed))

        // 换列表时整块重建：滚动位置、初始焦点都按新列表来
        key(tab) {
            val currentTab = tab
            val channelList = channelListOf(currentTab)
            if (channelList.isEmpty()) {
                Text(
                    text = stringResource(
                        if (currentTab == ChannelSideTab.Favorite) R.string.ui_favorites_empty else R.string.ui_history_empty
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalDynamicCinemaTokens.current.videoOverlay.contentVariant,
                    modifier = Modifier.padding(ChannelItemFocusBleed),
                )
            } else {
                ChannelSideTiles(
                    modifier = Modifier.weight(1f),
                    channelList = channelList,
                    currentChannelProvider = currentChannelProvider,
                    initialFocusPendingProvider = { initialFocusPending },
                    onInitialFocused = { initialFocusPending = false },
                    onChannelSelected = { onChannelSelected(it, currentTab) },
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    onUserAction = onUserAction,
                )
            }
        }
    }
}

/**
 * 连接式按钮组的一段：外角全圆、内角 [com.github.mytv.android.ui.theme.DynamicCinemaShapes.segInner]，选中段变全圆（fastSpatialSpec 过渡，低性能直接跳）。
 * 选中 primary / onPrimary 加粗；未选 pageCard / onSurfaceVariant；聚焦反色 + 1.04，盖过选中色。
 */
@Composable
private fun ChannelSideSegment(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    count: Int,
    selected: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    focusRequester: FocusRequester,
    onFocusedChange: (Boolean) -> Unit,
    onSelect: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme
    var isFocused by remember { mutableStateOf(false) }

    val full = dynamicCinema.shapes.segOuter
    val inner = dynamicCinema.shapes.segInner
    val cornerSpec: FiniteAnimationSpec<Dp> =
        if (DevicePerformance.isLowPerformance) snap() else MaterialTheme.motionScheme.fastSpatialSpec()
    val startCorner = animateDpAsState(
        targetValue = if (selected || isFirst) full else inner,
        animationSpec = cornerSpec,
        label = "segmentStartCorner",
    )
    val endCorner = animateDpAsState(
        targetValue = if (selected || isLast) full else inner,
        animationSpec = cornerSpec,
        label = "segmentEndCorner",
    )
    val scale = animateFloatAsState(
        targetValue = if (isFocused) dynamicCinema.focus.scale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "segmentScale",
    )

    val containerColor = when {
        isFocused -> dynamicCinema.focus.container
        selected -> colors.primary
        else -> dynamicCinema.pageCard
    }
    val contentColor = when {
        isFocused -> dynamicCinema.focus.content
        selected -> colors.onPrimary
        else -> dynamicCinema.videoOverlay.contentVariant
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            // 圆角、缩放只在绘制阶段读，过渡时不重组
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                shape = RoundedCornerShape(
                    topStart = startCorner.value,
                    topEnd = endCorner.value,
                    bottomEnd = endCorner.value,
                    bottomStart = startCorner.value,
                )
                clip = true
            }
            .background(containerColor)
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused
                onFocusedChange(it.isFocused)
            }
            .handleKeyEvents(onSelect = onSelect)
            .focusable()
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                // 中文标签走回退字体、行框更高，与数字按基线对齐
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .alignByBaseline()
                        .weight(1f, fill = false),
                )
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = contentColor.copy(alpha = 0.8f),
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
    }
}

/** 两列台标磁贴：84×51，卡距 / 行距 12；纵向按最少滚动，聚焦磁贴离渐隐边至少 32dp */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelSideTiles(
    modifier: Modifier,
    channelList: ChannelList,
    currentChannelProvider: () -> Channel,
    initialFocusPendingProvider: () -> Boolean,
    onInitialFocused: () -> Unit,
    onChannelSelected: (Channel) -> Unit,
    onChannelFavoriteToggle: (Channel) -> Unit,
    onUserAction: () -> Unit,
) {
    val currentChannel = currentChannelProvider()
    val currentChannelIndex = channelList.indexOfFirst { it.name == currentChannel.name }
    // 初始焦点那块所在行放第二行（前面留一行），滚动后正好离开顶边渐隐带
    val gridState = rememberLazyGridState(
        if (initialFocusPendingProvider()) max(0, currentChannelIndex - 2) else 0
    )

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    ProvideListScrolling({ gridState.isScrollInProgress }) {
    ProvideTvBringIntoViewSpec(MinimalBringIntoViewSpec) {
    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyVerticalGrid(
            modifier = modifier
                // 下面没有东西；末行按 ↓ 不让它斜着跳进货架
                .focusProperties {
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Down) cancelFocusChange()
                    }
                }
                .focusGroup()
                .scrollFadingEdges(gridState),
            state = gridState,
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            // 四边外扩 ChannelItemFocusBleed 给放大的焦点磁贴留位
            contentPadding = PaddingValues(
                start = ChannelItemFocusBleed,
                top = ChannelItemFocusBleed,
                end = ChannelItemFocusBleed,
                bottom = 24.dp,
            ),
        ) {
            itemsIndexed(
                items = channelList,
                key = { _, channel -> channel.hash },
                contentType = { _, _ -> "channelTile" },
            ) { index, channel ->
                ChannelSideTile(
                    channel = channel,
                    isPlaying = index == currentChannelIndex,
                    initialFocused = initialFocusPendingProvider() && index == currentChannelIndex,
                    onInitialFocused = onInitialFocused,
                    onSelect = { onChannelSelected(channel) },
                    onLongSelect = { onChannelFavoriteToggle(channel) },
                    onUserAction = onUserAction,
                )
            }
        }
    }
    }
    }
}

/**
 * 台标磁贴：外框 pageCard（外角 12）里嵌 76×43 的深色台标底板（内角 8），没有台标时底板上写台名（12/16，最多两行）。
 * 聚焦时外框反色成一圈焦点环并放大 1.04；正在播放的右上角挂三竖条。
 */
@Composable
private fun ChannelSideTile(
    channel: Channel,
    isPlaying: Boolean,
    initialFocused: Boolean,
    onInitialFocused: () -> Unit,
    onSelect: () -> Unit,
    onLongSelect: () -> Unit,
    onUserAction: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (initialFocused) {
            onInitialFocused()
            focusRequester.tryRequestFocus()
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isFocused) dynamicCinema.focus.scale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "channelTileScale",
    )

    Card(
        modifier = Modifier
            .size(width = 84.dp, height = 51.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused || it.hasFocus
                if (it.isFocused) onUserAction()
            }
            .handleKeyEvents(
                onSelect = onSelect,
                onLongSelect = {
                    onLongSelect()
                    onUserAction()
                },
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
        ) {
            // 台标源多是透明底白字，深浅主题都垫深色底（同 ChannelLogo）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp.coerceAtMost(dynamicCinema.shapes.segOuter)))
                    .background(if (isLight) colors.inverseSurface else colors.surfaceContainerLowest)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                ChannelsChannelItemLogo(
                    modifier = Modifier.fillMaxSize(),
                    channelProvider = { channel },
                ) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isLight) colors.inverseOnSurface else colors.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isPlaying) {
                // 压在深色底板上：浅色主题的 primary 偏深看不清，换 inversePrimary
                PlayingIndicator(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 3.dp, end = 4.dp)
                        .graphicsLayer {
                            scaleX = 0.75f
                            scaleY = 0.75f
                            transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 0f)
                        },
                    color = if (isLight) colors.inversePrimary else dynamicCinema.state.live,
                )
            }
        }
    }
}

/** 最少滚动（foundation 默认规则）：聚焦项已完整可见就不滚，否则只滚到刚好露全；外层再叠渐隐边距 */
@OptIn(ExperimentalFoundationApi::class)
private object MinimalBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        return when {
            offset >= 0f && trailing <= containerSize -> 0f
            offset < 0f && trailing > containerSize -> 0f
            abs(offset) < abs(trailing - containerSize) -> offset
            else -> trailing - containerSize
        }
    }
}

/** 「最近」图标（Material history），设计系统里没有 */
private val HistoryIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "History",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(
            "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7" +
                "c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9z" +
                "m-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

@Preview
@Composable
private fun ChannelSideListPreview() {
    MyTvTheme {
        ChannelSideList(
            modifier = Modifier
                .padding(16.dp)
                .width(ChannelSideListWidth + ChannelItemFocusBleed * 2)
                .height(188.dp),
            favoriteChannelListProvider = { ChannelList.EXAMPLE },
            historyChannelListProvider = { ChannelList() },
            currentChannelProvider = { ChannelList.EXAMPLE.first() },
        )
    }
}
