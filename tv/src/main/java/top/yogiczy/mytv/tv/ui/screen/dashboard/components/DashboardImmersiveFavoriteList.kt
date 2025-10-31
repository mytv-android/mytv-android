package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeRecent
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.util.utils.urlHost
import top.yogiczy.mytv.core.util.utils.M3u8AnalysisUtil
import top.yogiczy.mytv.tv.ui.material.itemsFirstFocused
import top.yogiczy.mytv.tv.ui.material.LazyRow
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.channels.components.rememberEpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItemWithoutPreview
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardFavoriteList
import kotlinx.coroutines.launch

@Composable
fun DashboardImmersiveFavoriteList(
    modifier: Modifier = Modifier,
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelUnFavorite: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    toSettingsIptvSourceScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onPreviewChanged: (Bitmap?) -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val channelFavoriteList = channelFavoriteListProvider()
    val epgList = epgListProvider()
    val coroutineScope = rememberCoroutineScope()

    Column(
        modifier = modifier
    ){
        DashboardHeader(
            // modifier = Modifier.align(Alignment.Top),
            currentIptvSourceProvider = currentIptvSourceProvider,
            toSettingsIptvSourceScreen = toSettingsIptvSourceScreen,
            onReload = onReload,
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (settingsVM.iptvChannelFavoriteEnable && channelFavoriteList.isNotEmpty()) {
            DashboardFavoriteList(
                // modifier = Modifier.align(Alignment.Bottom),
                channelFavoriteListProvider = channelFavoriteListProvider,
                onChannelSelected = onChannelSelected,
                onChannelUnFavorite = onChannelUnFavorite,
                epgListProvider = epgListProvider,
            )
        }
    }
}