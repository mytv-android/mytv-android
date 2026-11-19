package com.github.mytv.android.ui.screen.live.channels.components

import android.net.TrafficStats
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.github.mytv.android.ui.utils.Configs
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.remainingMinutes
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.util.utils.humanizeBitrate
import com.github.mytv.core.util.utils.isIPv6
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.material.WavyProgressBar
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.PlayerQualityTag
import com.github.mytv.android.ui.screen.components.PlayerQualityTagView
import com.github.mytv.android.ui.screen.components.ProgrammeImage
import com.github.mytv.android.ui.screen.components.playerQualityTags
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.getHybridWebViewUrlTagName
import com.github.mytv.core.designsystem.Icon.Outlined
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

/**
 * 频道信息：放在视频浮层渐变上（换台信息条、快捷操作、经典选台右下角、频道列表页、频道面板共用），不画底板；
 * 只有浅色主题下台标垫深色底板。
 * 台标 | 频道组（频道号 · 台名 · 标签 · 网速）+ 20dp + 节目组（时间单独成列；当前节目 + 波浪进度 + 剩余分钟、
 * 当前节目简介最多 2 行、下一档）。文字取 videoOverlay 令牌（跟随主题）。
 *
 * @param dense 窄容器（经典选台右下角）：台名不限 5 栏，波浪进度缩短
 * @param showProgrammeDetail 是否显示当前节目简介与下一档；快捷操作不显示，台标随内容缩到 120×68
 * @param isFavoriteProvider 为真时标签组第一个是「★ 已收藏」
 * @param showProgrammeImage 只有换台信息条打开：当前节目（回看时取回看节目）有图时最右端加 128×72 节目图，
 * 波浪进度缩到 96dp；没图或加载失败时不占位
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LiveChannelsChannelInfo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    dense: Boolean = false,
    showChannelLogo: Boolean = true,
    showProgrammeDetail: Boolean = true,
    isFavoriteProvider: () -> Boolean = { false },
    showProgrammeImage: Boolean = false,
) {
    // 节目图取当前节目，优先级同节目组（回看节目优先）；没开或不显示节目详情时不读节目单
    val programmeIcon = if (showProgrammeImage && showProgrammeDetail) {
        (currentPlaybackEpgProgrammeProvider() ?: recentEpgProgrammeProvider()?.now)?.icon
    } else {
        null
    }
    var programmeIconFailed by remember(programmeIcon) { mutableStateOf(false) }
    val showImage = programmeIcon != null && !programmeIconFailed

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (showProgrammeDetail) 28.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 关闭台标时不占位：频道号已经排在台名前
        if (showChannelLogo && Configs.uiShowChannelLogo) {
            val logoModifier = if (showProgrammeDetail) Modifier.size(width = 160.dp, height = 90.dp)
            else Modifier.size(width = 120.dp, height = 68.dp)
            if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
                // 浅色主题：台标多是透明底白字，放在浅色渐变上看不清，垫 ChannelLogo 的深色底板
                ChannelLogo(
                    channelProvider = channelProvider,
                    modifier = logoModifier,
                    cornerRadius = 12.dp,
                    numberStyle = MaterialTheme.typography.headlineLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                )
            } else {
                // 深色主题：台标直接放在渐变上，不加底板；没有台标时显示频道号
                ChannelsChannelItemLogo(
                    modifier = logoModifier,
                    channelProvider = channelProvider,
                ) {
                    LiveChannelsChannelInfoNo(channelProvider = channelProvider)
                }
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            LiveChannelsChannelInfoTitle(
                channelProvider = channelProvider,
                channelLineIdxProvider = channelLineIdxProvider,
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                playerMetadataProvider = playerMetadataProvider,
                realtimeBitrateProvider = realtimeBitrateProvider,
                dense = dense,
                isFavoriteProvider = isFavoriteProvider,
            )

            // 频道组与节目组之间 20dp
            LiveChannelsChannelInfoProgrammes(
                modifier = Modifier.padding(top = 20.dp),
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                dense = dense,
                showProgrammeDetail = showProgrammeDetail,
                // 右侧多了节目图，波浪进度缩短，免得节目名被挤到只剩几个字
                compactProgress = showImage,
            )
        }

        // 节目图自带深色底板，不另加遮罩或底色
        if (programmeIcon != null && !programmeIconFailed) {
            ProgrammeImage(
                url = programmeIcon,
                shape = LocalDynamicCinemaTokens.current.shapes.item,
                modifier = Modifier.size(width = 128.dp, height = 72.dp),
                onError = { programmeIconFailed = true },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LiveChannelsChannelInfoNo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
) {
    Text(
        channelProvider().no,
        modifier = modifier,
        style = MaterialTheme.typography.headlineLargeEmphasized.copy(fontFeatureSettings = "tnum"),
        color = LocalDynamicCinemaTokens.current.videoOverlay.contentVariant,
        maxLines = 1,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveChannelsChannelInfoTags(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    isFavoriteProvider: () -> Boolean = { false },
) {
    val channel = channelProvider()
    val channelLineIdx = channelLineIdxProvider()
    // 频道与线路序号是 MainContentState 的两个独立状态，播放器错误/停滞回调在工作线程换台的一瞬
    // 可能读到「新频道 + 旧线路序号」（旧台 3 条线、新台 2 条线即越界）。与
    // MainContentState.currentChannelLine 一致做兜底：越界或空线路都退回第一条。
    val lineIdx = channelLineIdx.coerceIn(0, (channel.lineList.size - 1).coerceAtLeast(0))
    val line = channel.lineList.getOrNull(lineIdx) ?: ChannelLine()
    val isInTimeShift = isInTimeShiftProvider()
    val currentPlaybackEpgProgramme = currentPlaybackEpgProgrammeProvider()
    val playerMetadata = playerMetadataProvider()
    val realtimeBitrate = realtimeBitrateProvider()
    val rifeRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.RIFE)
        .collectAsState()
    val esrganRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
        .collectAsState()
    val mediaInfoTags = playerMetadata.video?.let { video ->
        listOfNotNull(
            video.frameRate?.takeIf { it > 0 }?.let { frameRate ->
                "${String.format(Locale.US, "%.2f", frameRate).trimEnd('0').trimEnd('.')} FPS"
            },
            // 容器/清单没给声明码率时（TS、无 BANDWIDTH 的流，Media3 的 Format.bitrate 常为空）
            // 退回实测码率，取不到才不显示
            (video.bitrate?.takeIf { it > 0 } ?: realtimeBitrate?.takeIf { it > 0 })
                ?.humanizeBitrate(),
        )
    }.orEmpty()
    val legacyFrameRateTag = playerMetadata.video
        ?.takeIf { it.scanType == VideoPlayer.Metadata.Video.ScanType.UNKNOWN }
        ?.scanRateLabel
    val tagColors = TagDefaults.colors(
        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(0.8f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    val baseTags: @Composable () -> Unit = {
        if (isFavoriteProvider()) {
            Tag(
                imageVector = FavoriteStarIcon,
                text = stringResource(R.string.ui_channel_info_favorited),
                size = TagSize.Large,
                colors = tagColors,
            )
        }

        if (isInTimeShift) {
            Tag(stringResource(R.string.ui_channel_info_time_shift), size = TagSize.Large, colors = tagColors)
        }

        if (line.supportPlayback || currentPlaybackEpgProgramme != null) {
            Tag(stringResource(R.string.ui_channel_info_replay), size = TagSize.Large, colors = tagColors)
        }

        if (channel.lineList.size > 1) {
            Tag("${lineIdx + 1}/${channel.lineList.size}", size = TagSize.Large, colors = tagColors)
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

        playerQualityTags(playerMetadata)
            .filterNot { it is PlayerQualityTag.Text && it.value == legacyFrameRateTag }
            .forEach { qualityTag ->
                PlayerQualityTagView(qualityTag, size = TagSize.Large, colors = tagColors)
            }
    }

    // 帧率与码率只在所有 Tag 能排成一行时出现，放不下就整组省略，不让它们单独换行
    SubcomposeLayout(modifier = modifier) { constraints ->
        val detailed = if (mediaInfoTags.isNotEmpty()) {
            subcompose("detailed") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    baseTags()
                    mediaInfoTags.forEach { mediaInfoTag ->
                        Tag(mediaInfoTag, size = TagSize.Large, colors = tagColors)
                    }
                }
            }.single().measure(Constraints())
        } else {
            null
        }
        val content = detailed?.takeIf { it.width <= constraints.maxWidth }
            ?: subcompose("base") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    baseTags()
                }
            }.single().measure(constraints)

        layout(
            width = content.width.coerceAtLeast(constraints.minWidth),
            height = content.height.coerceAtLeast(constraints.minHeight),
        ) {
            content.place(0, 0)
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
    realtimeBitrateProvider: () -> Int? = { null },
    isFavoriteProvider: () -> Boolean = { false },
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiveChannelsChannelInfoTags(
            modifier = Modifier.weight(1f, fill = false),
            channelProvider = channelProvider,
            channelLineIdxProvider = channelLineIdxProvider,
            isInTimeShiftProvider = isInTimeShiftProvider,
            currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
            playerMetadataProvider = playerMetadataProvider,
            realtimeBitrateProvider = realtimeBitrateProvider,
            isFavoriteProvider = isFavoriteProvider,
        )

        // 网速跟在标签后，次要色等宽数字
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
    realtimeBitrateProvider: () -> Int? = { null },
    dense: Boolean = false,
    isFavoriteProvider: () -> Boolean = { false },
) {
    val channel = channelProvider()
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay

    // 台名与标签组之间 20dp；标签组放不下时整组折到台名下一行，不挤台名
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        // 频道号与台名按基线对齐：台名里的中文走系统 CJK 回退字体，Android 9+ 单行文字的行框
        // 按回退字体撑高，比纯数字的频道号高，居中对齐时两者基线会错开
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // 频道号：次要色等宽数字，排在台名前
            Text(
                channel.no,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = videoOverlay.contentVariant,
                modifier = Modifier.alignByBaseline(),
                maxLines = 1,
            )

            // 台名最长 5 栏，超出省略
            Text(
                channel.name,
                style = MaterialTheme.typography.headlineMediumEmphasized,
                color = videoOverlay.content,
                modifier = Modifier
                    .alignByBaseline()
                    .then(if (dense) Modifier else Modifier.widthIn(max = 5.gridColumns())),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        LiveChannelsChannelInfoExtra(
            channelProvider = channelProvider,
            channelLineIdxProvider = channelLineIdxProvider,
            isInTimeShiftProvider = isInTimeShiftProvider,
            currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
            playerMetadataProvider = playerMetadataProvider,
            realtimeBitrateProvider = realtimeBitrateProvider,
            isFavoriteProvider = isFavoriteProvider,
        )
    }
}

/**
 * 「已收藏」星标（Material Symbols star，16dp）。设计系统图标里没有星标，直接用路径建 ImageVector，
 * 不走资源（vectorResource 在 API 23 上遇到被栅格化的矢量会崩）。频道面板左列的按钮组也用它。
 */
internal val FavoriteStarIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "FavoriteStar",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes("M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z"),
        fill = SolidColor(Color.Black),
    ).build()
}

/**
 * 节目组：时间单独成一列（按最宽的 "00:00 — 00:00" 定列宽），节目名左缘对齐。
 * 当前节目：主题色时间 + 节目名 + 波浪进度 + 剩余分钟；简介只给当前节目、最多 2 行；
 * 下一档与当前节目间隔 14dp，只留时间和节目名。回放时只显示回放节目，不画进度。
 */
@Composable
private fun LiveChannelsChannelInfoProgrammes(
    modifier: Modifier = Modifier,
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    dense: Boolean = false,
    showProgrammeDetail: Boolean = true,
    compactProgress: Boolean = false,
) {
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay
    val playbackProgramme = currentPlaybackEpgProgrammeProvider()
    val recentProgramme = if (playbackProgramme == null) recentEpgProgrammeProvider() else null
    val currentProgramme = playbackProgramme ?: recentProgramme?.now
    val nextProgramme = recentProgramme?.next

    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    fun timeRange(programme: EpgProgramme) =
        "${timeFormat.format(programme.startAt)} — ${timeFormat.format(programme.endAt)}"

    val timeStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val timeColumnWidth = remember(timeStyle, density, textMeasurer) {
        with(density) {
            textMeasurer.measure("00:00 — 00:00", timeStyle, maxLines = 1).size.width.toDp()
        }
    }
    val columnGap = 16.dp

    Column(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(columnGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = currentProgramme?.let { timeRange(it) } ?: "00:00 — 23:59",
                style = timeStyle,
                color = videoOverlay.accent,
                modifier = Modifier.width(timeColumnWidth),
                maxLines = 1,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = currentProgramme?.title ?: stringResource(R.string.ui_excellent_program),
                    style = MaterialTheme.typography.titleMedium,
                    color = videoOverlay.content,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                // 波浪进度只留在直播中的当前节目上
                if (playbackProgramme == null && currentProgramme != null) {
                    WavyProgressBar(
                        progress = currentProgramme.progress(),
                        modifier = Modifier
                            .width(if (dense || compactProgress) 96.dp else 180.dp)
                            .height(10.dp),
                        colors = ProgressBarColors(
                            barColor = videoOverlay.track,
                            progressColor = videoOverlay.accent,
                        ),
                    )

                    Text(
                        text = stringResource(
                            R.string.ui_portrait_remaining_minutes,
                            currentProgramme.remainingMinutes(),
                        ),
                        style = timeStyle,
                        color = videoOverlay.contentVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        if (showProgrammeDetail) {
            currentProgramme?.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = videoOverlay.contentVariant,
                    modifier = Modifier.padding(start = timeColumnWidth + columnGap, top = 4.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (nextProgramme != null) {
                Row(
                    modifier = Modifier.padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(columnGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = timeRange(nextProgramme),
                        style = timeStyle,
                        color = videoOverlay.contentVariant,
                        modifier = Modifier.width(timeColumnWidth),
                        maxLines = 1,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.ui_channel_info_next_play),
                            style = MaterialTheme.typography.labelMedium,
                            color = videoOverlay.contentVariant,
                            maxLines = 1,
                        )
                        Text(
                            text = nextProgramme.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = videoOverlay.contentVariant,
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LiveChannelsChannelInfoNetSpeed(
    modifier: Modifier = Modifier,
    netSpeed: Long = rememberNetSpeed(),
) {
    val locale = Locale.getDefault()
    val formatter = remember(locale) { DecimalFormat("#.#", java.text.DecimalFormatSymbols.getInstance(locale)) }
    Text(
        text = if (netSpeed < 1024 * 999) "${netSpeed / 1024}KB/s"
        else "${formatter.format(netSpeed / 1024 / 1024f)}MB/s",
        modifier = modifier.sizeIn(minWidth = 60.dp),
        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        color = LocalDynamicCinemaTokens.current.videoOverlay.contentVariant,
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
                        bitrate = 8_500_000,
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
