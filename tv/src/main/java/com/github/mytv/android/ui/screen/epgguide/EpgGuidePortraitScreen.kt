@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.epgguide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.epgguide.components.EpgDateChip
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideCombinedGrid
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideProgramDetail
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.AdaptivePanes
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.LocalWindowLayout
import com.github.mytv.android.ui.utils.PaneSplit
import com.github.mytv.android.ui.utils.WindowLayout
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.rememberProgrammeClock
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.designsystem.Icon.Filled
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun findLiveProgrammeAt(
    programs: List<EpgProgramme>,
    timestamp: Long,
): EpgProgramme? = programs.firstOrNull { program ->
    program.startAt <= timestamp && timestamp < program.endAt
}

/** 竖屏沿用横屏的 24 小时矩阵；这里只负责分组、日期、收藏、详情和紧凑时钟。 */
@Composable
fun EpgGuidePortraitScreen(
    channelGroupListProvider: () -> ChannelGroupList,
    epgListProvider: () -> EpgList,
    initialChannelHash: Int?,
    initialPlaybackStartAt: Long?,
    onChannelSelected: (Channel) -> Unit,
    onPlaybackSelected: (Channel, EpgProgramme) -> Unit,
    onReserveSelected: (Channel, EpgProgramme) -> Unit,
    isReservedProvider: (Channel, EpgProgramme) -> Boolean,
    onBackPressed: () -> Unit,
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val settingsViewModel = settingsVM
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val channelGroupList = channelGroupListProvider()
    val epgList = epgListProvider()
    val initialSelectedDate = remember(initialPlaybackStartAt) {
        startOfLocalDay(initialPlaybackStartAt ?: System.currentTimeMillis())
    }
    var selectedDate by rememberSaveable { mutableLongStateOf(initialSelectedDate) }
    var pendingInitialChannelHash by rememberSaveable { mutableStateOf(initialChannelHash) }
    var pendingInitialPlaybackStartAt by rememberSaveable { mutableStateOf(initialPlaybackStartAt) }
    var detail by remember { mutableStateOf<Pair<Channel, EpgProgramme>?>(null) }

    val timeZone = TimeZone.getDefault()
    val availableDates by produceState(
        initialValue = listOf(initialSelectedDate),
        epgList, initialPlaybackStartAt, initialSelectedDate, timeZone, workerDispatcher,
    ) {
        value = withContext(workerDispatcher) {
            buildEpgGuideDates(
                epgList = epgList,
                initialPlaybackStartAt = initialPlaybackStartAt,
                initialSelectedDate = initialSelectedDate,
                now = System.currentTimeMillis(),
                timeZone = timeZone,
                includeSelectedDate = true,
            )
        }
    }

    val favoriteChannelList = settingsViewModel.iptvChannelFavoriteList
    val favoriteChannelNames = remember(favoriteChannelList) {
        favoriteChannelList.map { it.channel.name }.toSet()
    }
    val favoriteChannels = remember(channelGroupList, favoriteChannelNames) {
        channelGroupList.channelList.filter { favoriteChannelNames.contains(it.name) }
    }
    val hasFavorites = favoriteChannels.isNotEmpty()
    val favoritesLabel = stringResource(R.string.ui_dashboard_module_favorites)

    // -1 是收藏虚拟组，0..N-1 是真实分组，与横屏保持一致。
    var selectedGroupIdx by rememberSaveable {
        mutableIntStateOf(if (hasFavorites) -1 else 0)
    }
    val initialChannelLocation = remember(channelGroupList, pendingInitialChannelHash) {
        findInitialChannelLocation(channelGroupList, pendingInitialChannelHash)
    }
    LaunchedEffect(channelGroupList, pendingInitialChannelHash, initialChannelLocation) {
        if (pendingInitialChannelHash == null || channelGroupList.isEmpty()) return@LaunchedEffect
        if (initialChannelLocation == null) {
            pendingInitialChannelHash = null
            pendingInitialPlaybackStartAt = null
        } else if (selectedGroupIdx != initialChannelLocation.groupIndex) {
            selectedGroupIdx = initialChannelLocation.groupIndex
        }
    }
    LaunchedEffect(hasFavorites, channelGroupList) {
        if (selectedGroupIdx == -1 && !hasFavorites) selectedGroupIdx = 0
        if (selectedGroupIdx >= channelGroupList.size) selectedGroupIdx = 0
    }

    val filteredChannelGroupList = remember(
        selectedGroupIdx, channelGroupList, favoriteChannels, favoritesLabel,
    ) {
        when {
            selectedGroupIdx == -1 && favoriteChannels.isNotEmpty() -> ChannelGroupList(
                listOf(
                    ChannelGroup(
                        name = favoritesLabel,
                        channelList = ChannelList(favoriteChannels),
                    )
                )
            )
            selectedGroupIdx in channelGroupList.indices -> ChannelGroupList(
                listOf(channelGroupList[selectedGroupIdx])
            )
            else -> channelGroupList
        }
    }

    // 大屏左右两栏：节目详情不弹窗，放在右侧 400dp 栏；上下分（桌上姿态）沿用单栏 + 弹窗，对本页按单栏提供窗口布局
    val windowLayout = LocalWindowLayout.current
    val isSideBySide = isPortraitLayout() && windowLayout.split == PaneSplit.SIDE_BY_SIDE

    // 时间轴（分组、日期、节目矩阵）：各形态下都是 AdaptivePanes 的第一栏，同一个调用点，切换形态时状态不丢
    val timeline: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            PortraitEpgGroupRow(
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                channelGroupList = channelGroupList,
                hasFavorites = hasFavorites,
                favoritesLabel = favoritesLabel,
                selectedGroupIdx = selectedGroupIdx,
                onGroupSelected = { index ->
                    if (index != selectedGroupIdx) {
                        pendingInitialChannelHash = null
                        pendingInitialPlaybackStartAt = null
                    }
                    selectedGroupIdx = index
                },
            )
            PortraitEpgDateRow(
                modifier = Modifier.padding(bottom = 12.dp),
                dates = availableDates,
                selectedDate = selectedDate,
                onDateSelected = {
                    pendingInitialChannelHash = null
                    pendingInitialPlaybackStartAt = null
                    selectedDate = it
                },
            )

            MaterialSurface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                shape = dynamicCinema.shapes.hero,
                color = dynamicCinema.pageCard,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                EpgGuideCombinedGrid(
                    modifier = Modifier.fillMaxSize(),
                    channelGroupListProvider = { filteredChannelGroupList },
                    epgListProvider = { epgList },
                    selectedDateProvider = { selectedDate },
                    // 日期条由竖屏外层显示；空列表同时让初始频道行偏移保持为 0。
                    availableDatesProvider = { emptyList() },
                    favoriteChannelNamesProvider = { favoriteChannelNames },
                    initialChannelHash = pendingInitialChannelHash,
                    initialPlaybackStartAt = pendingInitialPlaybackStartAt,
                    onInitialChannelPositioned = { pendingInitialChannelHash = null },
                    onInitialProgrammePositioned = {
                        pendingInitialChannelHash = null
                        pendingInitialPlaybackStartAt = null
                    },
                    onChannelSelected = onChannelSelected,
                    onProgramSelected = { channel, programme ->
                        pendingInitialChannelHash = null
                        pendingInitialPlaybackStartAt = null
                        detail = channel to programme
                    },
                    onChannelNameSelected = { channel ->
                        pendingInitialChannelHash = null
                        pendingInitialPlaybackStartAt = null
                        val liveProgramme = epgList.match(channel, Configs.epgSourceFollowIptv)
                            ?.programmeList
                            ?.let { programs -> findLiveProgrammeAt(programs, System.currentTimeMillis()) }
                        if (liveProgramme == null) onChannelSelected(channel)
                        else detail = channel to liveProgramme
                    },
                    portraitLayout = true,
                    epgSourceFollowIptv = Configs.epgSourceFollowIptv,
                    workerDispatcher = workerDispatcher,
                )
            }
        }
    }

    AppScreen(
        header = { Text(stringResource(R.string.ui_dashboard_module_epg_guide)) },
        headerExtra = { PortraitEpgClock() },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        CompositionLocalProvider(LocalWindowLayout provides if (isSideBySide) windowLayout else WindowLayout.SINGLE) {
            // 没有详情且没有折痕时时间轴铺满；有折痕时仍按折痕分栏，右栏留空
            AdaptivePanes(
                modifier = Modifier.fillMaxSize(),
                showSecond = detail != null,
                first = timeline,
                second = {
                    // 与弹窗同一个详情组件，在右栏顶部居中
                    Box(modifier = Modifier.fillMaxSize()) {
                        detail?.let { (detailChannel, detailProgramme) ->
                            EpgGuideProgramDetail(
                                modifier = Modifier.align(Alignment.TopCenter),
                                channel = detailChannel,
                                program = detailProgramme,
                                isReserved = isReservedProvider(detailChannel, detailProgramme),
                                onPlayback = onPlaybackSelected,
                                onReserve = onReserveSelected,
                                onWatchLive = onChannelSelected,
                                onDismissRequest = { detail = null },
                            )
                        }
                    }
                },
            )
        }
    }

    if (!isSideBySide) {
        detail?.let { (detailChannel, detailProgramme) ->
            SimplePopup(
                visibleProvider = { detail != null },
                onDismissRequest = { detail = null },
                backgroundAlpha = 0.5f,
            ) {
                EpgGuideProgramDetail(
                    modifier = Modifier.align(Alignment.Center),
                    channel = detailChannel,
                    program = detailProgramme,
                    isReserved = isReservedProvider(detailChannel, detailProgramme),
                    onPlayback = onPlaybackSelected,
                    onReserve = onReserveSelected,
                    onWatchLive = onChannelSelected,
                    onDismissRequest = { detail = null },
                )
            }
        }
    }

    // 右栏显示详情时，返回先关掉详情（注册在页面之后，优先于页面返回）
    BackHandler(enabled = isSideBySide && detail != null) {
        detail = null
    }
}

private data class PortraitGroupItem(
    val index: Int,
    val label: String,
    val favorite: Boolean = false,
)

@Composable
private fun PortraitEpgGroupRow(
    modifier: Modifier = Modifier,
    channelGroupList: ChannelGroupList,
    hasFavorites: Boolean,
    favoritesLabel: String,
    selectedGroupIdx: Int,
    onGroupSelected: (Int) -> Unit,
) {
    val items = remember(channelGroupList, hasFavorites, favoritesLabel) {
        buildList {
            if (hasFavorites) add(PortraitGroupItem(-1, favoritesLabel, favorite = true))
            channelGroupList.forEachIndexed { index, group ->
                add(PortraitGroupItem(index, group.name))
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedGroupIdx, items) {
        val selectedIndex = items.indexOfFirst { it.index == selectedGroupIdx }
        if (selectedIndex >= 0) {
            listState.animateScrollToItem((selectedIndex - 1).coerceAtLeast(0))
        }
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(
            items = items,
            key = { item -> item.index },
            contentType = { "group" },
        ) { item ->
            PortraitEpgGroupChip(
                item = item,
                selected = item.index == selectedGroupIdx,
                onClick = { onGroupSelected(item.index) },
            )
        }
    }
}

@Composable
private fun PortraitEpgGroupChip(
    item: PortraitGroupItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    PortraitPressable(
        modifier = Modifier.height(40.dp),
        corners = Corners.all(12.dp),
        pressedCorners = Corners.all(12.dp),
        color = if (selected) dynamicCinema.state.selected else Color.Transparent,
        contentColor = if (selected) dynamicCinema.state.onSelected else MaterialTheme.colorScheme.onSurface,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (selected) {
                Icon(Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            } else if (item.favorite) {
                Icon(
                    imageVector = Filled.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = LocalContentColor.current.copy(alpha = 0.74f),
                )
            }
            Text(
                text = item.label,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PortraitEpgDateRow(
    modifier: Modifier = Modifier,
    dates: List<Long>,
    selectedDate: Long,
    onDateSelected: (Long) -> Unit,
) {
    val listState = rememberLazyListState()
    val selectedIndex = dates.indexOf(selectedDate)
    LaunchedEffect(selectedIndex, dates) {
        if (selectedIndex >= 0) {
            listState.animateScrollToItem((selectedIndex - 1).coerceAtLeast(0))
        }
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = dates,
            key = { date -> date },
            contentType = { "date" },
        ) { date ->
            EpgDateChip(
                date = date,
                selectedDate = selectedDate,
                onDateSelected = onDateSelected,
                compact = true,
            )
        }
    }
}

/** 只向界面发布 HH:mm；同一分钟内的时钟状态刷新不会触发这段文字重组。 */
@Composable
private fun PortraitEpgClock() {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val clock = rememberProgrammeClock()
    val timeText by remember(clock, timeFormat) {
        derivedStateOf { timeFormat.format(clock.value) }
    }
    Text(
        text = timeText,
        modifier = Modifier.padding(end = 12.dp),
        style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
    )
}
