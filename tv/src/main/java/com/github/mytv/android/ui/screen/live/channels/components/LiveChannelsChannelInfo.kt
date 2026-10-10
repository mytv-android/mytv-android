package com.github.mytv.android.ui.screen.live.channels.components

import android.net.TrafficStats
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.remainingMinutes
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.util.utils.humanizeAudioChannels
import com.github.mytv.core.util.utils.isIPv6
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.getHybridWebViewUrlTagName
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.designsystem.Icon.Logo
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun LiveChannelsChannelInfo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    dense: Boolean = false,
    showChannelLogo: Boolean = true,
) {
    val currentPlaybackEpgProgramme = currentPlaybackEpgProgrammeProvider()
    Box(
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 25.dp, vertical = 15.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showChannelLogo) {
                ChannelsChannelItemLogo(
                    modifier = Modifier
                        .height(94.dp)
                        .aspectRatio(16 / 9f),
                    channelProvider = channelProvider,
                ) {
                    LiveChannelsChannelInfoNo(channelProvider = channelProvider)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiveChannelsChannelInfoTitle(
                    channelProvider = channelProvider,
                    channelLineIdxProvider = channelLineIdxProvider,
                    isInTimeShiftProvider = isInTimeShiftProvider,
                    currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                    playerMetadataProvider = playerMetadataProvider,
                    dense = dense,
                )

                if (currentPlaybackEpgProgramme != null) {
                    LiveChannelsChannelInfoEpgProgramme(
                        programmeProvider = { currentPlaybackEpgProgramme },
                    )

                } else {
                    LiveChannelsChannelInfoEpgProgramme(
                        programmeProvider = { recentEpgProgrammeProvider()?.now },
                        showProgress = true,
                    )
                    LiveChannelsChannelInfoEpgProgramme(
                        programmeProvider = { recentEpgProgrammeProvider()?.next },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LiveChannelsChannelInfoNo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
) {
    val channel = channelProvider()
    val style = MaterialTheme.typography.headlineLargeEmphasized.copy(
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        shadow = LocalTextStyle.current.shadow,
    )
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.primaryContainer.copy(0.5f),
        shape = MaterialTheme.shapes.medium,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Text(
                channel.no,
                style = style,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun LiveChannelsChannelInfoTags(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
) {
    val channel = channelProvider()
    val channelLineIdx = channelLineIdxProvider()
    val line = channel.lineList[channelLineIdx]
    val isInTimeShift = isInTimeShiftProvider()
    val currentPlaybackEpgProgramme = currentPlaybackEpgProgrammeProvider()
    val playerMetadata = playerMetadataProvider()
    val rifeRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.RIFE)
        .collectAsState()
    val esrganRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
        .collectAsState()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val tagColors = TagDefaults.colors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(0.8f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        if (isInTimeShift) {
            Tag(stringResource(R.string.ui_channel_info_time_shift), size = TagSize.Large, colors = tagColors)
        }

        if (line.playbackType != null || currentPlaybackEpgProgramme != null) {
            Tag(stringResource(R.string.ui_channel_info_replay), size = TagSize.Large, colors = tagColors)
        }

        if (channel.lineList.size > 1) {
            Tag("${channelLineIdx + 1}/${channel.lineList.size}", size = TagSize.Large, colors = tagColors)
        }

        if (line.hybridType == ChannelLine.HybridType.JavaScript) {
            Tag(Outlined.JavaScript, size = TagSize.Large, colors = tagColors)
        }

        if (line.hybridType == ChannelLine.HybridType.StalkerPortal) {
            Tag("Stalker Portal", size = TagSize.Large, colors = tagColors)
        }
                
        if (line.hybridType == ChannelLine.HybridType.WebView) {
            Tag(
                getHybridWebViewUrlTagName(ChannelUtil.getHybridWebViewUrlProvider(line.url)),
                size = TagSize.Large,
                colors = tagColors
            )
        } else if (line.hybridType == ChannelLine.HybridType.WebViewVideo) {
            Tag("WebView Video", size = TagSize.Large, colors = tagColors)
        } else {
            if (line.url.isIPv6()) Tag("IPv6", size = TagSize.Large, colors = tagColors)
        }

        val enhancementTagColors = TagDefaults.colors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(0.85f),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )

        when (Configs.videoPlayerSuperResolutionMode) {
            Configs.VideoPlayerSuperResolutionMode.OFF -> Unit
            Configs.VideoPlayerSuperResolutionMode.LEGACY_REAL_ESRGAN -> Unit
            Configs.VideoPlayerSuperResolutionMode.ANIME4K -> Tag(
                imageVector = Outlined.VideoEnhancementAnime4k,
                text = stringResource(R.string.ui_player_view_tag_anime4k),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerSuperResolutionMode.GPU_FSR -> Tag(
                imageVector = Outlined.VideoEnhancementFsr,
                text = stringResource(R.string.ui_player_view_tag_fsr),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerSuperResolutionMode.SGSR1 -> Tag(
                imageVector = Outlined.VideoEnhancementFsr,
                text = stringResource(R.string.ui_player_view_tag_sgsr1),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerSuperResolutionMode.SGSR2 -> Tag(
                imageVector = Outlined.VideoEnhancementFsr,
                text = stringResource(R.string.ui_player_view_tag_sgsr2),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerSuperResolutionMode.ARM_ASR -> Tag(
                imageVector = Outlined.VideoEnhancementFsr,
                text = stringResource(R.string.ui_player_view_tag_arm_asr),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerSuperResolutionMode.AI_LITE -> Tag(
                imageVector = Outlined.VideoEnhancementAi,
                text = stringResource(R.string.ui_player_view_tag_ai_lite),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN -> Tag(
                imageVector = Outlined.VideoEnhancementEsrgan,
                text = stringResource(
                    if (esrganRuntimeState is ComponentState.Ready &&
                        RealtimeVulkanEnhancementRuntimeManager.isReady(
                            RealtimeVulkanRuntimeKind.REAL_ESRGAN,
                        )
                    ) {
                        R.string.ui_player_view_tag_real_esrgan_vulkan
                    } else {
                        R.string.ui_player_view_tag_real_esrgan_vulkan_fallback
                    },
                ),
                contentDescription = stringResource(
                    Configs.videoPlayerSuperResolutionMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
        }

        when (Configs.videoPlayerFrameInterpolationMode) {
            Configs.VideoPlayerFrameInterpolationMode.OFF -> Unit
            Configs.VideoPlayerFrameInterpolationMode.LEGACY_RIFE -> Unit
            Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND -> Tag(
                imageVector = Outlined.VideoFrameBlend,
                text = stringResource(R.string.ui_player_view_tag_gpu_blend),
                contentDescription = stringResource(
                    Configs.videoPlayerFrameInterpolationMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
            Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN -> Tag(
                imageVector = Outlined.VideoEnhancementRife,
                text = stringResource(
                    if (rifeRuntimeState is ComponentState.Ready &&
                        RealtimeVulkanEnhancementRuntimeManager.isReady(
                            RealtimeVulkanRuntimeKind.RIFE,
                        )
                    ) {
                        R.string.ui_player_view_tag_rife_vulkan
                    } else {
                        R.string.ui_player_view_tag_rife_vulkan_fallback
                    },
                ),
                contentDescription = stringResource(
                    Configs.videoPlayerFrameInterpolationMode.labelResId,
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
        }

        if (Configs.videoPlayerFrameInterpolationMode !=
            Configs.VideoPlayerFrameInterpolationMode.OFF &&
            Configs.videoPlayerInterpolationTargetFps !=
            Configs.VideoPlayerInterpolationTargetFps.AUTO
        ) {
            Tag(
                text = stringResource(
                    R.string.ui_player_view_tag_interpolation_target_fps,
                    stringResource(Configs.videoPlayerInterpolationTargetFps.labelResId),
                ),
                size = TagSize.Large,
                colors = enhancementTagColors,
            )
        }

        playerMetadata.video?.let { nnVideo ->
            if ((nnVideo.height ?: 0) > 0) {
                val tag = when (nnVideo.height) {
                    720 -> Outlined.Hd
                    1080 -> Outlined.FullHd
                    2160 -> Outlined.FourK
                    4320 -> Outlined.EightK
                    240 -> "240P"
                    360 -> "360P"
                    480 -> "480P"
                    1440 -> "QHD"
                    else -> "${nnVideo.width}x${nnVideo.height}"
                }
                Tag(
                    tag,
                    isApplyAny = true,
                    size = TagSize.Large,
                    colors = tagColors,
                )
                if ((nnVideo.height ?: 0) < 720) {
                    Tag(Outlined.Sd, size = TagSize.Large, colors = tagColors)
                }
            }

            nnVideo.scanRateLabel?.let { Tag(it, size = TagSize.Large, colors = tagColors) }

            // Dolby Vision / HDR10+ / HDR10 优先，其次 HLG / HDR+ / HDR
            when {
                nnVideo.isDolbyVision -> Tag(Logo.DolbyVision, size = TagSize.Large, colors = tagColors)
                nnVideo.isHdr10Plus -> Tag(Logo.Hdr10Plus, size = TagSize.Large, colors = tagColors)
                nnVideo.isHdr10 -> Tag(Logo.Hdr10, size = TagSize.Large, colors = tagColors)
                nnVideo.isHlg -> Tag("HLG", size = TagSize.Large, colors = tagColors)
                nnVideo.isHdrPlus -> Tag(Outlined.HdrPlus, size = TagSize.Large, colors = tagColors)
                nnVideo.isHdr -> Tag(Outlined.HdrOn, size = TagSize.Large, colors = tagColors)
            }
        }

        playerMetadata.audio?.let { nnAudio ->
            nnAudio.channels?.takeIf { it > 0 }?.let { nnChannels ->
                Tag(
                    nnAudio.channelsLabel ?: nnChannels.humanizeAudioChannels(),
                    size = TagSize.Large,
                    colors = tagColors,
                )
            }

            // Dolby Atmos 优先，其次 Dolby Digital
            when {
                nnAudio.isDolbyAtmos -> Tag(Logo.DolbyAtmos, size = TagSize.Large, colors = tagColors)
                nnAudio.isDolbyDigital -> Tag(Logo.DolbyDigital, size = TagSize.Large, colors = tagColors)
            }
        }
    }
}

@Composable
private fun LiveChannelsChannelInfoExtra(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        LiveChannelsChannelInfoTags(
            channelProvider = channelProvider,
            channelLineIdxProvider = channelLineIdxProvider,
            isInTimeShiftProvider = isInTimeShiftProvider,
            currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
            playerMetadataProvider = playerMetadataProvider,
        )

        LiveChannelsChannelInfoNetSpeed()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LiveChannelsChannelInfoTitle(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    dense: Boolean = false,
) {
    val channel = channelProvider()
    val style = MaterialTheme.typography.headlineMediumEmphasized.copy(
        color = LocalTextStyle.current.color,
        shadow = LocalTextStyle.current.shadow
    )
    if (dense) {
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val density = LocalDensity.current
            var heightPx by remember { mutableIntStateOf(0) }
            val heightDp = remember(heightPx) { with(density) { heightPx.toDp() } }

            Text(
                channel.name,
                style = style,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.onSizeChanged { heightPx = it.height },
            )

            LiveChannelsChannelInfoExtra(
                modifier = Modifier
                    .height(heightDp)
                    .padding(bottom = 5.dp),
                channelProvider = channelProvider,
                channelLineIdxProvider = channelLineIdxProvider,
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                playerMetadataProvider = playerMetadataProvider,
            )
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                channel.name,
                style = style,
                modifier = Modifier.sizeIn(maxWidth = 5.gridColumns()),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            LiveChannelsChannelInfoExtra(
                modifier = Modifier.padding(bottom = 5.dp),
                channelProvider = channelProvider,
                channelLineIdxProvider = channelLineIdxProvider,
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                playerMetadataProvider = playerMetadataProvider,
            )
        }
    }
}

@Composable
private fun LiveChannelsChannelInfoEpgProgramme(
    modifier: Modifier = Modifier,
    programmeProvider: () -> EpgProgramme? = { null },
    showProgress: Boolean = false,
) {
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    val programme = programmeProvider()
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        color = LocalTextStyle.current.color,
        shadow = LocalTextStyle.current.shadow
    )
    val bodyMediumStyle = MaterialTheme.typography.bodySmall.copy(
        color = LocalTextStyle.current.color,
        shadow = LocalTextStyle.current.shadow
    )
    if (programme == null) {
        if (showProgress) {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "00:00 — 23:59",
                    style = bodyStyle,
                    modifier = Modifier.alpha(0.8f),
                    maxLines = 1,
                )

                Text(
                    stringResource(R.string.ui_excellent_program),
                    style = bodyStyle,
                    modifier = Modifier.alpha(0.8f),
                    maxLines = 1,
                )
            }
        }

        return
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${timeFormat.format(programme.startAt)} — ${timeFormat.format(programme.endAt)}",
            style = bodyStyle,
            modifier = Modifier.alpha(0.8f),
            maxLines = 1,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    programme.title,
                    style = bodyStyle,
                    modifier = Modifier.alpha(0.8f).weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showProgress) {
                    LiveChannelsChannelProgress(
                        modifier = Modifier.weight(1f),
                        programmeProvider = programmeProvider,
                    )
                }
            }
            programme.description?.let {
                Text(
                    it,
                    style = bodyMediumStyle,
                    modifier = Modifier.alpha(0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun LiveChannelsChannelProgress(
    modifier: Modifier = Modifier,
    programmeProvider: () -> EpgProgramme? = { null },
    bodyStyle: TextStyle = MaterialTheme.typography.bodyLarge.copy(
        color = LocalTextStyle.current.color,
        shadow = LocalTextStyle.current.shadow
    )
) {
    val programme = programmeProvider() ?: return

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${programme.remainingMinutes()}${stringResource(R.string.ui_minutes)}",
            style = bodyStyle,
            modifier = Modifier
                .alpha(0.8f),
        )
        ProgressBar(
            progress = programme.progress(),
            modifier = Modifier
                .weight(1f)
                .height(7.dp),
            colors = ProgressBarColors(
                barColor = MaterialTheme.colorScheme.tertiaryContainer.copy(0.6f),
                progressColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
        )
    }
}

@Composable
fun LiveChannelsChannelInfoNetSpeed(
    modifier: Modifier = Modifier,
    netSpeed: Long = rememberNetSpeed(),
) {
    Text(
        text = if (netSpeed < 1024 * 999) "${netSpeed / 1024}KB/s"
        else "${DecimalFormat("#.#").format(netSpeed / 1024 / 1024f)}MB/s",
        modifier = modifier.sizeIn(minWidth = 60.dp),
        maxLines = 1,
    )
}

@Composable
private fun rememberNetSpeed(): Long {
    var netSpeed by remember { mutableLongStateOf(0) }

    LaunchedEffect(Unit) {
        var lastTotalRxBytes = TrafficStats.getUidRxBytes(android.os.Process.myUid())
        var lastTimeStamp = System.currentTimeMillis()

        while (true) {
            delay(1000)
            val nowTotalRxBytes = TrafficStats.getUidRxBytes(android.os.Process.myUid())
            val nowTimeStamp = System.currentTimeMillis()
            val speed = (nowTotalRxBytes - lastTotalRxBytes) / (nowTimeStamp - lastTimeStamp) * 1000
            lastTimeStamp = nowTimeStamp
            lastTotalRxBytes = nowTotalRxBytes

            netSpeed = speed
        }
    }

    return netSpeed
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun LiveChannelsChannelInfoPreview() {
    MyTvTheme {
        LiveChannelsChannelInfo(
            modifier = Modifier.width(800.dp),
            channelProvider = { Channel.EXAMPLE.copy(name = "CCTV-1 法治与法治".repeat(3)) },
            channelLineIdxProvider = { 1 },
            recentEpgProgrammeProvider = {
                EpgProgrammeRecent.EXAMPLE.copy(
                    now = EpgProgrammeRecent.EXAMPLE.now?.copy(
                        title = "2023/2024赛季中国男子篮球职业联赛季后赛12进8第五场".repeat(
                            2
                        )
                    )
                )
            },
            playerMetadataProvider = {
                VideoPlayer.Metadata(
                    video = VideoPlayer.Metadata.Video(
                        width = 7680,
                        height = 4320,
                        frameRate = 50f,
                    ),

                    audio = VideoPlayer.Metadata.Audio(
                        channels = 10,
                    ),
                )
            },
            showChannelLogo = true,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun LiveChannelsChannelInfoPlaybackPreview() {
    MyTvTheme {
        LiveChannelsChannelInfo(
            channelProvider = { Channel.EXAMPLE },
            channelLineIdxProvider = { 1 },
            currentPlaybackEpgProgrammeProvider = { EpgProgramme.EXAMPLE },
            showChannelLogo = true,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun LiveChannelsChannelInfoNoLogoPreview() {
    MyTvTheme {
        Configs.uiShowChannelLogo = false
        LiveChannelsChannelInfo(
            modifier = Modifier.width(5.gridColumns()),
            channelProvider = { Channel.EXAMPLE.copy(name = "中文".repeat(10)) },
            channelLineIdxProvider = { 1 },
            recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
            playerMetadataProvider = {
                VideoPlayer.Metadata(
                    video = VideoPlayer.Metadata.Video(
                        width = 7680,
                        height = 4320,
                        frameRate = 50f,
                    ),
                )
            },
            dense = true,
        )
    }
}
