package com.github.mytv.android.ui.screen.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screen.live.channels.components.FavoriteStarIcon
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackStatus
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.getHybridWebViewUrlTagName
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.util.utils.humanizeBitrate
import com.github.mytv.core.util.utils.isIPv6
import java.util.Locale

/**
 * 播放状态 Tag 组：收藏/时移/回看/融合/线路序号/线路类型、画质增强（超分、插帧、目标帧率）、
 * 画质与音轨（判定见 [playerQualityTags]）、帧率与码率。
 *
 * 横屏频道信息浮层与竖屏「正在播放」卡共用这一份，两边不再各写一套、也不会再出现一边有一边没有。
 *
 * @param showPlaybackStateTags 收藏、时移、回看三类；竖屏卡片已用爱心按钮、「回放 · 台名」前缀
 *   与视频角 LiveBadge 表达同一件事，传 false 免得同一张卡里重复
 * @param showLineIndexTag 「当前线路/总线路数」（如 1/3）；竖屏卡片底部已有同带序号的线路分体
 *   按钮，传 false 免得同一张卡里重复
 * @param mediaInfoMustFitOneRow 帧率与码率只在所有 Tag 能排成一行时出现，放不下就整组省略
 *   （横屏浮层是压在视频上的一行，必须收着）；竖屏卡片本来就允许换行，传 false 让它们始终显示
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerTags(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    isFavoriteProvider: () -> Boolean = { false },
    showPlaybackStateTags: Boolean = true,
    showLineIndexTag: Boolean = true,
    mediaInfoMustFitOneRow: Boolean = true,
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
            // 退回实测视频流码率（不是网速），取不到才不显示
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
        if (showPlaybackStateTags && isFavoriteProvider()) {
            Tag(
                imageVector = FavoriteStarIcon,
                text = stringResource(R.string.ui_channel_info_favorited),
                size = TagSize.Large,
                colors = tagColors,
            )
        }

        if (showPlaybackStateTags && isInTimeShift) {
            Tag(stringResource(R.string.ui_channel_info_time_shift), size = TagSize.Large, colors = tagColors)
        }

        if (showPlaybackStateTags && (line.supportPlayback || currentPlaybackEpgProgramme != null)) {
            Tag(stringResource(R.string.ui_channel_info_replay), size = TagSize.Large, colors = tagColors)
        }

        // 融合频道放在线路标签前面；声音一路全部播不出、改用画面源原声时换成「原声」
        if (line.fusionId != null) {
            val originalAudio = FusionPlaybackStatus.originalAudioFusionId == line.fusionId
            Tag(
                stringResource(
                    if (originalAudio) R.string.ui_player_view_tag_fusion_original_audio
                    else R.string.ui_player_view_tag_fusion,
                ),
                size = TagSize.Large,
                colors = tagColors,
            )
        }

        if (showLineIndexTag && channel.lineList.size > 1) {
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
                imageVector = Outlined.VideoEnhancementFsr,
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

    if (mediaInfoMustFitOneRow) {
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
    } else {
        // 竖屏卡片允许换行，帧率与码率始终显示
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            baseTags()
            mediaInfoTags.forEach { mediaInfoTag ->
                Tag(mediaInfoTag, size = TagSize.Large, colors = tagColors)
            }
        }
    }
}
