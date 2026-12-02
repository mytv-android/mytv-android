package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.ui.screen.channels.components.ChannelsCardDecor
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.LocalListScrolling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min

/**
 * 竖屏「筛选条 + 频道分段列表」。播放页频道 Tab、全部频道、收藏三处共用。
 * 切换分组或频道数量变化时，滚动到 [scrollTargetName] 对应的频道（为空则回到顶部）。
 * 列表项不传 key：收藏/历史里同一频道可能出现两次，重复 key 会崩溃。
 * 只有收藏页「调整顺序」（[reorderEnabled]）按台名作 key：收藏按台名唯一，拖动换位要靠 key 认行。
 */
@Composable
fun PortraitChannelBrowser(
    modifier: Modifier = Modifier,
    groupLabels: List<String>,
    selectedGroupIndex: Int,
    onGroupSelected: (Int) -> Unit,
    channels: List<Channel>,
    epgListProvider: () -> EpgList,
    scrollTargetName: String? = null,
    isSelected: (Channel) -> Boolean = { false },
    isFavorite: (Channel) -> Boolean = { false },
    onChannelClick: (Channel) -> Unit,
    onChannelLongClick: ((Channel) -> Unit)? = null,
    // 收藏页：失效收藏尾部显示警告图标
    isStale: (Channel) -> Boolean = { false },
    // 收藏页「调整顺序」：尾部出现拖动把手，按住把手或长按整行后上下拖；点按不起播、长按不出菜单
    reorderEnabled: Boolean = false,
    // 松手时回调一次（台名, 在 channels 里的新位置）；没挪动不回调
    onMoveChannel: ((channelName: String, toIndex: Int) -> Unit)? = null,
    // 值变化时滚回顶部（收藏置顶后用），0 不滚
    scrollToTopSignal: Int = 0,
    // 分组筛选条上方的内容（全部频道页选画面 / 选声音时的订阅源筛选条）
    topContent: (@Composable () -> Unit)? = null,
    // 全部频道页频道融合：每一行的附加显示（置灰、第二行、「融合」标签、失效、正在播放）
    decorProvider: ((Channel) -> ChannelsCardDecor?)? = null,
) {
    val listState = rememberLazyListState()
    val isScrollingProvider = remember(listState) { { listState.isScrollInProgress } }
    val coroutineScope = rememberCoroutineScope()
    val reorderState = remember(listState) { PortraitReorderState(listState, coroutineScope) }
    val latestChannels by rememberUpdatedState(channels)
    val latestOnMoveChannel by rememberUpdatedState(onMoveChannel)
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(selectedGroupIndex, channels.size) {
        val index = if (scrollTargetName == null) -1 else channels.indexOfFirst { it.name == scrollTargetName }
        listState.scrollToItem((index - 2).coerceAtLeast(0))
    }

    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal != 0) listState.scrollToItem(0)
    }

    if (reorderEnabled) {
        // 拖动中列表被别处改了（网页面板等）：放弃这次拖动，免得放下时按旧顺序写回
        LaunchedEffect(channels) { reorderState.cancel() }
        val dragging = reorderState.draggingName != null
        val autoScrollSpeed = with(LocalDensity.current) { ReorderAutoScrollSpeed.toPx() }
        LaunchedEffect(dragging) {
            if (dragging) reorderState.autoScroll(autoScrollSpeed)
        }
    }

    // 松手立即保存：只在真的挪了位置时回调
    fun commitDrop(owner: Any, channelName: String) {
        val to = reorderState.drop(owner)
        if (to >= 0) latestOnMoveChannel?.invoke(channelName, to)
    }

    // 拖动中显示本地工作顺序，松手才写回
    val reorderChannels = if (reorderEnabled) reorderState.order ?: channels else channels

    Column(modifier) {
        topContent?.invoke()
        PortraitChipRow(
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            labels = groupLabels,
            selectedIndex = selectedGroupIndex,
            onSelect = onGroupSelected,
        )
        // 滚动时台标暂缓加载，与横屏频道网格的做法一致
        CompositionLocalProvider(LocalListScrolling provides isScrollingProvider) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            ) {
                if (reorderEnabled) {
                    itemsIndexed(reorderChannels, key = { _, channel -> channel.name }) { index, channel ->
                        val name = channel.name
                        val isDragging = name == reorderState.draggingName
                        PortraitChannelListItem(
                            modifier = Modifier
                                // 放在最前：拿起 / 放下时后面的修饰符会换，手势节点不能跟着重建
                                .pointerInput(name) {
                                    // 长按整行后拖动；没到长按就滑动，交给列表滚动
                                    val owner = this
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            if (reorderState.start(name, latestChannels, owner)) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            reorderState.dragBy(owner, dragAmount.y)
                                        },
                                        onDragEnd = { commitDrop(owner, name) },
                                        onDragCancel = { reorderState.cancel(owner) },
                                    )
                                }
                                .then(
                                    when {
                                        // 拿起的那一行：跟手位移，抬起盖在其它行上面
                                        isDragging -> Modifier
                                            .zIndex(1f)
                                            .graphicsLayer {
                                                translationY = reorderState.draggingOffset
                                                shadowElevation = ReorderDraggingElevation.toPx()
                                                shape = ReorderDraggingShape
                                            }
                                        // 刚放下：从松手处滑回槽位
                                        name == reorderState.settlingName -> Modifier
                                            .zIndex(1f)
                                            .graphicsLayer { translationY = reorderState.settleOffset }
                                        // 其它行换位时滑过去让位
                                        Configs.uiListAnimation -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                                        else -> Modifier
                                    }
                                ),
                            channelProvider = { channel },
                            corners = segmentedCorners(index, reorderChannels.size),
                            recentEpgProgrammeProvider = {
                                epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)
                            },
                            isSelectedProvider = { isSelected(channel) },
                            isFavoriteProvider = { isFavorite(channel) },
                            onClick = {},
                            isStale = isStale(channel),
                            isDragging = isDragging,
                            dragHandle = {
                                PortraitDragHandle(
                                    modifier = Modifier.pointerInput(name) {
                                        // 按住把手立即拿起，不用等长按
                                        val owner = this
                                        awaitEachGesture {
                                            val down = awaitFirstDown()
                                            if (!reorderState.start(name, latestChannels, owner)) return@awaitEachGesture
                                            down.consume()
                                            try {
                                                val ended = drag(down.id) { change ->
                                                    // 先取位移再消费：消费过的 positionChange 为 0
                                                    reorderState.dragBy(owner, change.positionChange().y)
                                                    change.consume()
                                                }
                                                if (ended) commitDrop(owner, name) else reorderState.cancel(owner)
                                            } catch (e: CancellationException) {
                                                reorderState.cancel(owner)
                                                throw e
                                            }
                                        }
                                    },
                                )
                            },
                        )
                    }
                } else {
                    itemsIndexed(channels) { index, channel ->
                        val decor = decorProvider?.invoke(channel)
                        PortraitChannelListItem(
                            channelProvider = { channel },
                            corners = segmentedCorners(index, channels.size),
                            recentEpgProgrammeProvider = {
                                epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)
                            },
                            isSelectedProvider = { isSelected(channel) || decor?.playing == true },
                            isFavoriteProvider = { isFavorite(channel) },
                            onClick = { onChannelClick(channel) },
                            onLongClick = onChannelLongClick?.let { callback -> { callback(channel) } },
                            isStale = isStale(channel) || decor?.stale == true,
                            subtitle = decor?.subtitle,
                            disabled = decor?.disabled == true,
                            isFusion = decor?.fusionTag == true,
                        )
                    }
                }
            }
        }
    }
}

/** 调整顺序的拖动把手：48dp 宽的触控区，图标 24dp */
@Composable
private fun PortraitDragHandle(modifier: Modifier = Modifier) {
    Box(
        // 高 44dp：加上行的上下内边距正好是行的最小高度 64dp，没有节目信息的行进入调整顺序时不变高
        modifier = modifier.size(width = 48.dp, height = 44.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Outlined.DragHandle,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val ReorderDraggingElevation = 8.dp
private val ReorderDraggingShape = RoundedCornerShape(16.dp)

// 拖到视口边缘时列表的最快滚动速度（每秒）
private val ReorderAutoScrollSpeed = 800.dp

/**
 * 拖动排序的状态，照 LazyColumn 拖放的常见写法，不引入第三方库：
 * - 拿起时记下这一行在视口里的位置，之后只累加手指位移；行的位移在绘制阶段算，拖动中不重组；
 * - 被拿起那一行的中线进入哪一行就和它换位，只改本地工作顺序 [order]，其它行由 animateItem 滑过去让位；
 * - 拖近视口上下沿时逐帧滚动列表，越靠边越快；
 * - 松手由调用方回调一次最终位置；手势被打断（撤销）什么都不写。
 */
@Stable
private class PortraitReorderState(
    private val listState: LazyListState,
    private val coroutineScope: CoroutineScope,
) {
    /** 被拿起那一行的台名；null = 没在拖 */
    var draggingName by mutableStateOf<String?>(null)
        private set

    /** 拖动中的工作顺序；null = 用外部列表 */
    var order by mutableStateOf<List<Channel>?>(null)
        private set

    /** 刚放下、正滑回槽位的那一行与它的位移 */
    var settlingName by mutableStateOf<String?>(null)
        private set
    var settleOffset by mutableFloatStateOf(0f)
        private set

    // 发起这次拖动的手势（把手或整行长按）：同一根手指两个手势都可能触发，只认先拿起的那个
    private var owner: Any? = null
    private var fromIndex = -1
    private var initialOffset = 0
    private var draggedDelta by mutableFloatStateOf(0f)
    private var settleJob: Job? = null

    /** 被拿起那一行相对所在槽位的位移，在 graphicsLayer 里读 */
    val draggingOffset: Float
        get() = draggingItem()?.let { draggedTop(it) - it.offset } ?: 0f

    fun start(name: String, channels: List<Channel>, owner: Any): Boolean {
        if (draggingName != null) return false
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == name } ?: return false
        settleJob?.cancel()
        settlingName = null
        this.owner = owner
        order = channels
        fromIndex = item.index
        initialOffset = item.offset
        draggedDelta = 0f
        draggingName = name
        return true
    }

    fun dragBy(owner: Any, delta: Float) {
        if (owner !== this.owner) return
        draggedDelta += delta
        moveToPointer()
    }

    /** 松手：返回最终位置，没挪动返回 -1；拿起的那一行从松手处滑回槽位 */
    fun drop(owner: Any): Int {
        if (owner !== this.owner) return -1
        val name = draggingName ?: return -1
        val to = order?.indexOfFirst { it.name == name } ?: -1
        val offset = draggingOffset
        clear()
        settlingName = name
        settleOffset = offset
        settleJob = coroutineScope.launch {
            animate(offset, 0f) { value, _ -> settleOffset = value }
            settlingName = null
        }
        return if (to != fromIndex) to else -1
    }

    /** 撤销：回到原顺序；[owner] 为空时不管是谁在拖都撤销 */
    fun cancel(owner: Any? = null) {
        if (owner != null && owner !== this.owner) return
        clear()
    }

    /** 拖近视口上下沿时逐帧滚动，越靠边越快（[maxSpeed] 像素/秒）；滚完按新位置再判断换位 */
    suspend fun autoScroll(maxSpeed: Float) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = autoScrollVelocity(maxSpeed) * (now - last) / 1_000_000_000f
            last = now
            if (step > 0f && listState.canScrollForward || step < 0f && listState.canScrollBackward) {
                listState.scrollBy(step)
                moveToPointer()
            }
        }
    }

    private fun clear() {
        owner = null
        draggingName = null
        order = null
        draggedDelta = 0f
    }

    private fun draggingItem(): LazyListItemInfo? {
        val name = draggingName ?: return null
        return listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == name }
    }

    /** 被拿起那一行的顶边（视口坐标）：跟手，但不拖出列表可见区（拿起时就只露出一部分的除外） */
    private fun draggedTop(item: LazyListItemInfo): Float {
        val info = listState.layoutInfo
        val upper = min(info.viewportStartOffset, initialOffset)
        val lower = max(info.viewportEndOffset - item.size, initialOffset)
        return (initialOffset + draggedDelta).coerceIn(upper.toFloat(), lower.toFloat())
    }

    /** 被拿起那一行的中线进入哪一行就换到哪一行；布局还没跟上上一次换位时先不动 */
    private fun moveToPointer() {
        val name = draggingName ?: return
        val current = order ?: return
        val info = listState.layoutInfo
        val items = info.visibleItemsInfo
        val item = items.firstOrNull { it.key == name } ?: return
        if (current.getOrNull(item.index)?.name != name) return
        val middle = (draggedTop(item) + item.size / 2f).toInt()
        val target = items.firstOrNull { it.key != name && middle in it.offset..(it.offset + it.size) }
            // 列表比屏幕短时，拖到末行下面的空白处也落到最后
            ?: items.last().takeIf { it.index == info.totalItemsCount - 1 && middle > it.offset + it.size }
            ?: return
        if (target.key == name) return
        // 首个可见行参与换位时钉住滚动位置，否则列表会按 key 跟着它滚走
        val first = listState.firstVisibleItemIndex
        if (item.index == first || target.index == first) {
            listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
        }
        order = current.toMutableList().apply { add(target.index, removeAt(item.index)) }
    }

    /** 手指位置（不截断）离视口上下沿越近、或拖出列表越远滚得越快；只往拖动的方向滚 */
    private fun autoScrollVelocity(maxSpeed: Float): Float {
        val item = draggingItem() ?: return 0f
        val info = listState.layoutInfo
        val top = initialOffset + draggedDelta
        val zone = item.size / 2f
        return when {
            draggedDelta < 0f -> -maxSpeed * ((info.viewportStartOffset + zone - top) / zone).coerceIn(0f, 1f)
            draggedDelta > 0f -> maxSpeed * ((top + item.size - info.viewportEndOffset + zone) / zone).coerceIn(0f, 1f)
            else -> 0f
        }
    }
}
