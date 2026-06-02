package top.yogiczy.mytv.tv.ui.screen.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavorite
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.tv.PlayerExitTarget
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.loading.LoadingBar
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.screen.main.MainViewModel
import top.yogiczy.mytv.tv.ui.screen.main.mainVM
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.main.components.MainContent
import top.yogiczy.mytv.tv.ui.utils.AppRefreshCoordinator
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 播放器进程的 Compose 入口。复用 [MainContent]，但所有路由出口都通过 [onExitToHome] 回到主进程的
 * [top.yogiczy.mytv.tv.MainActivity]。MainViewModel 在 `:player` 进程内独立加载频道列表 / EPG（IptvRepository
 * 已经做磁盘缓存，正常情况下从缓存秒回）。
 */
@Composable
fun PlayerScreen(
    onExitToHome: (PlayerExitTarget) -> Unit,
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
    settingsViewModel: SettingsViewModel = settingsVM,
    mainViewModel: MainViewModel = mainVM,
) {
    val context = LocalContext.current
    val uiState by mainViewModel.uiState.collectAsState()

    mainViewModel.needRefresh = { AppRefreshCoordinator.requestSettingsRefresh(settingsViewModel) }

    var isLoading by remember { mutableStateOf(uiState is MainUiState.Loading) }

    LaunchedEffect(uiState) {
        if (!isLoading) return@LaunchedEffect
        if (uiState is MainUiState.Ready || uiState is MainUiState.Error) {
            isLoading = false
        }
    }

    val filteredChannelGroupListProvider = remember<() -> ChannelGroupList> {
        { (uiState as? MainUiState.Ready)?.filteredChannelGroupList ?: ChannelGroupList() }
    }
    val favoriteChannelListProvider = remember<() -> ChannelList> {
        { ChannelList(settingsViewModel.iptvChannelFavoriteList.map { it.channel.copy(index = -1) }) }
    }
    val epgListProvider = remember<() -> EpgList> {
        { (uiState as? MainUiState.Ready)?.epgList ?: EpgList() }
    }

    val onChannelFavoriteToggleCb: (Channel) -> Unit = remember {
        { channel ->
            if (Configs.iptvChannelFavoriteEnable) {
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

    MainContent(
        modifier = Modifier.fillMaxSize(),
        voiceKeyword = voiceKeyword,
        onVoiceKeywordConsumed = onVoiceKeywordConsumed,
        uiState = uiState,
        isLoadingProvider = { isLoading },
        filteredChannelGroupListProvider = filteredChannelGroupListProvider,
        favoriteChannelListProvider = favoriteChannelListProvider,
        epgListProvider = epgListProvider,
        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
        toSettingsScreen = { sub -> onExitToHome(PlayerExitTarget.Settings(sub?.name)) },
        toDashboardScreen = { onExitToHome(PlayerExitTarget.Dashboard) },
        toEpgGuideScreen = { onExitToHome(PlayerExitTarget.EpgGuide) },
        onReload = {
            SP.invalidateRemoteCache()
            AppRefreshCoordinator.requestSettingsRefresh(settingsViewModel)
            isLoading = true
            AppRefreshCoordinator.requestInit(mainViewModel, AppRefreshCoordinator.Reason.UserReload)
        },
        onBackPressed = { onExitToHome(PlayerExitTarget.Back) },
    )

    LoadingBar(mainUiState = uiState, visibleProvider = { isLoading })
}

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
        val logo = if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
            Configs.iptvChannelLogoProvider
                .replace("{name}", channel.standardName)
                .replace("{name|lowercase}", channel.standardName.lowercase())
                .replace("{name|uppercase}", channel.standardName.uppercase())
        } else channel.logo
        val favoriteChannel = ChannelFavorite(
            channel = channel.copy(logo = logo),
            iptvSourceName = settingsViewModel.iptvSourceCurrent.name,
            groupName = filteredChannelGroupListProvider().channelGroup(channel).name,
        )
        settingsViewModel.iptvChannelFavoriteList =
            ChannelFavoriteList(current + favoriteChannel)
        Snackbar.show("$favoriteAddText${channel.name}")
    }
}
