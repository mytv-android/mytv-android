package top.yogiczy.mytv.tv.ui.screen.dashboard

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import androidx.compose.animation.togetherWith
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardHero
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardImmersiveFavoriteList
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardHistoryList
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardModuleList
import top.yogiczy.mytv.tv.ui.screen.channels.components.rememberEpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.TrackScreen
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.core.util.utils.urlHost
@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    channelHistoryListProvider: () -> ChannelList = { ChannelList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    toLiveScreen: () -> Unit = {},
    toChannelsScreen: () -> Unit = {},
    toFavoritesScreen: () -> Unit = {},
    toSearchScreen: () -> Unit = {},
    toEPGScreen: () -> Unit = {},
    toMultiViewScreen: () -> Unit = {},
    toPushScreen: () -> Unit = {},
    toSettingsScreen: () -> Unit = {},
    toAboutScreen: () -> Unit = {},
    toSettingsIptvSourceScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    TrackScreen("dashboard")
    val childPadding = rememberChildPadding()

    val favoriteEnable = Configs.iptvChannelFavoriteEnable
    val historyEnable = settingsVM.iptvChannelHistoryEnable
    var preview by remember { mutableStateOf<Bitmap?>(null) }

    // Derive hero channel in priority order: first favorite -> first history -> null
    val channelFavoriteList = channelFavoriteListProvider()
    val channelHistoryList = channelHistoryListProvider()
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val epgList = epgListProvider()
    val heroChannel = remember(channelFavoriteList, channelHistoryList, favoriteEnable, historyEnable) {
        when {
            favoriteEnable && channelFavoriteList.isNotEmpty() -> channelFavoriteList.first().channel
            historyEnable && channelHistoryList.isNotEmpty() -> channelHistoryList.first()
            else -> null
        }
    }
    val heroRecent = key(heroChannel) {
        rememberEpgProgrammeRecent(
            provider = { heroChannel?.let { epgList.recentProgramme(it, epgSourceFollowIptv) } },
            enabled = heroChannel != null,
        )
    }

    val lazyListState = rememberLazyListState()
    // 之前用 snapshotFlow + collect 写 var isModuleListVisible，每次滚动 layoutInfo 变化都 emit + 写 state；
    // 改为 derivedStateOf：若无消费者读取该值则 Compose 不会计算，目前没有读取方=零开销。
    // 后续若需要消费可在调用处直接读 isModuleListVisible，Compose 会自动建立订阅并按需重算。
    // Note: index 2 is now modules (0=hero, 1=favorites, 2=modules)
    val isModuleListVisible by remember {
        derivedStateOf {
            val layoutInfo = lazyListState.layoutInfo
            layoutInfo.visibleItemsInfo.any {
                it.index == 2 && (it.offset + it.size / 2) <= layoutInfo.viewportEndOffset
            }
        }
    }
    AppScreen(
        modifier = modifier,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            state = lazyListState,
            contentPadding = PaddingValues(bottom = childPadding.bottom),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Hero: the single Transformative moment, first LazyColumn item
            item(key = "hero") {
                DashboardHero(
                    modifier = Modifier.padding(
                        start = childPadding.start,
                        top = 30.dp,
                        end = childPadding.end,
                    ),
                    channel = heroChannel,
                    currentProgramme = heroRecent,
                    onPlay = onChannelSelected,
                    onFavoriteToggle = onChannelFavoriteToggle,
                )
            }

            // 为 LazyColumn 的 item 添加显式 key：historyEnable 切换会改变 item 数量，
            // 没有 key 时 index 位移会让 Compose 把不同 item 当成同一项做内容替换，引发额外重组、焦点丢失。
            item(key = "favorites") {
                DashboardImmersiveFavoriteList(
                    modifier = Modifier.padding(
                        start = childPadding.start,
                        end = childPadding.end,
                    ),
                    channelFavoriteListProvider = channelFavoriteListProvider,
                    onChannelSelected = onChannelSelected,
                    onChannelUnFavorite = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                    currentIptvSourceProvider = currentIptvSourceProvider,
                    toSettingsIptvSourceScreen = toSettingsIptvSourceScreen,
                    onReload = onReload,
                    onPreviewChanged = { preview = it }
                )
            }


            item(key = "modules") {
                DashboardModuleList(
                    modifier = Modifier.focusOnLaunched(),
                    toLiveScreen = toLiveScreen,
                    toChannelsScreen = toChannelsScreen,
                    toFavoritesScreen = toFavoritesScreen,
                    toSearchScreen = toSearchScreen,
                    toEPGScreen = toEPGScreen,
                    toMultiViewScreen = toMultiViewScreen,
                    toPushScreen = toPushScreen,
                    toSettingsScreen = toSettingsScreen,
                    toAboutScreen = toAboutScreen,
                )
            }


            if (historyEnable) {
                item(key = "history") {
                    DashboardHistoryList(
                        channelHistoryListProvider = channelHistoryListProvider,
                        onChannelSelected = onChannelSelected,
                        epgListProvider = epgListProvider,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardScreeIptvSource(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    toSettingsIptvSourceScreen: () -> Unit = {},
    clearCurrentIptvSourceCache: () -> Unit = {},
) {
    val currentIptvSource = currentIptvSourceProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    var isFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(
                onSelect = toSettingsIptvSourceScreen,
                onLongSelect = clearCurrentIptvSourceCache,
                clickableNoIndication = false,
            ),
        color = dynamicCinema.surfaces.content,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedShadowElevation = 8.dp,
        isFocusable = true,
        shape = dynamicCinema.shapes.utility,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = currentIptvSource.name,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                )
            )
            if (isFocused) Icon(Filled.SyncAlt, contentDescription = null)
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardScreenScreen() {
    MyTvTheme {
        DashboardScreen(
            currentIptvSourceProvider = { IptvSource(name = "默认订阅源1") },
            channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
        )
        // PreviewWithLayoutGrids { }
    }
}
