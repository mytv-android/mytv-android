package top.yogiczy.mytv.tv.ui.screen.epgguide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.util.Calendar
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.epgguide.components.EpgGuideCombinedGrid
import top.yogiczy.mytv.tv.ui.screen.epgguide.components.EpgGuideProgramDetail
import top.yogiczy.mytv.tv.ui.screen.live.channels.components.LiveChannelsChannelInfo
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.core.util.utils.urlHost

@Composable
fun EpgGuideScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    onChannelSelected: (Channel) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val settingsViewModel = settingsVM
    var selectedDate by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var focusedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }
    var showProgramDetail by remember { mutableStateOf(false) }
    var selectedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var selectedChannel by remember { mutableStateOf<Channel?>(null) }

    val favoriteChannelList = settingsViewModel.iptvChannelFavoriteList
    val favoriteChannelNames = remember(favoriteChannelList) {
        favoriteChannelList.map { it.channel.name }.toSet()
    }

    val line = remember(focusedChannel) {
        focusedChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableUrlList.contains(line.url)
        } ?: focusedChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
        } ?: focusedChannel?.lineList?.firstOrNull()
    }
    val isWebViewLine = remember(line) {
        line?.hybridType == ChannelLine.HybridType.WebView
    }
    
    val player = rememberVideoPlayerState(
        hybridTypeProvider = { if (isWebViewLine) ChannelLine.HybridType.WebView else ChannelLine.HybridType.None },
    )
    
    LaunchedEffect(line) {
        if (line != null) {
            player.prepare(line)
        }
    }

    AppScreen(
        modifier = modifier,
        header = { Text(stringResource(R.string.ui_dashboard_module_epg_guide)) },
        canBack = true,
        enableTopBarHidden = true,
        onBackPressed = onBackPressed,
    ) { updateTopBarVisibility ->
        Column(
            modifier = Modifier.padding(top = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .aspectRatio(1.778f)
                        .fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (focusedChannel == null) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("Video Preview", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        VideoPlayerScreen(
                            state = player,
                            forceTextureView = false,
                            lineProvider = { line!! },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (focusedChannel != null) {
                        LiveChannelsChannelInfo(
                            channelProvider = { focusedChannel!! },
                            currentPlaybackEpgProgrammeProvider = { focusedProgram },
                        )
                    }
                }
            }

            EpgGuideCombinedGrid(
                modifier = Modifier.fillMaxHeight(),
                channelGroupListProvider = channelGroupListProvider,
                epgListProvider = epgListProvider,
                selectedDateProvider = { selectedDate },
                favoriteChannelNamesProvider = { favoriteChannelNames },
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
                updateTopBarVisibility = { updateTopBarVisibility(false) },
            )
        }
    }

    if (showProgramDetail && selectedProgram != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showProgramDetail = false },
        ) {
            EpgGuideProgramDetail(
                program = selectedProgram,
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