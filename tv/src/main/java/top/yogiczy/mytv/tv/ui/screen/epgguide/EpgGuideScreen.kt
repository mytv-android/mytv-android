package top.yogiczy.mytv.tv.ui.screen.epgguide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.SimplePopup
import top.yogiczy.mytv.tv.ui.material.Surface as TvSurface
import top.yogiczy.mytv.tv.R
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import top.yogiczy.mytv.tv.ui.material.Tag
import top.yogiczy.mytv.tv.ui.material.TagDefaults
import top.yogiczy.mytv.tv.ui.material.TagSize
import top.yogiczy.mytv.tv.ui.material.ProgressBar
import top.yogiczy.mytv.tv.ui.material.ProgressBarDefaults
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.epgguide.components.EpgGuideCombinedGrid
import top.yogiczy.mytv.tv.ui.screen.epgguide.components.EpgGuideProgramDetail
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.TrackScreen
import top.yogiczy.mytv.core.util.utils.urlHost
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

internal data class InitialChannelLocation(
    val groupIndex: Int,
    val channelIndex: Int,
)

internal fun startOfLocalDay(
    timestamp: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): Long = Calendar.getInstance(timeZone).run {
    timeInMillis = timestamp
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

internal fun findInitialChannelLocation(
    channelGroupList: ChannelGroupList,
    channelHash: Int?,
): InitialChannelLocation? {
    if (channelHash == null) return null

    channelGroupList.forEachIndexed { groupIndex, group ->
        val channelIndex = group.channelList.indexOfFirst { it.hash == channelHash }
        if (channelIndex >= 0) return InitialChannelLocation(groupIndex, channelIndex)
    }
    return null
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpgGuideScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    initialChannelHash: Int? = null,
    initialPlaybackStartAt: Long? = null,
    onChannelSelected: (Channel) -> Unit = {},
    onPlaybackSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onReserveSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    isReservedProvider: (Channel, EpgProgramme) -> Boolean = { _, _ -> false },
    onBackPressed: () -> Unit = {},
) {
    TrackScreen("epgguide")
    val settingsViewModel = settingsVM
    val channelGroupList = channelGroupListProvider()
    val epgList = epgListProvider()
    val initialSelectedDate = remember(initialPlaybackStartAt) {
        startOfLocalDay(initialPlaybackStartAt ?: System.currentTimeMillis())
    }
    var selectedDate by rememberSaveable { mutableLongStateOf(initialSelectedDate) }
    var pendingInitialChannelHash by rememberSaveable { mutableStateOf(initialChannelHash) }
    var pendingInitialPlaybackStartAt by rememberSaveable { mutableStateOf(initialPlaybackStartAt) }
    var requestSidebarInitialFocus by rememberSaveable { mutableStateOf(initialChannelHash == null) }
    var focusedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }
    var previewChannel by remember { mutableStateOf<Channel?>(null) }
    var showProgramDetail by remember { mutableStateOf(false) }
    var selectedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var selectedChannel by remember { mutableStateOf<Channel?>(null) }

    val availableDates = remember(epgList, initialPlaybackStartAt, initialSelectedDate) {
        // 之前为每个 programme 都调用 Calendar.getInstance() + 5 次 set()，N=100k programme 时主要开销。
        // 改为复用同一个 Calendar 实例：仅 1 次 getInstance()，循环内只 set 字段。
        val dates = mutableSetOf<Long>()
        val cal = Calendar.getInstance()
        epgList.forEach { epg ->
            epg.programmeList.forEach { program ->
                cal.timeInMillis = program.startAt
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                dates.add(cal.timeInMillis)
            }
        }
        if (initialPlaybackStartAt != null) dates.add(initialSelectedDate)
        if (dates.isEmpty()) {
            listOf(startOfLocalDay(System.currentTimeMillis()))
        } else {
            dates.sorted()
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

    // Sidebar selection: -1 = Favorites virtual group, 0..N-1 = actual channel groups.
    // Reset on channel group list change (per repo memory: rememberSaveable must key on data source).
    var selectedGroupIdx by rememberSaveable {
        mutableIntStateOf(if (hasFavorites) -1 else 0)
    }
    val initialChannelLocation = remember(channelGroupList, pendingInitialChannelHash) {
        findInitialChannelLocation(channelGroupList, pendingInitialChannelHash)
    }
    LaunchedEffect(channelGroupList, pendingInitialChannelHash, initialChannelLocation) {
        if (pendingInitialChannelHash == null || channelGroupList.isEmpty()) return@LaunchedEffect
        if (initialChannelLocation == null) {
            // Requested channel is definitely absent after non-empty channel data — clear both
            // pending targets and fall back to sidebar initial focus.
            pendingInitialChannelHash = null
            pendingInitialPlaybackStartAt = null
            requestSidebarInitialFocus = true
        } else if (selectedGroupIdx != initialChannelLocation.groupIndex) {
            selectedGroupIdx = initialChannelLocation.groupIndex
        }
    }
    // Defensive: if favorites disappear, fall back to the first group.
    LaunchedEffect(hasFavorites, channelGroupList) {
        if (selectedGroupIdx == -1 && !hasFavorites) selectedGroupIdx = 0
        if (selectedGroupIdx >= channelGroupList.size) selectedGroupIdx = 0
    }

    // Channel groups passed down to the grid are already filtered by the sidebar selection,
    // so the grid component itself stays unchanged and just renders whatever it's given.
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

    val focusedGroupName = remember(channelGroupList, focusedChannel) {
        focusedChannel?.let { channelGroupList.channelGroup(it).name }.orEmpty()
    }
    val isFocusedFavorite = remember(focusedChannel, favoriteChannelNames) {
        focusedChannel?.name?.let(favoriteChannelNames::contains) == true
    }

    val previewLine = remember(previewChannel) {
        previewChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableUrlList.contains(line.url)
        } ?: previewChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
        } ?: previewChannel?.lineList?.firstOrNull()
    }
    val isWebViewLine = remember(previewLine) {
        previewLine?.hybridType == ChannelLine.HybridType.WebView
    }

    val player = rememberVideoPlayerState(
        hybridTypeProvider = { if (isWebViewLine) ChannelLine.HybridType.WebView else ChannelLine.HybridType.None },
    )

    LaunchedEffect(focusedChannel) {
        delay(600L)
        previewChannel = focusedChannel
    }

    LaunchedEffect(previewLine) {
        if (previewLine != null) {
            player.prepare(previewLine)
        }
    }

    // No toolbar — time is shown inside the hero section
    AppScreen(
        modifier = modifier,
        header = null,
        canBack = true,
        enableTopBarHidden = false,
        onBackPressed = onBackPressed,
    ) { _ ->
        // Sidebar-first layout (see Google TV Freeplay EPG reference):
        //   ┌─ Sidebar (groups) ─┬─ Main column (hero + date bar + grid) ─┐
        //   │ Favorites          │ Hero (info + preview)                  │
        //   │ Group 1*           │ Date chips (compact)                   │
        //   │ Group 2            │ EPG grid (filtered by selected group)  │
        //   │ ...                │                                         │
        //   └────────────────────┴─────────────────────────────────────────┘
        // Gradient overlay sits on top of the existing AppThemeWrapper background
        // to give the screen the same "vignette" feel shown in the reference.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.scrim.copy(alpha = 0.24f),
                            Color.Transparent,
                            MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f),
                        )
                    )
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ── Left sidebar: channel groups + favorites virtual group ──
                EpgGroupSidebar(
                    modifier = Modifier
                        .width(160.dp)
                        .fillMaxHeight(),
                    channelGroupList = channelGroupList,
                    hasFavorites = hasFavorites,
                    favoritesLabel = favoritesLabel,
                    selectedGroupIdx = selectedGroupIdx,
                    requestInitialFocus = requestSidebarInitialFocus,
                    onGroupFocused = { selectedGroupIdx = it },
                )

                // ── Main column: hero, date filter bar, EPG grid ──
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HeroSection(
                        channel = focusedChannel,
                        program = focusedProgram,
                        groupName = focusedGroupName,
                        isFavorite = isFocusedFavorite,
                        onPrimaryAction = { focusedChannel?.let(onChannelSelected) },
                        previewContent = {
                            if (focusedChannel == null || previewLine == null) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ui_epg_guide_select_program),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                val line = previewLine
                                VideoPlayerScreen(
                                    state = player,
                                    forceTextureView = false,
                                    lineProvider = { line },
                                )
                            }
                        },
                    )

                    MaterialSurface(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                        tonalElevation = 0.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
                        ),
                    ) {
                        EpgGuideCombinedGrid(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 14.dp),
                            channelGroupListProvider = { filteredChannelGroupList },
                            epgListProvider = { epgList },
                            selectedDateProvider = { selectedDate },
                            availableDatesProvider = { availableDates },
                            onDateSelected = { selectedDate = it },
                            favoriteChannelNamesProvider = { favoriteChannelNames },
                            initialFocusedChannelHash = pendingInitialChannelHash,
                            initialPlaybackStartAt = pendingInitialPlaybackStartAt,
                            onInitialChannelFocused = { pendingInitialChannelHash = null },
                            onInitialProgrammeFocused = {
                                pendingInitialChannelHash = null
                                pendingInitialPlaybackStartAt = null
                            },
                            onChannelSelected = onChannelSelected,
                            onProgramFocused = { channel, program ->
                                focusedChannel = channel
                                focusedProgram = program
                            },
                            onProgramSelected = { channel, program ->
                                selectedChannel = channel
                                selectedProgram = program
                                showProgramDetail = true
                            },
                            updateTopBarVisibility = { },
                        )
                    }
                }
            }
        }
    }

    if (showProgramDetail && selectedProgram != null) {
        SimplePopup(
            visibleProvider = { showProgramDetail && selectedProgram != null },
            onDismissRequest = { showProgramDetail = false },
            backgroundAlpha = 0.5f,
        ) {
            val detailChannel = selectedChannel
            val detailProgram = selectedProgram
            EpgGuideProgramDetail(
                modifier = Modifier.align(Alignment.Center),
                channel = detailChannel,
                program = detailProgram,
                isReserved = if (detailChannel != null && detailProgram != null) {
                    isReservedProvider(detailChannel, detailProgram)
                } else {
                    false
                },
                onPlayback = onPlaybackSelected,
                onReserve = onReserveSelected,
                onWatchLive = { ch -> onChannelSelected(ch) },
                onDismissRequest = { showProgramDetail = false }
            )
        }
    }
}

/**
 * Hero section — the expressive focal point of the screen.
 *
 * Layout (landscape TV, one hero moment per screen per M3 Expressive):
 * ┌──────────────────────────────────────┬──────────────────┐
 * │ 节目单 · HH:mm:ss                     │                  │
 * │ [分组] [收藏]                         │                  │
 * │ 频道名                                │   16:9 预览      │
 * │ 节目标题 (hero, emphasized, Bold)     │                  │
 * │ 描述…                                 │                  │
 * │ [时段 chip] [源 chip]     [▶ 立即观看] │                  │
 * └──────────────────────────────────────┴──────────────────┘
 *
 * The preview card uses fillMaxHeight + aspectRatio(16/9) so it anchors off the
 * hero's height (keeping the row tidy); the info column takes the remaining width
 * via weight(1f).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroSection(
    channel: Channel?,
    program: EpgProgramme?,
    groupName: String,
    isFavorite: Boolean,
    onPrimaryAction: () -> Unit,
    previewContent: @Composable () -> Unit,
) {
    // Height kept at 200dp so the EPG grid below gets adequate room on ~540dp TV.
    // Previous 280dp starved EpgGuideCombinedGrid (TimeHeader + rows need ≥200dp).
    // EPG hero uses content role (below Dashboard hero intensity).
    val dynamicCinema = LocalDynamicCinemaTokens.current

    MaterialSurface(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = dynamicCinema.surfaces.content.copy(alpha = 0.7f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EpgHeroInfo(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                channel = channel,
                program = program,
                groupName = groupName,
                isFavorite = isFavorite,
                onPrimaryAction = onPrimaryAction,
            )

            // Preview anchors to hero height → 16:9 keeps width predictable.
            EpgPreviewCard(
                modifier = Modifier.fillMaxHeight(),
                content = previewContent,
            )
        }
    }
}

/** Live clock shown in the hero meta strip. Updates once per second. */
@Composable
private fun LiveClock(
    modifier: Modifier = Modifier,
) {
    val timeFormatter = remember {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }
    var currentTime by remember {
        mutableStateOf(timeFormatter.format(System.currentTimeMillis()))
    }

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000L)
            currentTime = timeFormatter.format(System.currentTimeMillis())
        }
    }

    Text(
        text = currentTime,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun EpgPreviewCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    MaterialSurface(
        modifier = modifier
            .aspectRatio(16f / 9f),
        // 20dp (large increased) nests cleanly inside the 28dp hero container.
        shape = RoundedCornerShape(20.dp),
        color = Color.Black,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

/**
 * Left-side editorial column inside the hero section.
 * Uses emphasized type for the programme title (single hero moment per screen).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpgHeroInfo(
    modifier: Modifier = Modifier,
    channel: Channel?,
    program: EpgProgramme?,
    groupName: String,
    isFavorite: Boolean,
    onPrimaryAction: () -> Unit,
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Top meta strip — section label · live clock
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.ui_dashboard_module_epg_guide),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            LiveClock()
        }

        // Tag row — only render when meaningful (no empty gaps on first load)
        if (groupName.isNotBlank() || isFavorite) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (groupName.isNotBlank()) {
                    Tag(
                        text = groupName,
                        size = TagSize.Large,
                        colors = TagDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }
                if (isFavorite) {
                    Tag(
                        imageVector = Filled.Favorite,
                        size = TagSize.Large,
                        colors = TagDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                    )
                }
            }
        }

        // Channel name
        Text(
            text = channel?.name ?: stringResource(R.string.ui_dashboard_module_epg_guide),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        // Programme title — the single hero moment on this screen.
        // titleLargeEmphasized (was headlineMediumEmphasized) keeps the hero feel
        // while fitting the tighter 200dp hero without clipping.
        Text(
            text = program?.title ?: stringResource(R.string.ui_epg_guide_select_program),
            style = MaterialTheme.typography.titleLargeEmphasized,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        // Description — single line in the compact hero so it never pushes the
        // action row out of view.
        if (!program?.description.isNullOrBlank()) {
            Text(
                text = program!!.description!!,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Live progress bar — subtle hint that this programme is airing now.
        if (program != null && program.isLive()) {
            ProgressBar(
                progress = program.progress(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                colors = ProgressBarDefaults.colors(
                    barColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                    progressColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Meta + primary action
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            program?.let {
                HeroMetaChip(
                    text = "${timeFormat.format(it.startAt)} – ${timeFormat.format(it.endAt)}",
                )
            }
            if (channel != null && channel.lineList.size > 1) {
                HeroMetaChip(
                    text = stringResource(R.string.ui_epg_guide_stream_count, channel.lineList.size),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            if (channel != null) {
                PlayPrimaryButton(onClick = onPrimaryAction)
            }
        }
    }
}

/**
 * The only visible primary button on the screen.
 *
 * Shape morph choreography (M3 Expressive — shape on interaction states):
 *   rest    → RoundedCornerShape(24dp)   — familiar, reads as a standard primary action
 *   focus   → MaterialShapes.Pill         — hero-action identity snaps in on focus travel
 *   pressed → MaterialShapes.Cookie9Sided — brief expressive delight on click
 *
 * Color also shifts primaryContainer → primary on focus so the focus ring and the
 * shape morph land together (double-channel affordance for 10-foot TV viewing).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayPrimaryButton(
    onClick: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    TvSurface(
        onSelect = onClick,
        isFocusable = true,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        focusedColor = MaterialTheme.colorScheme.primary,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(24.dp),
        focusedShape = MaterialShapes.Pill.toShape(),
        pressedShape = MaterialShapes.Cookie9Sided.toShape(),
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = 0.dp,
        focusedShadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.ui_epg_guide_play_now),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun HeroMetaChip(
    text: String,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    MaterialSurface(
        shape = MaterialTheme.shapes.medium,
        color = dynamicCinema.surfaces.contentHigh.copy(alpha = 0.7f),
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Vertical group sidebar — primary navigation for filtering the EPG grid.
 *
 * Mirrors the Google TV Freeplay EPG reference: a full-height rail where
 * the active group renders as a high-contrast pill (inverseSurface) and
 * other items stay tonal/transparent. Focus automatically updates the
 * selection so the grid content tracks the user's traversal.
 */
@Composable
private fun EpgGroupSidebar(
    modifier: Modifier = Modifier,
    channelGroupList: ChannelGroupList,
    hasFavorites: Boolean,
    favoritesLabel: String,
    selectedGroupIdx: Int,
    requestInitialFocus: Boolean,
    onGroupFocused: (Int) -> Unit,
) {
    // Precompute the displayable item list so the LazyColumn stays stable.
    data class SidebarItem(val index: Int, val label: String, val icon: ImageVector?)

    val favoriteIcon = Filled.Favorite
    val items = remember(channelGroupList, hasFavorites, favoritesLabel) {
        buildList {
            if (hasFavorites) add(SidebarItem(-1, favoritesLabel, favoriteIcon))
            channelGroupList.forEachIndexed { idx, group ->
                add(SidebarItem(idx, group.name, null))
            }
        }
    }

    val initialIndex = remember(items, selectedGroupIdx) {
        items.indexOfFirst { it.index == selectedGroupIdx }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)

    MaterialSurface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.55f),
        tonalElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f),
        ),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> item.index },
            ) { listIndex, item ->
                EpgGroupSidebarItem(
                    // Screen-level initial focus lives on the sidebar's first item to match
                    // the reference design. Keyed by channel group hash so it fires once per
                    // data-source load, not on every group selection change.
                    modifier = if (requestInitialFocus && listIndex == 0) {
                        Modifier.focusOnLaunched()
                    } else {
                        Modifier
                    },
                    text = item.label,
                    leadingIcon = item.icon,
                    isSelected = item.index == selectedGroupIdx,
                    onFocused = { onGroupFocused(item.index) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpgGroupSidebarItem(
    modifier: Modifier = Modifier,
    text: String,
    leadingIcon: ImageVector?,
    isSelected: Boolean,
    onFocused: () -> Unit,
) {
    // Selected state uses inverseSurface + border to mirror the "white pill" in the reference —
    // a theme-aware way to get a light pill in dark theme and dark pill in light theme.
    // Border added as a non-color-only cue for selected state.
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val restColor = if (isSelected) MaterialTheme.colorScheme.inverseSurface else Color.Transparent
    val restContent = if (isSelected) {
        MaterialTheme.colorScheme.inverseOnSurface
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val selectedBorder = if (isSelected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    } else {
        null
    }

    TvSurface(
        modifier = modifier
            .fillMaxWidth(),
        onSelect = onFocused,
        isFocusable = true,
        color = restColor,
        contentColor = restContent,
        focusedColor = MaterialTheme.colorScheme.inverseSurface,
        focusedContentColor = MaterialTheme.colorScheme.inverseOnSurface,
        border = selectedBorder,
        shape = RoundedCornerShape(24.dp),
        focusedShape = RoundedCornerShape(24.dp),
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = 0.dp,
        focusedShadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun EpgGuideScreenPreview() {
    MyTvTheme {
        EpgGuideScreen(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
        )
    }
}