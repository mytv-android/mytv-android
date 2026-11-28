package com.github.mytv.android.ui.screen.favorites

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGrid
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGroupList
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelBrowser
import com.github.mytv.android.ui.screen.favorites.components.FavoritesItemActions
import com.github.mytv.android.ui.screen.favorites.components.FavoritesTidyActions
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.FavoriteListOps
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.core.designsystem.Icon.Outlined

@Composable
fun FavoritesScreen(
    modifier: Modifier = Modifier,
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    onChannelFavoriteClear: () -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    onBackPressed: () -> Unit = {},
    // 置顶、移动、换线路、取消收藏、整理失效之后写回整个收藏列表
    onChannelFavoriteListChange: (ChannelFavoriteList) -> Unit = {},
    currentIptvSourceNameProvider: () -> String = { "" },
    iptvSourceNameListProvider: () -> List<String> = { emptyList() },
    // 当前订阅源的频道目录（与 FavoritePlaybackResolver 同一份），「换成当前源的线路」在这里找同名台
    catalogProvider: () -> ChannelGroupList = { ChannelGroupList() },
) {
    TrackScreen("favorites")
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val context = LocalContext.current
    val popupManager = LocalPopupManager.current
    val coroutineScope = rememberCoroutineScope()
    val isPortrait = isPortraitLayout()
    val channelFavoriteList = channelFavoriteListProvider()
    val currentSourceName = currentIptvSourceNameProvider()
    val iptvSourceNames = iptvSourceNameListProvider()
    val catalog = catalogProvider()
    val groupAllName = stringResource(R.string.ui_channel_group_all)

    // 「移动位置」中的收藏与工作列表：方向键只改工作列表，确认键放下时才写回一次
    var moving by remember { mutableStateOf<FavoriteMoving?>(null) }
    val displayList = moving?.list ?: channelFavoriteList
    // 移动中收藏被别处改了（网页面板、清空等），放弃这次移动，免得放下时盖掉别处的改动
    LaunchedEffect(channelFavoriteList) { moving = null }

    // 用 remember 缓存分组结果：之前每次外层重组（settingsVM 字段变化、Snackbar 弹出等）都会重新执行
    // groupBy + map + listOf 链并产生全新的 ChannelGroupList/ChannelGroup/ChannelList 实例，
    // 下游 ChannelsChannelGroupList、ChannelsChannelGrid 因引用变化整体重组。
    val channelFavoriteGroupList = remember(displayList, groupAllName) {
        val groupAll = ChannelGroup(
            name = groupAllName,
            channelList = ChannelList(displayList.map { it.channel.copy(index = -1) }),
        )
        ChannelGroupList(
            listOf(groupAll) + displayList
                .groupBy { it.iptvSourceName }
                .map { (iptvSourceName, list) ->
                    ChannelGroup(
                        name = iptvSourceName,
                        channelList = ChannelList(list.map { it.channel.copy(index = -1) }),
                    )
                }
        )
    }

    // 分组按订阅源名记（null = 全部）：换线路、取消收藏后这个订阅源的收藏没了，就退回「全部」
    var selectedSourceName by rememberSaveable { mutableStateOf<String?>(null) }
    val sourceFilter = selectedSourceName?.takeIf { name -> displayList.any { it.iptvSourceName == name } }
    val currentChannelGroup = remember(sourceFilter, channelFavoriteGroupList) {
        if (sourceFilter == null) {
            channelFavoriteGroupList.first()
        } else {
            channelFavoriteGroupList.drop(1).firstOrNull { it.name == sourceFilter }
                ?: channelFavoriteGroupList.first()
        }
    }
    val latestChannelList by rememberUpdatedState(currentChannelGroup.channelList)

    // 失效判定：订阅源已删除 / 源里找不到这个台；收藏只有几十条，跟着输入重算
    val staleNames = remember(channelFavoriteList, iptvSourceNames) {
        channelFavoriteList
            .filter { FavoriteListOps.staleReason(it, iptvSourceNames) != null }
            .mapTo(HashSet()) { it.channel.name }
    }
    val staleCount = staleNames.size
    val replaceableStaleCount = remember(channelFavoriteList, staleNames, currentSourceName, catalog) {
        channelFavoriteList.count {
            it.channel.name in staleNames &&
                FavoriteListOps.replacementFor(it, channelFavoriteList, currentSourceName, catalog) != null
        }
    }

    val hasFavorites = channelFavoriteList.isNotEmpty()

    // 每张卡片按台名挂一个 FocusRequester：抽屉里的操作改了列表后，焦点交给指定卡片
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun cardFocusRequester(name: String) = cardFocusRequesters.getOrPut(name) { FocusRequester() }
    val tidyFocusRequester = remember { FocusRequester() }
    val gridState = rememberLazyGridState()

    var actionTargetName by remember { mutableStateOf<String?>(null) }
    var tidyVisible by remember { mutableStateOf(false) }
    // 顶栏「清空」的二次确认：清空跨全部订阅源且不可撤销
    var clearConfirmVisible by remember { mutableStateOf(false) }
    // 抽屉关掉之后焦点要去的卡片（只在操作改了列表时设置；单纯关掉由 PopupManager 还给原来的卡片 / 按钮）
    var pendingFocus by remember { mutableStateOf<FavoritesFocusTarget?>(null) }
    // 竖屏「调整顺序」模式：拖动排序列表由竖屏列表接管
    var sortMode by rememberSaveable { mutableStateOf(false) }
    // 只有竖屏、当前分组至少两个收藏时能调整顺序；转成横屏或收藏不足两个就退出
    val canReorder = isPortrait && currentChannelGroup.channelList.size >= 2
    val sorting = sortMode && canReorder
    LaunchedEffect(canReorder) { if (!canReorder) sortMode = false }
    // 竖屏置顶后列表滚回顶部
    var scrollToTopSignal by remember { mutableIntStateOf(0) }
    val movingKeys = remember { MovingKeys() }

    // 焦点交给卡片：按台名找，找不到（已移出当前分组或已删除）落到同一位置；先滚到能看见再请求焦点
    suspend fun focusCard(target: FavoritesFocusTarget) {
        withFrameNanos { }
        val channels = latestChannelList
        if (channels.isEmpty()) return
        val index = channels.indexOfFirst { it.name == target.channelName }.takeIf { it >= 0 }
            ?: target.fallbackIndex.coerceIn(0, channels.lastIndex)
        gridState.revealItem(index)
        if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            gridState.scrollToItem(index)
        }
        withFrameNanos { }
        cardFocusRequester(channels[index].name).tryRequestFocus()
    }

    // 只有电视网格需要交接焦点；竖屏是触屏列表
    fun requestCardFocus(channelName: String?, fallbackIndex: Int) {
        if (!isPortrait) pendingFocus = FavoritesFocusTarget(channelName, fallbackIndex)
    }

    // 弹窗内容离开组合时调用：此时弹窗的焦点节点已卸下，PopupManager 也已归还过焦点，这里再改投目标卡片
    fun focusPendingCard() {
        val target = pendingFocus ?: return
        pendingFocus = null
        coroutineScope.launch { focusCard(target) }
    }

    fun openActions(channel: Channel) {
        if (moving != null) return
        // 电视：抽屉关掉后焦点回到这张卡片（与订阅源列表长按同一套 PopupManager 交接）
        if (!isPortrait) popupManager.push(cardFocusRequester(channel.name), true)
        actionTargetName = channel.name
    }

    fun openTidy() {
        if (!isPortrait) popupManager.push(tidyFocusRequester, true)
        tidyVisible = true
    }

    // 移动一步：左右 ±1（跨行接续），上下 ±5；被拿起的卡片一直带焦点（网格按 hash 作 key，节点不变），只需跟着滚
    fun stepHeld(current: FavoriteMoving, key: Key) {
        val visible = FavoriteListOps.visible(current.list, sourceFilter)
        val from = visible.indexOfFirst { it.channel.name == current.channelName }
        if (from < 0) {
            moving = null
            return
        }
        val last = visible.lastIndex
        val to = when (key) {
            Key.DirectionLeft -> from - 1
            Key.DirectionRight -> from + 1
            // 第一行再往上不动
            Key.DirectionUp -> if (from >= FavoritesGridColumns) from - FavoritesGridColumns else from
            // 正下方没有卡片、但下面还有一行时落到最后一位
            Key.DirectionDown -> when {
                from + FavoritesGridColumns <= last -> from + FavoritesGridColumns
                from / FavoritesGridColumns < last / FavoritesGridColumns -> last
                else -> from
            }

            else -> from
        }.coerceIn(0, last)
        if (to == from) return
        gridState.keepScrollPosition()
        moving = current.copy(list = FavoriteListOps.move(current.list, sourceFilter, current.channelName, to))
        // 网格各行等高，按索引算槽位位置即可，不必等这次重排完成测量
        coroutineScope.launch { gridState.revealItem(to) }
    }

    fun dropHeld(current: FavoriteMoving) {
        moving = null
        if (current.list != channelFavoriteListProvider()) onChannelFavoriteListChange(current.list)
        val index = FavoriteListOps.visible(current.list, sourceFilter)
            .indexOfFirst { it.channel.name == current.channelName }
        Snackbar.show(context.getString(R.string.ui_favorites_moved, index + 1, current.channelName))
    }

    fun cancelHeld(current: FavoriteMoving) {
        gridState.keepScrollPosition()
        moving = null
        // 卡片回到原位，焦点仍在它身上，跟着滚过去
        val index = FavoriteListOps.visible(channelFavoriteListProvider(), sourceFilter)
            .indexOfFirst { it.channel.name == current.channelName }
        if (index >= 0) coroutineScope.launch { gridState.revealItem(index) }
        Snackbar.show(context.getString(R.string.ui_favorites_move_cancelled))
    }

    // 移动中接管方向键、确认键、返回键（按下时处理）：焦点不动，卡片的点按 / 长按、网格与页面的返回都不触发；
    // 处理过的键抬起时一并吞掉，确认键放下后的抬起不会再触发播放
    fun onMovingKeyEvent(event: KeyEvent): Boolean {
        val key = event.key
        if (event.type == KeyEventType.KeyUp) return movingKeys.down.remove(key)
        if (event.type != KeyEventType.KeyDown) return false
        // 放下 / 撤销后还按着的那个键：重复的按下也吞掉，别漏给卡片当成长按
        val current = moving ?: return key in movingKeys.down
        if (key !in MovingHandledKeys) return false
        movingKeys.down += key
        val native = event.nativeKeyEvent
        when (key) {
            Key.Back -> if (native.repeatCount == 0) cancelHeld(current)
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (native.repeatCount == 0) dropHeld(current)
            else -> {
                // 按住方向键连续挪：与 dpadSpeedLimit 一样限速
                if (native.repeatCount > 0 && native.eventTime - movingKeys.lastStepAt < MovingRepeatIntervalMs) {
                    return true
                }
                movingKeys.lastStepAt = native.eventTime
                stepHeld(current, key)
            }
        }
        return true
    }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            Text(
                stringResource(
                    if (sorting) R.string.ui_favorites_action_reorder else R.string.ui_dashboard_module_favorites
                )
            )
        },
        headerExtra = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (isPortrait) 0.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sorting) {
                    // 调整顺序中只留「完成」：每次松手已经保存
                    AppScaffoldHeaderBtn(
                        title = stringResource(R.string.ui_favorites_reorder_done),
                        imageVector = Outlined.Check,
                        onSelect = { sortMode = false },
                    )
                } else {
                    // 竖屏拖动排序入口，当前分组至少两个收藏时出现
                    if (canReorder) {
                        AppScaffoldHeaderBtn(
                            title = stringResource(R.string.ui_favorites_action_reorder),
                            imageVector = Outlined.SwapVert,
                            onSelect = { sortMode = true },
                        )
                    }
                    // 只在有失效收藏时出现
                    if (staleCount > 0) {
                        AppScaffoldHeaderBtn(
                            modifier = Modifier.focusRequester(tidyFocusRequester),
                            title = stringResource(R.string.ui_favorites_tidy, staleCount),
                            imageVector = Outlined.Warning,
                            onSelect = { openTidy() },
                        )
                    }
                    AppScaffoldHeaderBtn(
                        title = stringResource(R.string.ui_favorites_clear),
                        imageVector = Outlined.Delete,
                        onSelect = { if (hasFavorites) clearConfirmVisible = true },
                    )
                }
            }
        },
        canBack = true,
        enableTopBarHidden = true,
        // 调整顺序中顶栏返回键 = 完成
        onBackPressed = {
            if (sorting) {
                sortMode = false
            } else {
                onBackPressed()
            }
        },
    ) { updateTopBarVisibility ->
        if (hasFavorites) {
            if (isPortraitLayout()) {
                PortraitChannelBrowser(
                    modifier = Modifier.fillMaxSize(),
                    groupLabels = channelFavoriteGroupList.map { it.name },
                    selectedGroupIndex = channelFavoriteGroupList.indexOfFirst { it === currentChannelGroup },
                    onGroupSelected = { index ->
                        selectedSourceName = if (index <= 0) null else channelFavoriteGroupList[index].name
                    },
                    channels = currentChannelGroup.channelList,
                    epgListProvider = epgListProvider,
                    onChannelClick = onChannelSelected,
                    // 收藏页里长按弹出操作（底部弹层），与横屏一致；调整顺序中点按、长按菜单由列表停用
                    onChannelLongClick = { openActions(it) },
                    isStale = { it.name in staleNames },
                    reorderEnabled = sorting,
                    // 松手立即保存：按当前分组里的位置挪，「全部」里其它台的相对顺序不变
                    onMoveChannel = { name, to ->
                        val current = channelFavoriteListProvider()
                        val updated = FavoriteListOps.move(current, sourceFilter, name, to)
                        if (updated !== current) onChannelFavoriteListChange(updated)
                    },
                    scrollToTopSignal = scrollToTopSignal,
                )
            } else {
                Column(
                    modifier = Modifier.padding(top = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ChannelsChannelGroupList(
                        channelGroupListProvider = { channelFavoriteGroupList },
                        currentChannelGroupProvider = { currentChannelGroup },
                        onChannelGroupSelected = { group ->
                            val index = channelFavoriteGroupList.indexOfFirst { it === group }
                            selectedSourceName = if (index <= 0) null else group.name
                        },
                    )

                    ChannelsChannelGrid(
                        modifier = Modifier.onPreviewKeyEvent { onMovingKeyEvent(it) },
                        channelListProvider = { currentChannelGroup.channelList },
                        // 移动中（触屏）点卡片不起播
                        onChannelSelected = { if (moving == null) onChannelSelected(it) },
                        onChannelFavoriteToggle = onChannelFavoriteToggle,
                        epgListProvider = epgListProvider,
                        inFavoriteMode = true,
                        updateTopBarVisibility = updateTopBarVisibility,
                        // 收藏页长按弹出操作，不再直接取消收藏
                        onChannelLongSelected = { openActions(it) },
                        // 只有切换分组才回到顶部，排序、换线路不跳
                        scrollResetKey = sourceFilter ?: groupAllName,
                        gridState = gridState,
                        itemFocusRequesterProvider = { cardFocusRequester(it.name) },
                        heldChannelNameProvider = { moving?.channelName },
                        staleChannelNamesProvider = { staleNames },
                    )
                }
            }
        } else {
            // 空状态（同首页空状态规格）：中性 12dp 方块里的图标 + 标题 + 说明，圆角 20；电视 card 72%，竖屏 card 不透明；不新增操作
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = if (isPortraitLayout()) dynamicCinema.state.card else dynamicCinema.pageCard,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = dynamicCinema.shapes.hero,
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .background(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f),
                                    dynamicCinema.shapes.item,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Outlined.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.ui_favorites_empty),
                            modifier = Modifier.padding(top = 18.dp),
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                        )
                        Text(
                            text = stringResource(R.string.ui_favorites_empty_hint),
                            modifier = Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    // 移动中返回键 = 撤销。Android 16 起返回键不再作为按键分发、走 OnBackPressedDispatcher；
    // 进入移动时才注册，排在页面与网格的返回回调之后，优先生效
    if (moving != null) {
        BackHandler { moving?.let { cancelHeld(it) } }
    }
    // 竖屏调整顺序中，返回键先退出排序
    BackHandler(enabled = sorting) { sortMode = false }

    val actionTarget = actionTargetName?.let { name -> channelFavoriteList.firstOrNull { it.channel.name == name } }
    SimplePopup(
        visibleProvider = { actionTarget != null },
        onDismissRequest = { actionTargetName = null },
    ) {
        DisposableEffect(Unit) { onDispose { focusPendingCard() } }

        if (actionTarget != null) {
            val visible = FavoriteListOps.visible(channelFavoriteList, sourceFilter)
            val visibleIndex = visible.indexOfFirst { it.channel.name == actionTarget.channel.name }
            val replacement = FavoriteListOps.replacementFor(
                actionTarget, channelFavoriteList, currentSourceName, catalog,
            )

            FavoritesItemActions(
                favoriteProvider = { actionTarget },
                staleReason = FavoriteListOps.staleReason(actionTarget, iptvSourceNames),
                canMoveToTop = visibleIndex > 0,
                canMove = visible.size >= 2,
                canReplace = replacement != null,
                onDismissRequest = { actionTargetName = null },
                onMoveToTop = {
                    val name = actionTarget.channel.name
                    actionTargetName = null
                    val current = channelFavoriteListProvider()
                    val updated = FavoriteListOps.moveToTop(current, sourceFilter, name)
                    if (updated !== current) onChannelFavoriteListChange(updated)
                    // 置顶后焦点在第一张卡；竖屏列表滚回顶部
                    requestCardFocus(name, 0)
                    if (isPortrait) scrollToTopSignal++
                    Snackbar.show(context.getString(R.string.ui_favorites_moved_top, name))
                },
                onMove = {
                    val name = actionTarget.channel.name
                    actionTargetName = null
                    moving = FavoriteMoving(name, channelFavoriteListProvider())
                    requestCardFocus(name, visibleIndex)
                    Snackbar.show(context.getString(R.string.ui_favorites_moving_hint))
                },
                onReorder = {
                    actionTargetName = null
                    sortMode = true
                },
                onReplace = {
                    actionTargetName = null
                    val current = channelFavoriteListProvider()
                    val updated = FavoriteListOps.replaceWithCurrent(
                        current, actionTarget, currentSourceName, catalog, FavoriteListOps::favoriteLogo,
                    )
                    if (updated !== current) {
                        onChannelFavoriteListChange(updated)
                        val name = replacement?.second?.name ?: actionTarget.channel.name
                        // 换完留在原位，焦点不动（移出了当前分组就落到同一位置）
                        requestCardFocus(name, visibleIndex)
                        Snackbar.show(context.getString(R.string.ui_favorites_line_replaced, currentSourceName, name))
                    }
                },
                onRemove = {
                    val name = actionTarget.channel.name
                    actionTargetName = null
                    onChannelFavoriteListChange(
                        ChannelFavoriteList(channelFavoriteListProvider().filter { it.channel.name != name })
                    )
                    // 焦点落到原位置的下一张（删的是最后一张就落到前一张）
                    requestCardFocus(null, visibleIndex)
                    Snackbar.show("${context.getString(R.string.ui_channel_info_favorite_cancel)}$name")
                },
            )
        }
    }

    if (clearConfirmVisible) {
        ConfirmDialog(
            title = "清空收藏",
            text = "确定清空全部 ${channelFavoriteList.size} 个收藏频道？清空后需重新逐个收藏。",
            confirmText = "清空",
            onConfirm = onChannelFavoriteClear,
            onDismissRequest = { clearConfirmVisible = false },
        )
    }

    SimplePopup(
        visibleProvider = { tidyVisible },
        onDismissRequest = { tidyVisible = false },
    ) {
        DisposableEffect(Unit) { onDispose { focusPendingCard() } }

        FavoritesTidyActions(
            staleCount = staleCount,
            replaceableCount = replaceableStaleCount,
            onDismissRequest = { tidyVisible = false },
            onReplaceAll = {
                tidyVisible = false
                val (updated, count) = FavoriteListOps.replaceAllStale(
                    channelFavoriteListProvider(), iptvSourceNames, currentSourceName, catalog,
                    FavoriteListOps::favoriteLogo,
                )
                if (count > 0) onChannelFavoriteListChange(updated)
                // 失效的都处理完，「整理失效」按钮随之消失，焦点交给第一张卡
                if (count >= staleCount) requestCardFocus(null, 0)
                Snackbar.show(context.getString(R.string.ui_favorites_tidy_replaced, currentSourceName, count))
            },
            onRemoveUnfixable = {
                tidyVisible = false
                val (updated, count) = FavoriteListOps.removeUnfixableStale(
                    channelFavoriteListProvider(), iptvSourceNames, currentSourceName, catalog,
                )
                if (count > 0) onChannelFavoriteListChange(updated)
                if (count >= staleCount) requestCardFocus(null, 0)
                Snackbar.show(context.getString(R.string.ui_favorites_tidy_removed, count))
            },
        )
    }
}

// 与 ChannelsChannelGrid 的列数一致
private const val FavoritesGridColumns = 5

// 按住方向键连续移动的最小间隔，同 dpadSpeedLimit
private const val MovingRepeatIntervalMs = 150L

private val MovingHandledKeys = setOf(
    Key.DirectionLeft,
    Key.DirectionRight,
    Key.DirectionUp,
    Key.DirectionDown,
    Key.DirectionCenter,
    Key.Enter,
    Key.NumPadEnter,
    Key.Back,
)

/** 「移动位置」中被拿起的收藏（按台名）与移动后的工作列表 */
private data class FavoriteMoving(
    val channelName: String,
    val list: ChannelFavoriteList,
)

/** 抽屉关掉后焦点要去的卡片：先按台名找，找不到落到 [fallbackIndex] */
private data class FavoritesFocusTarget(
    val channelName: String?,
    val fallbackIndex: Int,
)

/** 移动中按下过的键（抬起时一并吞掉）与上次挪动的时间（按住方向键连续挪时限速） */
private class MovingKeys {
    val down = mutableSetOf<Key>()
    var lastStepAt = 0L
}

/**
 * 重排前钉住当前滚动位置：网格默认按 key 跟随首个可见项，被拿起的卡片正好是首个可见项时整屏会跟着它滚。
 */
private fun LazyGridState.keepScrollPosition() {
    requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)
}

/**
 * 让第 [index] 张卡片完整露出来，只滚差值、不把它顶到最上面。
 * 网格各行等高：这一项还没排进可见范围时，按可见项的行距推算它的位置。
 */
private suspend fun LazyGridState.revealItem(index: Int) {
    val info = layoutInfo
    val items = info.visibleItemsInfo
    if (items.isEmpty()) return
    val ref = items.firstOrNull { it.index == index } ?: items.first()
    val refRow = ref.index / FavoritesGridColumns
    val pitch = items.firstOrNull { it.index / FavoritesGridColumns == refRow + 1 }
        ?.let { it.offset.y - ref.offset.y }
        ?: items.firstOrNull { it.index / FavoritesGridColumns == refRow - 1 }
            ?.let { ref.offset.y - it.offset.y }
        ?: ref.size.height
    val top = ref.offset.y + (index / FavoritesGridColumns - refRow) * pitch
    val bottom = top + ref.size.height
    // 可见项的偏移从顶部内边距之后算起；底部去掉底部内边距
    val viewportBottom = info.viewportEndOffset - info.afterContentPadding
    when {
        top < 0 -> animateScrollBy(top.toFloat())
        bottom > viewportBottom -> animateScrollBy((bottom - viewportBottom).toFloat())
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun FavoritesScreenPreview() {
    MyTvTheme {
        FavoritesScreen(
            channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun FavoritesScreenEmptyPreview() {
    MyTvTheme {
        FavoritesScreen()
    }
}