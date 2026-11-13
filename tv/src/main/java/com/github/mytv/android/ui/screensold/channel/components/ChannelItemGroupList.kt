package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Card
import com.github.mytv.android.ui.material.LazyColumn
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.screen.components.PasswordDialog
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.max

/** 分组标题带高度 */
private val GroupTitleHeight = 32.dp

/** 标题带与卡片行的间距 */
private val GroupTitleGap = 8.dp

/** 组距（上一组卡片底到下一组标题带顶），节距 = 32 + 8 + 64 + 16 = 120 */
private val GroupGap = 16.dp

/** 卡片中线到组顶的距离：货架按它把焦点组的标题带顶到第一行 */
private val GroupCardCenter = GroupTitleHeight + GroupTitleGap + ChannelItemHeight / 2

/**
 * 频道货架：一组一行（标题带 32 + 8 + 卡片行 64，组距 16）。
 * 纵向焦点滚动把焦点组的标题带顶到货架第一行，滚到底最后一组贴底；顶边不做渐隐、只淡底边
 * （焦点组总顶在第一行，顶边上方静止时没有半张卡；若淡顶边，标题带会落进渐隐带被淡掉）。
 * 首组按 ↑ / 末组按 ↓ 不出货架：上面是正在播放区，没有可聚焦的东西，斜着跳到左列按钮组会让人迷路。
 *
 * @param requestInitialFocus 打开面板时焦点是否落在货架（正在播放的那张卡，不在任何组里落第一张卡）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelItemGroupList(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    currentChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    requestInitialFocus: Boolean = true,
    onUserAction: () -> Unit = {},
) {
    val channelGroupList = channelGroupListProvider()
    val currentChannel = currentChannelProvider()

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingGroup by remember { mutableStateOf<ChannelGroup?>(null) }
    val unlockedGroups = remember { mutableStateListOf<String>() }

    val currentChannelGroupIndex = channelGroupList.indexOfFirst { group ->
        group.channelList.any { it.name == currentChannel.name }
    }
    // 初始焦点只给一次：所在组滚到第一行，焦点落在正在播放那张卡（不在任何组里落第一组第一张）
    val initialGroupIndex = max(0, currentChannelGroupIndex)
    var initialFocusPending by remember { mutableStateOf(requestInitialFocus) }
    val groupListState = rememberLazyListState(initialGroupIndex)

    LaunchedEffect(groupListState) {
        snapshotFlow { groupListState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }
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
    val anchorPx = with(LocalDensity.current) { GroupCardCenter.toPx() }
    val bringIntoViewSpec = remember(anchorPx) { GroupTopBringIntoViewSpec(anchorPx) }

    // 外层再包一层焦点组只为拦上下出界：material LazyColumn 自带的 focusRestorer 挂在内层，两者的 onExit 不互相覆盖。
    // 从左列按 → 回到货架时由那个 focusRestorer 恢复上次的焦点卡
    LazyColumn(
        modifier = modifier
            .cancelVerticalFocusExit()
            .scrollFadingEdges(groupListState, fadeStart = false),
        state = groupListState,
        flingBehavior = flingBehavior,
        bringIntoViewSpec = bringIntoViewSpec,
        // 卡片行上下各外扩了 ChannelItemFocusBleed，间距相应扣掉
        verticalArrangement = Arrangement.spacedBy(GroupGap - ChannelItemFocusBleed),
        contentPadding = PaddingValues(bottom = 24.dp - ChannelItemFocusBleed),
    ) { _ ->
        itemsIndexed(channelGroupList) { index, channelGroup ->
            val isEncrypted = Configs.iptvChannelGroupEncrypted && channelGroup.name.matches(Regex(".*_\\d+$"))
            val isUnlocked = !isEncrypted || unlockedGroups.contains(channelGroup.name)
            val isInitialGroup = index == initialGroupIndex
            var groupHasFocus by remember { mutableStateOf(false) }

            Column(modifier = Modifier.onFocusChanged { groupHasFocus = it.hasFocus }) {
                ChannelGroupTitle(
                    title = if (isEncrypted) channelGroup.name.substringBeforeLast("_") else channelGroup.name,
                    count = channelGroup.channelList.size,
                    isFocusedProvider = { groupHasFocus },
                )

                Spacer(Modifier.height(GroupTitleGap - ChannelItemFocusBleed))

                if (isUnlocked) {
                    ChannelItemList(
                        channelListProvider = { channelGroup.channelList },
                        currentChannelProvider = currentChannelProvider,
                        onChannelSelected = onChannelSelected,
                        onChannelFavoriteToggle = onChannelFavoriteToggle,
                        epgListProvider = epgListProvider,
                        showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                        initialFocusIndexProvider = {
                            if (initialFocusPending && isInitialGroup) {
                                max(0, channelGroup.channelList.indexOfFirst { it.name == currentChannel.name })
                            } else -1
                        },
                        onInitialFocused = { initialFocusPending = false },
                        onUserAction = onUserAction,
                    )
                } else {
                    ChannelGroupLockedItem(
                        initialFocusedProvider = { initialFocusPending && isInitialGroup },
                        onInitialFocused = { initialFocusPending = false },
                        onSelect = {
                            pendingGroup = channelGroup
                            showPasswordDialog = true
                        },
                        onUserAction = onUserAction,
                    )
                }
            }
        }
    }

    if (showPasswordDialog) {
        PasswordDialog(
            onConfirm = {
                pendingGroup?.let {
                    unlockedGroups.add(it.name)
                }
                showPasswordDialog = false
                pendingGroup = null
            },
            onDismiss = {
                showPasswordDialog = false
                pendingGroup = null
            },
            password = pendingGroup?.name?.substringAfterLast("_") ?: "",
        )
    }
}

/**
 * 货架纵向滚动：焦点卡的中线对到 [anchorPx]（= 组顶到卡片中线的距离），即焦点组的标题带顶到第一行。
 * 按中线换算：聚焦放大以中心缩放、中线不变，放大动画不会带着列表滚，左右移焦点时纵向滚动为 0。
 * 最后几组滚不到第一行时 ContentInViewNode 滚到头自行停下（贴底）。
 */
@OptIn(ExperimentalFoundationApi::class)
private class GroupTopBringIntoViewSpec(private val anchorPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset + size / 2f - anchorPx
}

/**
 * 焦点从这块区域上下出去时取消（左右照常交给焦点搜索）。自带一层焦点组，
 * 不和列表内层 focusRestorer 的 onEnter / onExit 挂在同一个焦点目标上。
 */
internal fun Modifier.cancelVerticalFocusExit(): Modifier = this
    .focusProperties {
        onExit = {
            if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) {
                cancelFocusChange()
            }
        }
    }
    .focusGroup()

/**
 * 分组标题带：高 32，组名 titleSmall + 频道数 labelMedium 等宽数字；焦点所在组的组名 onSurface，其余 onSurfaceVariant。
 * 起点留 [ChannelItemFocusBleed] 与卡片左缘对齐。
 */
@Composable
internal fun ChannelGroupTitle(
    title: String,
    count: Int,
    isFocusedProvider: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay

    Box(
        modifier = modifier
            .height(GroupTitleHeight)
            .padding(start = ChannelItemFocusBleed),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 组名里的中文走回退字体、行框更高，与纯数字的频道数按基线对齐
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = if (isFocusedProvider()) videoOverlay.content else videoOverlay.contentVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .alignByBaseline()
                    .weight(1f, fill = false),
            )
            Text(
                stringResource(R.string.ui_channel_count_short, count),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = videoOverlay.contentVariant,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

/** 加密分组：一张 220×64 的「该分组已加密，点击解锁」卡，确认弹密码框；聚焦与频道卡同一套（反色 + 1.04） */
@Composable
private fun ChannelGroupLockedItem(
    initialFocusedProvider: () -> Boolean,
    onInitialFocused: () -> Unit,
    onSelect: () -> Unit,
    onUserAction: () -> Unit,
) {
    val initialFocused = initialFocusedProvider()
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (initialFocused) {
            onInitialFocused()
            focusRequester.tryRequestFocus()
        }
    }

    val dynamicCinema = LocalDynamicCinemaTokens.current
    val scale by animateFloatAsState(
        targetValue = if (isFocused) dynamicCinema.focus.scale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "channelGroupLockedScale",
    )

    Box(modifier = Modifier.padding(ChannelItemFocusBleed)) {
        Card(
            modifier = Modifier
                .size(width = 220.dp, height = ChannelItemHeight)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .focusRequester(focusRequester)
                .onFocusChanged {
                    isFocused = it.isFocused || it.hasFocus
                    if (it.isFocused) onUserAction()
                }
                .handleKeyEvents(onSelect = onSelect),
            contentColor = dynamicCinema.videoOverlay.contentVariant,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(Outlined.LockRes),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    stringResource(R.string.ui_channel_group_encrypted_unlock_tip),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelItemGroupListPreview() {
    MyTvTheme {
        ChannelItemGroupList(
            modifier = Modifier.padding(20.dp),
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
            epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
            showEpgProgrammeProgressProvider = { true },
        )
    }
}
