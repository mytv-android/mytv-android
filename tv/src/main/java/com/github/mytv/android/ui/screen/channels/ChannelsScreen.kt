package com.github.mytv.android.ui.screen.channels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionList
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.channels.components.ChannelsCardDecor
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGrid
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGroupList
import com.github.mytv.android.ui.screen.channels.components.ChannelsFusionActions
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsTextEditDialog
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.channelline.ChannelLineScreen
import com.github.mytv.android.ui.screensold.iptvsource.IptvSourceScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FusionIntents
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.FusionNavigation
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.tryRequestFocus
import androidx.compose.runtime.mutableStateOf
import com.github.mytv.android.ui.screen.components.PasswordDialog
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelBrowser
import com.github.mytv.android.ui.screen.components.portrait.PortraitChipRow

@Composable
fun ChannelsScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    // 参数二是用户点选时所在的分组名，播放器据此在同一个分组里换台
    onChannelSelected: (Channel, String) -> Unit = { _, _ -> },
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    onBackPressed: () -> Unit = {},
    currentPlayingChannelProvider: () -> Channel? = { null },
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    // 频道融合：顶栏「新建融合频道」、末尾「融合频道」分组、选画面 / 选声音、融合分组里长按管理。
    // 只有首页「全部频道」打开；多画面复用这个页面选台，不出现
    fusionEnabled: Boolean = false,
) {
    TrackScreen("channels")
    var currentChannelGroupIdx by rememberSaveable { mutableIntStateOf(0) }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingGroup by remember { mutableStateOf<ChannelGroup?>(null) }

    // ───── 频道融合（fusionEnabled 为假时下面全是空值，页面与原来一样） ─────
    val context = LocalContext.current
    val settingsViewModel = settingsVM
    val coroutineScope = rememberCoroutineScope()
    val popupManager = LocalPopupManager.current
    val isPortrait = isPortraitLayout()

    // 选择模式放在进程级的 ChannelsFusionBridge：播放器发来的 Intent 会让导航重建这个页面
    val pick = if (fusionEnabled) ChannelsFusionBridge.pick else null
    val fusionList = if (fusionEnabled) settingsViewModel.iptvChannelFusionList else ChannelFusionList()
    val fusionChannels = remember(fusionList) { ChannelList(fusionList.map { FusionListOps.toDisplayChannel(it) }) }
    val fusionById = remember(fusionList) { fusionList.associateBy { it.id } }
    val fusionGroupName = stringResource(R.string.ui_fusion_group)
    // 主进程只知道上次播的是哪个台（播放器写的），正在播的融合频道按 id 比，不按台名
    val playingFusionId = if (fusionEnabled) FusionListOps.fusionIdOf(settingsViewModel.iptvChannelLastPlay) else null

    // 选择模式预览别的订阅源：先读缓存，没有缓存才加载一次；不切换当前源
    val previewSource = pick?.previewSource
    var previewLoaded by remember { mutableStateOf<Pair<IptvSource, ChannelGroupList>?>(null) }
    LaunchedEffect(previewSource) {
        if (previewSource == null || previewLoaded?.first == previewSource) return@LaunchedEffect
        val catalog = try {
            IptvSourceLoader.loadCachedChannelGroupList(previewSource)
                ?: IptvSourceLoader.loadChannelGroupList(previewSource, Configs.iptvSourceCacheTime)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Snackbar.show(context.getString(R.string.ui_fusion_preview_load_failed, previewSource.name))
            ChannelGroupList()
        }
        previewLoaded = previewSource to catalog
    }
    val previewCatalog = previewLoaded?.takeIf { it.first == previewSource }?.second
    val previewLoading = previewSource != null && previewCatalog == null

    // 普通模式：当前源的分组 + 末尾「融合频道」（列表为空时不显示）；选择模式：预览源的分组，没有「融合频道」
    val normalFusionGroups: ChannelGroupList? = if (fusionEnabled && pick == null) {
        val catalog = channelGroupListProvider()
        remember(catalog, fusionChannels, fusionGroupName) {
            if (fusionChannels.isEmpty()) catalog
            else ChannelGroupList(catalog + ChannelGroup(name = fusionGroupName, channelList = fusionChannels))
        }
    } else null
    val pickGroups: ChannelGroupList? = when {
        pick == null -> null
        previewSource == null -> channelGroupListProvider()
        else -> previewCatalog ?: ChannelGroupList()
    }
    // null = 不开融合，沿用 channelGroupListProvider
    val fusionGroupList = pickGroups ?: normalFusionGroups
    val groupListProvider: () -> ChannelGroupList = remember(fusionGroupList, channelGroupListProvider) {
        val groups = fusionGroupList ?: return@remember channelGroupListProvider
        val provider: () -> ChannelGroupList = { groups }
        provider
    }

    val groupIdx = pick?.groupIdx ?: currentChannelGroupIdx
    val currentChannelGroup = remember(groupIdx, fusionGroupList) {
        groupListProvider().getOrElse(groupIdx) { ChannelGroup() }
    }
    val fusionGroupIdx = if (normalFusionGroups != null && fusionChannels.isNotEmpty()) normalFusionGroups.lastIndex else -1
    val isFusionGroup = fusionGroupIdx >= 0 && groupIdx == fusionGroupIdx

    val gridState = rememberLazyGridState()
    // 电视：按融合频道 id（其它卡片按 hash）给卡片挂 FocusRequester，回分组、关抽屉后把焦点交给指定卡片
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var pendingFocus by remember { mutableStateOf<ChannelsFocusTarget?>(null) }
    val latestChannelList by rememberUpdatedState(currentChannelGroup.channelList)
    var lineTarget by remember { mutableStateOf<FusionLineTarget?>(null) }
    var sourceListVisible by remember { mutableStateOf(false) }
    val sourceButtonFocusRequester = remember { FocusRequester() }
    var actionTargetId by remember { mutableStateOf<String?>(null) }
    var deleteConfirmId by remember { mutableStateOf<String?>(null) }
    var renameId by remember { mutableStateOf<String?>(null) }

    fun cardKey(channel: Channel): String = FusionListOps.fusionIdOf(channel) ?: channel.hash.toString()

    fun cardFocusRequester(key: String): FocusRequester = cardFocusRequesters.getOrPut(key) { FocusRequester() }

    fun selectGroupIdx(index: Int) {
        val current = ChannelsFusionBridge.pick
        if (fusionEnabled && current != null) {
            ChannelsFusionBridge.pick = current.copy(groupIdx = index)
        } else {
            currentChannelGroupIdx = index
        }
    }

    fun openActions(fusionId: String) {
        // 电视：抽屉关掉后焦点回到这张卡片（与收藏页长按同一套 PopupManager 交接）
        if (!isPortrait) popupManager.push(cardFocusRequester(fusionId), true)
        actionTargetId = fusionId
    }

    fun applyPickResult(result: FusionPickResult) {
        val before = ChannelsFusionBridge.pick
        val after = result.pick
        ChannelsFusionBridge.pick = after
        lineTarget = null
        sourceListVisible = false
        val focusId = result.focusFusionId
        if (focusId != null) {
            // 回普通模式的「融合频道」分组：排在当前源分组后面
            currentChannelGroupIdx =
                if (settingsViewModel.iptvChannelFusionList.isNotEmpty()) channelGroupListProvider().size else 0
            val drawerId = result.drawerFusionId
            if (drawerId != null) {
                // 重新打开长按抽屉：只把卡片滚出来，焦点由抽屉接走，关掉后 PopupManager 还给这张卡片
                pendingFocus = ChannelsFocusTarget(focusId, 0, requestFocus = false)
                openActions(drawerId)
            } else {
                pendingFocus = ChannelsFocusTarget(focusId, 0)
            }
            return
        }
        // 网格没换（选画面 ↔ 选声音、校准页返回）焦点留在原处；换了就交给第一张卡片
        val gridKept = before != null && after != null &&
            before.previewSource == after.previewSource && before.groupIdx == after.groupIdx
        if (!gridKept) pendingFocus = ChannelsFocusTarget(null, 0)
    }

    fun setPreviewSource(source: IptvSource) {
        val current = ChannelsFusionBridge.pick ?: return
        val currentSource = Configs.iptvSourceCurrent
        val preview = source.takeUnless { it.name == currentSource.name && it.url == currentSource.url }
        if (preview == current.previewSource) return
        // 只换预览的源；焦点留在顶栏「订阅源」按钮（竖屏是筛选条）
        ChannelsFusionBridge.pick = current.copy(previewSource = preview, groupIdx = 0)
    }

    fun blockText(block: FusionLineBlock): String = context.getString(
        when (block) {
            FusionLineBlock.Web -> R.string.ui_fusion_block_web
            FusionLineBlock.AsVideo -> R.string.ui_fusion_block_as_video
        }
    )

    fun staleText(fusion: ChannelFusion): String? = when {
        fusion.video.missing -> context.getString(R.string.ui_fusion_stale_video, fusion.video.iptvSourceName)
        fusion.audio.missing -> context.getString(R.string.ui_fusion_stale_audio, fusion.audio.iptvSourceName)
        else -> null
    }

    /**
     * 选好了一路（台 + 线路）：新建的画面 → 进选声音；新建的声音 → 生成草稿交给播放器校准；
     * 换来源 → 用换好的融合频道打开校准页（保存才覆盖存储）。
     */
    fun commitPick(current: FusionPick, channel: Channel, groupName: String, line: ChannelLine) {
        val currentSource = Configs.iptvSourceCurrent
        val side = FusionPickOps.sideOf(
            source = current.previewSource ?: currentSource,
            isCurrentSource = current.previewSource == null,
            groupName = groupName,
            channel = channel,
            line = line,
        )
        val replaceId = current.replaceId
        if (replaceId != null) {
            val stored = FusionListOps.find(settingsViewModel.iptvChannelFusionList, replaceId)
            if (stored == null) {
                Snackbar.show(context.getString(R.string.ui_fusion_calib_missing))
                applyPickResult(FusionPickResult(null))
                return
            }
            context.startActivity(
                FusionIntents.calibrateSavedIntent(
                    context, replaceId, FusionPickOps.replaced(stored, current.stage, side),
                )
            )
            return
        }
        when (current.stage) {
            FusionPickStage.Video -> ChannelsFusionBridge.pick = FusionPickOps.pickedVideo(current, side)
            FusionPickStage.Audio -> {
                val video = current.video ?: return
                val draft = ChannelFusion(id = FusionListOps.newId(), video = video, audio = side, audioOffsetMs = 0)
                // 播放器保存后草稿 id 出现在融合列表里，频道页据此回到「融合频道」分组
                ChannelsFusionBridge.pick = current.copy(draftId = draft.id)
                context.startActivity(FusionIntents.calibrateNewIntent(context, draft))
            }
        }
    }

    fun pickChannel(current: FusionPick, channel: Channel, groupName: String) {
        val block = FusionPickOps.channelBlock(channel, current)
        if (block != null) {
            Snackbar.show(context.getString(R.string.ui_fusion_cannot_pick, blockText(block)))
            return
        }
        val lines = channel.lineList
        if (lines.size == 1) {
            commitPick(current, channel, groupName, lines.first())
        } else if (lines.size > 1) {
            // 多线路的台（聚合里常见）用现有线路面板选线路，不能选的那几条置灰
            if (!isPortrait) popupManager.push(cardFocusRequester(cardKey(channel)), true)
            lineTarget = FusionLineTarget(channel, groupName)
        }
    }

    fun playFusion(fusionId: String) {
        coroutineScope.launch {
            val fusion = FusionListOps.find(settingsViewModel.iptvChannelFusionList, fusionId) ?: return@launch
            // 每一路先在自己的订阅源里找（当前源用当前目录，别的源读缓存），找不到用快照；有变化写回
            val resolved = FusionListOps.resolve(
                fusion = fusion,
                currentSource = Configs.iptvSourceCurrent,
                currentCatalog = channelGroupListProvider(),
                sources = Configs.iptvSourceList,
                loadCached = IptvSourceLoader::loadCachedChannelGroupList,
            )
            if (resolved != fusion) {
                val list = settingsViewModel.iptvChannelFusionList
                val updated = FusionListOps.update(list, resolved)
                if (updated !== list) settingsViewModel.iptvChannelFusionList = updated
            }
            onChannelSelected(FusionListOps.toDisplayChannel(resolved), currentChannelGroup.name)
        }
    }

    fun selectCard(channel: Channel) {
        val current = ChannelsFusionBridge.pick
        val fusionId = FusionListOps.fusionIdOf(channel)
        when {
            // 选择模式：确认就是选中，不播放
            current != null -> pickChannel(current, channel, currentChannelGroup.name)
            fusionId != null -> playFusion(fusionId)
            else -> onChannelSelected(channel, currentChannelGroup.name)
        }
    }

    fun handleBack() {
        val current = ChannelsFusionBridge.pick
        if (current == null) {
            onBackPressed()
        } else {
            applyPickResult(FusionPickOps.back(current))
        }
    }

    if (fusionEnabled) {
        // 离开频道页（返回、去别的页面）结束选择模式；为播放器发来的 Intent 重建页面时不算。
        // 重建时新旧两个页面会同时在组合里（导航过渡），只有最后组合起来的那个（owner）处理导航
        val owner = remember { Any() }
        DisposableEffect(owner) {
            ChannelsFusionBridge.owner = owner
            onDispose {
                if (ChannelsFusionBridge.owner === owner && ChannelsFusionBridge.pending == null) {
                    ChannelsFusionBridge.owner = null
                    ChannelsFusionBridge.pick = null
                }
            }
        }

        // 播放器发来的导航（MainActivity 放进 ChannelsFusionBridge）
        val pendingNavigation = ChannelsFusionBridge.pending
        LaunchedEffect(pendingNavigation) {
            if (ChannelsFusionBridge.owner !== owner) return@LaunchedEffect
            val navigation = ChannelsFusionBridge.consume() ?: return@LaunchedEffect
            applyPickResult(FusionPickOps.navigate(ChannelsFusionBridge.pick, navigation))
            if (navigation is FusionNavigation.FusionGroup && navigation.saved) {
                Snackbar.show(context.getString(R.string.ui_fusion_calib_saved_offset))
            }
        }

        // 新建：播放器里「保存为融合频道」后留在全屏，频道页看到草稿进了列表就退出选择模式，停在「融合频道」分组
        val draftId = pick?.draftId
        LaunchedEffect(draftId, fusionList) {
            if (ChannelsFusionBridge.owner !== owner) return@LaunchedEffect
            if (draftId != null && fusionList.any { it.id == draftId }) {
                applyPickResult(FusionPickResult(null, focusFusionId = draftId))
            }
        }

        LaunchedEffect(pendingFocus) {
            val target = pendingFocus ?: return@LaunchedEffect
            // 等分组切换、网格换完内容（网格自己会先滚回顶部）
            withFrameNanos { }
            val channels = latestChannelList
            if (!isPortrait && channels.isNotEmpty()) {
                val index = target.fusionId
                    ?.let { id -> channels.indexOfFirst { FusionListOps.fusionIdOf(it) == id } }
                    ?.takeIf { it >= 0 }
                    ?: target.fallbackIndex.coerceIn(0, channels.lastIndex)
                gridState.scrollToItem(index)
                if (target.requestFocus) {
                    withFrameNanos { }
                    cardFocusRequester(cardKey(channels[index])).tryRequestFocus()
                }
            }
            if (pendingFocus === target) pendingFocus = null
        }
    }

    // 卡片 / 竖屏行的附加显示：选择模式写不能选的原因、线路数；「融合频道」分组写失效、「融合」角标、正在播放
    fun pickDecor(current: FusionPick, channel: Channel): ChannelsCardDecor? {
        val block = FusionPickOps.channelBlock(channel, current)
        val lineCount = channel.lineList.size
        return when {
            block != null -> ChannelsCardDecor(subtitle = blockText(block), disabled = true)
            lineCount > 1 -> ChannelsCardDecor(
                subtitle = context.getString(
                    if (FusionPickOps.containsVideoLine(channel, current)) R.string.ui_fusion_line_count_other
                    else R.string.ui_fusion_line_count,
                    lineCount,
                )
            )

            else -> null
        }
    }

    fun fusionDecor(channel: Channel): ChannelsCardDecor? {
        val fusion = FusionListOps.fusionIdOf(channel)?.let { fusionById[it] } ?: return null
        val stale = staleText(fusion)
        return ChannelsCardDecor(
            // 竖屏行第二行写声音来自哪个台；电视卡片照常显示（画面源的）节目单
            subtitle = stale
                ?: if (isPortrait) context.getString(R.string.ui_fusion_quickop_audio, fusion.audio.channel.name)
                else null,
            fusionTag = stale == null,
            stale = stale != null,
            playing = fusion.id == playingFusionId,
        )
    }

    val cardDecorProvider: ((Channel) -> ChannelsCardDecor?)? = when {
        pick != null -> {
            { channel: Channel -> pickDecor(pick, channel) }
        }

        isFusionGroup -> ::fusionDecor
        else -> null
    }

    val cardSelected: (Channel) -> Unit = if (fusionEnabled) {
        ::selectCard
    } else {
        { channel -> onChannelSelected(channel, currentChannelGroup.name) }
    }
    // 选择模式里长按不做事；「融合频道」分组里长按出管理抽屉；其它分组照旧（收藏）
    val fusionLongPress: (Channel) -> Unit = { channel ->
        val id = FusionListOps.fusionIdOf(channel)
        if (ChannelsFusionBridge.pick == null && id != null) openActions(id)
    }
    val fusionBack: () -> Unit = { handleBack() }

    val pickTitle: String? = when {
        pick == null -> null
        pick.replaceId != null -> stringResource(
            if (pick.stage == FusionPickStage.Video) R.string.ui_fusion_replace_video
            else R.string.ui_fusion_calib_swap_saved
        )

        pick.stage == FusionPickStage.Video -> stringResource(
            if (isPortrait) R.string.ui_fusion_pick_video_short else R.string.ui_fusion_pick_video
        )

        else -> stringResource(if (isPortrait) R.string.ui_fusion_pick_audio_short else R.string.ui_fusion_pick_audio)
    }
    val pickSubtitle: String? = when {
        pick == null -> null
        pick.stage == FusionPickStage.Audio -> pick.video?.let {
            stringResource(R.string.ui_fusion_pick_video_subtitle, it.channel.name, it.iptvSourceName)
        }

        pick.replaceId != null -> fusionById[pick.replaceId]?.let {
            stringResource(R.string.ui_fusion_pick_audio_keep, it.audio.channel.name)
        }

        isPortrait -> stringResource(R.string.ui_fusion_pick_step1)
        else -> null
    }

    // 顶栏：普通模式「新建融合频道」；选择模式「订阅源：xxx」（只换预览的源）。同一个按钮，切换时焦点不丢
    val fusionHeaderExtra: @Composable () -> Unit = {
        val shownSource = previewSource ?: settingsViewModel.iptvSourceCurrent
        AppScaffoldHeaderBtn(
            modifier = Modifier.focusRequester(sourceButtonFocusRequester),
            title = if (pick == null) {
                stringResource(R.string.ui_fusion_new)
            } else {
                stringResource(
                    if (shownSource.isAggregate) R.string.ui_fusion_preview_source_aggregate
                    else R.string.ui_fusion_preview_source,
                    shownSource.name,
                )
            },
            imageVector = if (pick == null) Outlined.Add else Outlined.Subscriptions,
            loading = previewLoading,
            onSelect = {
                if (ChannelsFusionBridge.pick == null) {
                    applyPickResult(FusionPickResult(FusionPickOps.startNew()))
                } else {
                    if (!isPortrait) popupManager.push(sourceButtonFocusRequester, true)
                    sourceListVisible = true
                }
            },
        )
    }
    // 竖屏选择模式：分组筛选条上方加一条订阅源筛选条（只换预览的源）
    val sourceChips: @Composable () -> Unit = {
        val sources = settingsViewModel.iptvSourceList
        PortraitChipRow(
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
            labels = sources.map { it.name },
            selectedIndex = sources.indexOf(previewSource ?: settingsViewModel.iptvSourceCurrent),
            onSelect = { index -> sources.getOrNull(index)?.let { setPreviewSource(it) } },
        )
    }

    AppScreen(
        modifier = modifier,
        header = {
            if (pickTitle == null) {
                Text(stringResource(R.string.ui_dashboard_module_all_channels))
            } else {
                ChannelsFusionPickHeader(title = pickTitle, subtitle = pickSubtitle)
            }
        },
        headerExtra = if (fusionEnabled && !(isPortrait && pick != null)) fusionHeaderExtra else null,
        canBack = true,
        enableTopBarHidden = true,
        onBackPressed = if (fusionEnabled) fusionBack else onBackPressed,
    ) { updateTopBarVisibility ->
        if (isPortraitLayout()) {
            val groupList = groupListProvider()
            PortraitChannelBrowser(
                modifier = Modifier.fillMaxSize(),
                groupLabels = groupList.map { group ->
                    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_SUFFIX_PATTERN)) {
                        group.name.substringBeforeLast("_")
                    } else {
                        group.name
                    }
                },
                selectedGroupIndex = groupIdx,
                onGroupSelected = { index ->
                    val group = groupList[index]
                    // 与横屏 onChannelGroupSelected 相同的加密判断
                    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_SUFFIX_PATTERN)) {
                        pendingGroup = group
                        showPasswordDialog = true
                    } else {
                        selectGroupIdx(index)
                    }
                },
                channels = currentChannelGroup.channelList,
                epgListProvider = epgListProvider,
                scrollTargetName = currentPlayingChannelProvider()?.name,
                isSelected = { it.name == currentPlayingChannelProvider()?.name },
                isFavorite = { channel -> channelFavoriteListProvider().any { it.channel.name == channel.name } },
                onChannelClick = cardSelected,
                onChannelLongClick = if (pick != null || isFusionGroup) fusionLongPress else onChannelFavoriteToggle,
                topContent = if (pick != null) sourceChips else null,
                decorProvider = cardDecorProvider,
            )
        } else {
            Column(
                modifier = Modifier.padding(top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ChannelsChannelGroupList(
                    channelGroupListProvider = groupListProvider,
                    currentChannelGroupProvider = { currentChannelGroup },
                    onChannelGroupSelected = { group ->
                        if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_SUFFIX_PATTERN)) {
                            pendingGroup = group
                            showPasswordDialog = true
                        } else {
                            selectGroupIdx(groupListProvider().indexOf(group))
                        }
                    },
                )

                ChannelsChannelGrid(
                    channelListProvider = { currentChannelGroup.channelList },
                    onChannelSelected = cardSelected,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                    updateTopBarVisibility = updateTopBarVisibility,
                    currentPlayingChannelProvider = currentPlayingChannelProvider,
                    favoriteChannelNameListProvider = {
                        channelFavoriteListProvider().map { it.channel.name }
                    },
                    onChannelLongSelected = if (pick != null || isFusionGroup) fusionLongPress else null,
                    // 融合：只在切换模式、预览源、分组时回到顶部，融合列表变了（删除、改名）不跳
                    scrollResetKey = if (fusionEnabled) {
                        listOf(pick == null, previewSource?.name, previewSource?.url, groupIdx)
                    } else null,
                    gridState = gridState,
                    itemFocusRequesterProvider = if (fusionEnabled) {
                        { channel: Channel -> cardFocusRequester(cardKey(channel)) }
                    } else null,
                    cardDecorProvider = cardDecorProvider,
                )
            }
        }

        if (showPasswordDialog) {
            PasswordDialog(
                onConfirm = {
                    pendingGroup?.let {
                        selectGroupIdx(groupListProvider().indexOf(it))
                    }
                    showPasswordDialog = false
                },
                onDismiss = {
                    showPasswordDialog = false
                    pendingGroup = null
                },
                password = pendingGroup?.name?.substringAfterLast("_") ?: "",
            )
        }
    }

    if (fusionEnabled) {
        // 选择模式「订阅源」：现有订阅源列表，选中只换预览的源
        SimplePopup(
            visibleProvider = { sourceListVisible && pick != null },
            onDismissRequest = { sourceListVisible = false },
        ) {
            IptvSourceScreen(
                currentIptvSourceProvider = {
                    ChannelsFusionBridge.pick?.previewSource ?: settingsViewModel.iptvSourceCurrent
                },
                iptvSourceListProvider = { settingsViewModel.iptvSourceList },
                onIptvSourceChanged = { source ->
                    sourceListVisible = false
                    setPreviewSource(source)
                },
                refresh = { settingsViewModel.iptvSourceList = Configs.iptvSourceList },
                onClose = { sourceListVisible = false },
            )
        }

        // 多线路的台：现有线路面板选线路，画面在用的那条、网页线路置灰
        val lineChannel = lineTarget
        SimplePopup(
            visibleProvider = { lineChannel != null && pick != null },
            onDismissRequest = { lineTarget = null },
        ) {
            val currentPick = ChannelsFusionBridge.pick
            if (lineChannel != null && currentPick != null) {
                ChannelLineScreen(
                    channelProvider = { lineChannel.channel },
                    // 焦点落在第一条能选的线路上
                    currentLineProvider = {
                        lineChannel.channel.lineList.firstOrNull { FusionPickOps.lineBlock(it, currentPick) == null }
                            ?: ChannelLine()
                    },
                    onLineSelected = { line ->
                        val block = FusionPickOps.lineBlock(line, currentPick)
                        if (block != null) {
                            Snackbar.show(context.getString(R.string.ui_fusion_cannot_pick, blockText(block)))
                        } else {
                            lineTarget = null
                            commitPick(currentPick, lineChannel.channel, lineChannel.groupName, line)
                        }
                    },
                    onClose = { lineTarget = null },
                    blockedReasonProvider = { line -> FusionPickOps.lineBlock(line, currentPick)?.let { blockText(it) } },
                )
            }
        }

        // 「融合频道」分组长按：校准声音 / 换画面来源 / 换声音来源 /（竖屏）改名 / 删除
        val actionTarget = actionTargetId?.let { fusionById[it] }
        SimplePopup(
            visibleProvider = { actionTarget != null },
            onDismissRequest = { actionTargetId = null },
        ) {
            if (actionTarget != null) {
                val stale = staleText(actionTarget)
                ChannelsFusionActions(
                    title = actionTarget.name.ifBlank { actionTarget.video.channel.name },
                    subtitle = stale ?: stringResource(
                        R.string.ui_fusion_calib_subtitle,
                        actionTarget.video.channel.name,
                        actionTarget.audio.channel.name,
                    ),
                    isWarning = stale != null,
                    onDismissRequest = { actionTargetId = null },
                    onCalibrate = {
                        actionTargetId = null
                        context.startActivity(FusionIntents.calibrateSavedIntent(context, actionTarget.id))
                    },
                    onReplaceVideo = {
                        actionTargetId = null
                        applyPickResult(FusionPickResult(FusionPickOps.startReplaceVideo(actionTarget)))
                    },
                    onReplaceAudio = {
                        actionTargetId = null
                        applyPickResult(FusionPickResult(FusionPickOps.startReplaceAudio(actionTarget)))
                    },
                    onRename = {
                        actionTargetId = null
                        renameId = actionTarget.id
                    },
                    onDelete = {
                        actionTargetId = null
                        deleteConfirmId = actionTarget.id
                    },
                )
            }
        }

        // 删除前二次确认（同收藏页清空，初始焦点在「取消」）
        val deleteTarget = deleteConfirmId?.let { fusionById[it] }
        if (deleteTarget != null) {
            val name = deleteTarget.name.ifBlank { deleteTarget.video.channel.name }
            ConfirmDialog(
                title = stringResource(R.string.ui_fusion_delete_title),
                text = stringResource(R.string.ui_fusion_delete_text, name),
                confirmText = stringResource(R.string.ui_channel_view_delete),
                onConfirm = {
                    val list = settingsViewModel.iptvChannelFusionList
                    val index = list.indexOfFirst { it.id == deleteTarget.id }
                    val updated = FusionListOps.remove(list, deleteTarget.id)
                    if (updated !== list) settingsViewModel.iptvChannelFusionList = updated
                    // 分组空了就不再显示，回到第一个分组的第一张卡片；否则焦点落到原位置
                    if (updated.isEmpty()) currentChannelGroupIdx = 0
                    pendingFocus = ChannelsFocusTarget(null, if (updated.isEmpty()) 0 else index.coerceAtLeast(0))
                    Snackbar.show(context.getString(R.string.ui_fusion_deleted, name))
                },
                onDismissRequest = { deleteConfirmId = null },
            )
        }

        // 竖屏改名：留空 = 用画面源台名
        val renameTarget = renameId?.let { fusionById[it] }
        if (renameTarget != null) {
            SettingsTextEditDialog(
                title = stringResource(R.string.ui_fusion_action_rename),
                initialValue = renameTarget.name,
                label = stringResource(R.string.ui_fusion_rename_label),
                placeholder = renameTarget.video.channel.name,
                hint = stringResource(R.string.ui_fusion_rename_hint),
                onConfirm = { input ->
                    renameId = null
                    val name = input.trim()
                    val list = settingsViewModel.iptvChannelFusionList
                    val stored = FusionListOps.find(list, renameTarget.id)
                    if (stored != null && stored.name != name) {
                        settingsViewModel.iptvChannelFusionList = FusionListOps.update(list, stored.copy(name = name))
                    }
                },
                onDismissRequest = { renameId = null },
            )
        }
    }
}

/** 选择模式的标题：电视副标题跟在标题后面，竖屏在标题下一行 */
@Composable
private fun ChannelsFusionPickHeader(
    title: String,
    subtitle: String?,
) {
    if (isPortraitLayout()) {
        Column {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, maxLines = 1)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 焦点要交给的卡片：融合频道按 id 找，找不到（或不是融合频道）落到 [fallbackIndex] */
private data class ChannelsFocusTarget(
    val fusionId: String?,
    val fallbackIndex: Int,
    // false = 只滚到这张卡片（焦点在弹出的抽屉上）
    val requestFocus: Boolean = true,
)

/** 选择模式里要选线路的台和它所在的分组 */
private data class FusionLineTarget(
    val channel: Channel,
    val groupName: String,
)

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelsScreenPreview() {
    MyTvTheme {
        ChannelsScreen(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelsScreenEmptyPreview() {
    MyTvTheme {
        ChannelsScreen()
    }
}

// 竖屏分组标签逐个匹配；正则提到文件级，避免每次重组为每个分组重新编译。
private val ENCRYPTED_GROUP_SUFFIX_PATTERN = Regex(".*_\\d+$")
