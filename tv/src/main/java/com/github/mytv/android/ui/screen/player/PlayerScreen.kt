package com.github.mytv.android.ui.screen.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.android.PlayerExitTarget
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.loading.LoadingBar
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.main.components.MainContent
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FavoriteListOps
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.IptvSourcePreview
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext

/**
 * 播放器进程的 Compose 入口。复用 [MainContent]，但不在 `:player` 进程创建主界面 ViewModel，
 * 避免进入播放器时触发第二次订阅源会话加载。播放器先使用跨进程 SP 中已保存的频道列表立即显示，
 * 再从本地 JSON 缓存加载完整频道列表，最后异步加载节目单。
 */
@Composable
fun PlayerScreen(
    onExitToHome: (PlayerExitTarget) -> Unit,
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
    onRequestFullscreen: () -> Unit = {},
    onExitFullscreen: () -> Unit = {},
    isInFullscreenProvider: () -> Boolean = { false },
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    val viewModel = playerVM

    // 跨订阅收藏不切换订阅源：待播频道按「当前源优先、收藏兜底」落地
    // （见 FavoritePlaybackResolver），播放器目录仍是当前源。
    val initialSource = remember { settingsViewModel.iptvSourceCurrent }
    val initialChannelGroupList = remember {
        buildPlayerChannelGroupList(
            lastPlay = settingsViewModel.iptvChannelLastPlay,
            historyList = settingsViewModel.iptvChannelHistoryList,
            favoriteList = settingsViewModel.iptvChannelFavoriteList,
            groupName = initialSource.name,
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.initializeChannelGroupList(
            initialChannelGroupList = initialChannelGroupList,
            source = initialSource,
        )
    }

    val uiState by viewModel.uiState.collectAsState()
    val channelCatalogReady by viewModel.channelCatalogReady.collectAsState()

    val filteredChannelGroupListProvider = remember {
        { viewModel.filteredChannelGroupList.value }
    }
    val favoriteChannelListProvider = remember(settingsViewModel) {
        var cachedSource: ChannelFavoriteList? = null
        var cachedList = ChannelList()
        val provider: () -> ChannelList = {
            val source = settingsViewModel.iptvChannelFavoriteList
            if (source !== cachedSource) {
                cachedSource = source
                cachedList = ChannelList(source.map { it.channel.copy(index = -1) })
            }
            cachedList
        }
        provider
    }
    val historyChannelListProvider = remember(settingsViewModel) {
        var cachedSource: ChannelList? = null
        var cachedList = ChannelList()
        val provider: () -> ChannelList = {
            val source = settingsViewModel.iptvChannelHistoryList
            if (source !== cachedSource) {
                cachedSource = source
                cachedList = ChannelList(source.map { it.copy(index = -1) })
            }
            cachedList
        }
        provider
    }
    val epgListProvider = remember<() -> EpgList> {
        { (uiState as? MainUiState.Ready)?.epgList ?: EpgList() }
    }

    val context = LocalContext.current
    val onChannelFavoriteToggleCb: (Channel) -> Unit = remember(
        settingsViewModel,
        filteredChannelGroupListProvider,
        context,
    ) {
        { channel ->
            if (Configs.iptvChannelFavoriteEnable) {
                if (FusionListOps.fusionIdOf(channel) != null) {
                    // 融合频道一期不能收藏：频道页的「融合频道」分组本身就是挑出来的列表
                    Snackbar.show(context.getString(R.string.ui_fusion_favorite_unsupported))
                } else {
                    togglePlayerFavorite(
                        channel = channel,
                        settingsViewModel = settingsViewModel,
                        filteredChannelGroupListProvider = filteredChannelGroupListProvider,
                        favoriteAddText = context.getString(R.string.ui_channel_info_favorite_add),
                        favoriteCancelText = context.getString(R.string.ui_channel_info_favorite_cancel),
                    )
                }
            }
        }
    }

    var isSourceSwitching by remember { mutableStateOf(false) }

    val onIptvSourceChangedInPlaceCb: (IptvSource, IptvSourcePreview?) -> Unit = remember(viewModel) {
        { source, preview ->
            isSourceSwitching = true
            viewModel.refreshChannel(source, preview)
        }
    }

    LaunchedEffect(uiState) {
        if (isSourceSwitching && uiState is MainUiState.Ready) {
            isSourceSwitching = false
        }
    }

    MainContent(
        modifier = Modifier.fillMaxSize(),
        voiceKeyword = voiceKeyword,
        onVoiceKeywordConsumed = onVoiceKeywordConsumed,
        channelCatalogReady = channelCatalogReady,
        uiState = uiState,
        isLoadingProvider = { false },
        filteredChannelGroupListProvider = filteredChannelGroupListProvider,
        favoriteChannelListProvider = favoriteChannelListProvider,
        historyChannelListProvider = historyChannelListProvider,
        epgListProvider = epgListProvider,
        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
        toSettingsScreen = { sub -> onExitToHome(PlayerExitTarget.Settings(sub?.name)) },
        toDashboardScreen = { onExitToHome(PlayerExitTarget.Dashboard) },
        toEpgGuideScreen = { channelHash, playbackStartAt ->
            onExitToHome(PlayerExitTarget.EpgGuide(channelHash, playbackStartAt))
        },
        onReload = { onExitToHome(PlayerExitTarget.Reload) },
        onBackPressed = {
            // 全屏态（手机上可竖屏时的横屏、大屏的强制横屏）：返回先退出全屏，不关闭播放器。
            // 大屏横持的双栏不是全屏态，返回照常离开播放页
            if (isInFullscreenProvider()) onExitFullscreen()
            else onExitToHome(PlayerExitTarget.Back)
        },
        onRequestFullscreen = onRequestFullscreen,
        onIptvSourceChangedInPlace = onIptvSourceChangedInPlaceCb,
        onFusionNavigate = { onExitToHome(PlayerExitTarget.Fusion(it)) },
    )

    LoadingBar(
        mainUiState = uiState,
        visibleProvider = { isSourceSwitching && uiState is MainUiState.Loading }
    )
}

private fun buildPlayerChannelGroupList(
    lastPlay: Channel,
    historyList: ChannelList,
    favoriteList: ChannelFavoriteList,
    groupName: String,
): ChannelGroupList {
    val channels = buildList {
        if (lastPlay.isValidPlayerChannel()) add(lastPlay)
        addAll(historyList.filter { it.isValidPlayerChannel() })
        addAll(favoriteList.map { it.channel }.filter { it.isValidPlayerChannel() })
    }.distinctBy { Triple(it.name, it.standardName, it.lineList) }

    if (channels.isEmpty()) return ChannelGroupList()

    return ChannelGroupList(
        listOf(
            ChannelGroup(
                name = groupName.ifBlank { "播放器" },
                channelList = ChannelList(channels),
            )
        )
    ).withMetadata()
}

private fun Channel.isValidPlayerChannel(): Boolean =
    this != Channel.EMPTY &&
        this != Channel.EXAMPLE &&
        name.isNotBlank() &&
        lineList.isNotEmpty()

private fun togglePlayerFavorite(
    channel: Channel,
    settingsViewModel: SettingsViewModel,
    filteredChannelGroupListProvider: () -> ChannelGroupList,
    favoriteAddText: String,
    favoriteCancelText: String,
) {
    val current = settingsViewModel.iptvChannelFavoriteList
    if (current.any { it.channel.name == channel.name }) {
        settingsViewModel.iptvChannelFavoriteList =
            ChannelFavoriteList(current.filter { it.channel.name != channel.name })
        Snackbar.show("$favoriteCancelText${channel.name}")
    } else {
        val favoriteChannel = ChannelFavorite(
            channel = channel.copy(logo = FavoriteListOps.favoriteLogo(channel)),
            iptvSourceName = settingsViewModel.iptvSourceCurrent.name,
            groupName = filteredChannelGroupListProvider().channelGroup(channel).name,
        )
        settingsViewModel.iptvChannelFavoriteList =
            ChannelFavoriteList(current + favoriteChannel)
        Snackbar.show("$favoriteAddText${channel.name}")
    }
}
