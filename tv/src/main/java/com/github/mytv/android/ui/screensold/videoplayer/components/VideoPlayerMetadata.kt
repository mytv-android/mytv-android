package com.github.mytv.android.ui.screensold.videoplayer.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.util.utils.humanizeBitrate
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeSuperResolutionModelManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeAiSuperResolution
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeState
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun VideoPlayerMetadata(
    modifier: Modifier = Modifier,
    metadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    realtimeFrameRateProvider: () -> Float? = { null },
    asrAheadLeadMsProvider: () -> Long? = { null },
) {
    val metadata = metadataProvider()
    val realtimeBitrate = realtimeBitrateProvider()
    val realtimeFrameRate = realtimeFrameRateProvider()
    val asrAheadLeadMs = asrAheadLeadMsProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val realtimeModelState by RealtimeSuperResolutionModelManager.state.collectAsState()
    val aiBackend by RealtimeAiSuperResolution.activeBackend.collectAsState()
    val rifeRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.RIFE)
        .collectAsState()
    val esrganRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
        .collectAsState()
    val selectedSuperResolution = Configs.videoPlayerSuperResolutionMode
    val selectedFrameInterpolation = Configs.videoPlayerFrameInterpolationMode
    val activeSuperResolution = RealtimeVulkanEnhancementRuntimeManager
        .effectiveSuperResolutionMode(selectedSuperResolution)
    val activeFrameInterpolation = RealtimeVulkanEnhancementRuntimeManager
        .effectiveFrameInterpolationMode(selectedFrameInterpolation)

    // 不画实底卡片：文字直接放在调用方给的左边缘渐变上
    CompositionLocalProvider(
        LocalTextStyle provides MaterialTheme.typography.bodySmall,
        LocalContentColor provides dynamicCinema.videoOverlay.content,
    ) {
        Box(modifier = modifier) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column {
                    Text(
                        stringResource(R.string.ui_player_view_debug_video_enhancement),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Column(modifier = Modifier.padding(start = 10.dp)) {
                        Text(
                            stringResource(
                                R.string.ui_player_view_debug_super_resolution_path,
                                stringResource(selectedSuperResolution.labelResId),
                            ),
                        )
                        Text(
                            stringResource(
                                R.string.ui_player_view_debug_frame_interpolation_path,
                                stringResource(selectedFrameInterpolation.labelResId),
                            ),
                        )
                        Text(
                            stringResource(
                                R.string.ui_player_view_debug_active_super_resolution_path,
                                stringResource(activeSuperResolution.labelResId),
                            ),
                        )
                        Text(
                            stringResource(
                                R.string.ui_player_view_debug_active_frame_interpolation_path,
                                stringResource(activeFrameInterpolation.labelResId),
                            ),
                        )
                        if (selectedFrameInterpolation !=
                            Configs.VideoPlayerFrameInterpolationMode.OFF
                        ) {
                            Text(
                                stringResource(
                                    R.string.ui_player_view_debug_interpolation_target_fps,
                                    stringResource(
                                        Configs.videoPlayerInterpolationTargetFps.labelResId,
                                    ),
                                ),
                            )
                        }
                        if (selectedSuperResolution ==
                            Configs.VideoPlayerSuperResolutionMode.AI_LITE
                        ) {
                            Text(
                                stringResource(
                                    R.string.ui_player_view_debug_ai_model_state,
                                    realtimeModelState.debugLabel(),
                                ),
                            )
                            Text(
                                stringResource(
                                    R.string.ui_player_view_debug_ai_backend,
                                    aiBackend.debugLabel(),
                                ),
                            )
                        }
                        if (selectedSuperResolution ==
                            Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN
                        ) {
                            Text(
                                stringResource(
                                    R.string.ui_player_view_debug_vulkan_runtime_state,
                                    stringResource(selectedSuperResolution.labelResId),
                                    esrganRuntimeState.debugLabel(
                                        RealtimeVulkanRuntimeKind.REAL_ESRGAN,
                                    ),
                                ),
                            )
                        }
                        if (selectedFrameInterpolation ==
                            Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN
                        ) {
                            Text(
                                stringResource(
                                    R.string.ui_player_view_debug_vulkan_runtime_state,
                                    stringResource(selectedFrameInterpolation.labelResId),
                                    rifeRuntimeState.debugLabel(
                                        RealtimeVulkanRuntimeKind.RIFE,
                                    ),
                                ),
                            )
                        }
                    }
                }

                metadata.video?.let { nnVideo ->
                Column {
                    Text("视频", style = MaterialTheme.typography.titleMedium)
                    Column(modifier = Modifier.padding(start = 10.dp)) {
                        nnVideo.width?.let { nnWidth -> Text("分辨率: ${nnWidth}x${nnVideo.height}") }
                        nnVideo.language?.let { nnLanguage -> Text("语言: $nnLanguage") }
                        nnVideo.color?.let { nnColor -> Text("颜色空间: $nnColor") }
                        (nnVideo.frameRate?.takeIf { it > 0 } ?: realtimeFrameRate)?.let { nnFrameRate ->
                            Text("帧率: $nnFrameRate")
                        }
                        nnVideo.fieldsPerSecond?.takeIf { it > 0 }?.let { nnFieldsPerSecond -> Text("场率: $nnFieldsPerSecond") }
                        Text("扫描方式: ${nnVideo.scanType.label}")
                        nnVideo.targetRefreshRate?.let { nnTargetRefreshRate -> Text("目标刷新率: $nnTargetRefreshRate") }
                        (nnVideo.bitrate?.takeIf { it > 0 } ?: realtimeBitrate)?.let { nnBitrate ->
                            Text("码率: ${nnBitrate.humanizeBitrate()}")
                        }
                        nnVideo.mimeType?.let { nnMimeType -> Text("编码: $nnMimeType") }
                        nnVideo.decoder?.let { nnDecoder -> Text("解码器: $nnDecoder") }
                    }
                }
            }

            metadata.audio?.let { nnAudio ->
                Column {
                    Text("音频", style = MaterialTheme.typography.titleMedium)
                    Column(modifier = Modifier.padding(start = 10.dp)) {
                        nnAudio.channels?.let { nnChannels -> Text("声道数: $nnChannels") }
                        nnAudio.language?.let { nnLanguage -> Text("语言: $nnLanguage") }
                        nnAudio.sampleRate?.let { nnSampleRate -> Text("采样率: $nnSampleRate Hz") }
                        nnAudio.bitrate?.let { nnBitrate -> Text("比特率: ${nnBitrate.humanizeBitrate()}") }
                        nnAudio.mimeType?.let { nnMimeType -> Text("编码: $nnMimeType") }
                        nnAudio.decoder?.let { nnDecoder -> Text("解码器: $nnDecoder") }
                    }
                }
            }
            metadata.subtitleTracks?.let { nnSubtitleTracks ->
                Column {
                    Text("字幕", style = MaterialTheme.typography.titleMedium)
                    Column(modifier = Modifier.padding(start = 10.dp)) {
                        Text("字幕数: ${nnSubtitleTracks.size}")
                        nnSubtitleTracks.forEach { nnSubtitle ->
                            nnSubtitle.language?.let { language -> Text("语言: $language") }
                        }
                    }
                }
            }
            asrAheadLeadMs?.let { nnLeadMs ->
                Column {
                    Text(
                        stringResource(R.string.ui_player_view_debug_asr_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Column(modifier = Modifier.padding(start = 10.dp)) {
                        Text(
                            stringResource(
                                R.string.ui_player_view_debug_asr_ahead_lead,
                                nnLeadMs / 1000f,
                                Configs.videoPlayerASRLeadTimeMs / 1000f,
                            ),
                        )
                    }
                }
            }
            }
        }
    }
}

/**
 * 竖屏「更多 → 播放器信息」的底部弹层（竖屏画面太小，不叠 [VideoPlayerMetadata] 浮层）。
 * 条目、文案与兜底规则同 [VideoPlayerMetadata]，两边增删条目要一起改；这里按「标签 + 值」两列排，
 * 视频放最前，长值换行不截断，没有数据的分组不出现。数据都是可观察状态，弹层开着也会实时刷新。
 */
@Composable
fun VideoPlayerMetadataSheet(
    modifier: Modifier = Modifier,
    metadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    realtimeFrameRateProvider: () -> Float? = { null },
    asrAheadLeadMsProvider: () -> Long? = { null },
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
) {
    Drawer(
        modifier = modifier,
        onDismissRequest = onClose,
        position = DrawerPosition.Bottom,
        hazeState = hazeState,
        header = { Text(stringResource(R.string.ui_portrait_tile_player_info)) },
    ) {
        VideoPlayerMetadataList(
            metadataProvider = metadataProvider,
            realtimeBitrateProvider = realtimeBitrateProvider,
            realtimeFrameRateProvider = realtimeFrameRateProvider,
            asrAheadLeadMsProvider = asrAheadLeadMsProvider,
        )
    }
}

@Composable
private fun VideoPlayerMetadataList(
    metadataProvider: () -> VideoPlayer.Metadata,
    realtimeBitrateProvider: () -> Int?,
    realtimeFrameRateProvider: () -> Float?,
    asrAheadLeadMsProvider: () -> Long?,
) {
    val metadata = metadataProvider()
    val realtimeBitrate = realtimeBitrateProvider()
    val realtimeFrameRate = realtimeFrameRateProvider()
    val asrAheadLeadMs = asrAheadLeadMsProvider()
    val realtimeModelState by RealtimeSuperResolutionModelManager.state.collectAsState()
    val aiBackend by RealtimeAiSuperResolution.activeBackend.collectAsState()
    val rifeRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.RIFE)
        .collectAsState()
    val esrganRuntimeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
        .collectAsState()
    val selectedSuperResolution = Configs.videoPlayerSuperResolutionMode
    val selectedFrameInterpolation = Configs.videoPlayerFrameInterpolationMode
    val activeSuperResolution = RealtimeVulkanEnhancementRuntimeManager
        .effectiveSuperResolutionMode(selectedSuperResolution)
    val activeFrameInterpolation = RealtimeVulkanEnhancementRuntimeManager
        .effectiveFrameInterpolationMode(selectedFrameInterpolation)

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        metadata.video?.let { nnVideo ->
            MetadataSection("视频") {
                nnVideo.width?.let { nnWidth -> MetadataRow("分辨率", "${nnWidth}x${nnVideo.height}") }
                nnVideo.language?.let { nnLanguage -> MetadataRow("语言", nnLanguage) }
                nnVideo.color?.let { nnColor -> MetadataRow("颜色空间", nnColor) }
                (nnVideo.frameRate?.takeIf { it > 0 } ?: realtimeFrameRate)?.let { nnFrameRate ->
                    MetadataRow("帧率", "$nnFrameRate")
                }
                nnVideo.fieldsPerSecond?.takeIf { it > 0 }?.let { nnFieldsPerSecond ->
                    MetadataRow("场率", "$nnFieldsPerSecond")
                }
                MetadataRow("扫描方式", nnVideo.scanType.label)
                nnVideo.targetRefreshRate?.let { nnTargetRefreshRate -> MetadataRow("目标刷新率", "$nnTargetRefreshRate") }
                (nnVideo.bitrate?.takeIf { it > 0 } ?: realtimeBitrate)?.let { nnBitrate ->
                    MetadataRow("码率", nnBitrate.humanizeBitrate())
                }
                nnVideo.mimeType?.let { nnMimeType -> MetadataRow("编码", nnMimeType) }
                nnVideo.decoder?.let { nnDecoder -> MetadataRow("解码器", nnDecoder) }
            }
        }

        metadata.audio?.let { nnAudio ->
            MetadataSection("音频") {
                nnAudio.channels?.let { nnChannels -> MetadataRow("声道数", "$nnChannels") }
                nnAudio.language?.let { nnLanguage -> MetadataRow("语言", nnLanguage) }
                nnAudio.sampleRate?.let { nnSampleRate -> MetadataRow("采样率", "$nnSampleRate Hz") }
                nnAudio.bitrate?.let { nnBitrate -> MetadataRow("比特率", nnBitrate.humanizeBitrate()) }
                nnAudio.mimeType?.let { nnMimeType -> MetadataRow("编码", nnMimeType) }
                nnAudio.decoder?.let { nnDecoder -> MetadataRow("解码器", nnDecoder) }
            }
        }

        if (metadata.subtitleTracks.isNotEmpty()) {
            MetadataSection("字幕") {
                MetadataRow("字幕数", "${metadata.subtitleTracks.size}")
                metadata.subtitleTracks.forEach { nnSubtitle ->
                    nnSubtitle.language?.let { language -> MetadataRow("语言", language) }
                }
            }
        }

        MetadataSection(stringResource(R.string.ui_player_view_debug_video_enhancement)) {
            MetadataLineRow(
                stringResource(
                    R.string.ui_player_view_debug_super_resolution_path,
                    stringResource(selectedSuperResolution.labelResId),
                ),
            )
            MetadataLineRow(
                stringResource(
                    R.string.ui_player_view_debug_frame_interpolation_path,
                    stringResource(selectedFrameInterpolation.labelResId),
                ),
            )
            MetadataLineRow(
                stringResource(
                    R.string.ui_player_view_debug_active_super_resolution_path,
                    stringResource(activeSuperResolution.labelResId),
                ),
            )
            MetadataLineRow(
                stringResource(
                    R.string.ui_player_view_debug_active_frame_interpolation_path,
                    stringResource(activeFrameInterpolation.labelResId),
                ),
            )
            if (selectedFrameInterpolation != Configs.VideoPlayerFrameInterpolationMode.OFF) {
                MetadataLineRow(
                    stringResource(
                        R.string.ui_player_view_debug_interpolation_target_fps,
                        stringResource(Configs.videoPlayerInterpolationTargetFps.labelResId),
                    ),
                )
            }
            if (selectedSuperResolution == Configs.VideoPlayerSuperResolutionMode.AI_LITE) {
                MetadataLineRow(
                    stringResource(R.string.ui_player_view_debug_ai_model_state, realtimeModelState.debugLabel()),
                )
                MetadataLineRow(
                    stringResource(R.string.ui_player_view_debug_ai_backend, aiBackend.debugLabel()),
                )
            }
            if (selectedSuperResolution == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN) {
                MetadataLineRow(
                    stringResource(
                        R.string.ui_player_view_debug_vulkan_runtime_state,
                        stringResource(selectedSuperResolution.labelResId),
                        esrganRuntimeState.debugLabel(RealtimeVulkanRuntimeKind.REAL_ESRGAN),
                    ),
                )
            }
            if (selectedFrameInterpolation == Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN) {
                MetadataLineRow(
                    stringResource(
                        R.string.ui_player_view_debug_vulkan_runtime_state,
                        stringResource(selectedFrameInterpolation.labelResId),
                        rifeRuntimeState.debugLabel(RealtimeVulkanRuntimeKind.RIFE),
                    ),
                )
            }
        }

        asrAheadLeadMs?.let { nnLeadMs ->
            MetadataSection(stringResource(R.string.ui_player_view_debug_asr_title)) {
                MetadataLineRow(
                    stringResource(
                        R.string.ui_player_view_debug_asr_ahead_lead,
                        nnLeadMs / 1000f,
                        Configs.videoPlayerASRLeadTimeMs / 1000f,
                    ),
                )
            }
        }
    }
}

/** 分组：标题 titleSmall 加粗、主题色，下面是若干 [MetadataRow] */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MetadataSection(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            text = title,
            modifier = Modifier.padding(bottom = 4.dp),
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
        )
        content()
    }
}

/** 一行「标签 + 值」：标签次要色占 36%，值占其余并按需换行，数字等宽 */
@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(0.36f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(0.64f),
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        )
    }
}

/**
 * 把横屏那行「标签：值」拆成 [MetadataRow]：在第一个冒号（全角或半角）处拆开。
 * 三种语言的这些文案都是标签在前、值在后；值里本身带冒号（如英文的「Super Resolution: Off」）也不受影响。
 */
@Composable
private fun MetadataLineRow(line: String) {
    val colon = line.indexOfFirst { it == ':' || it == '：' }
    if (colon < 0) {
        MetadataRow(line, "")
    } else {
        MetadataRow(line.substring(0, colon).trimEnd(), line.substring(colon + 1).trim())
    }
}

@Composable
private fun RealtimeSuperResolutionModelManager.State.debugLabel(): String {
    return when (this) {
        RealtimeSuperResolutionModelManager.State.NotDownloaded -> stringResource(
            R.string.ui_player_view_debug_ai_model_not_downloaded,
        )
        is RealtimeSuperResolutionModelManager.State.Downloading -> stringResource(
            R.string.ui_player_view_debug_ai_model_downloading,
            (progress * 100).toInt(),
        )
        RealtimeSuperResolutionModelManager.State.Ready -> stringResource(
            R.string.ui_player_view_debug_ai_model_ready,
        )
        is RealtimeSuperResolutionModelManager.State.Error -> stringResource(
            R.string.ui_player_view_debug_ai_model_error,
            message,
        )
    }
}

@Composable
private fun RealtimeAiSuperResolution.ActiveBackend?.debugLabel(): String {
    return when (this) {
        RealtimeAiSuperResolution.ActiveBackend.NNAPI ->
            stringResource(R.string.ui_player_view_debug_ai_backend_nnapi)
        RealtimeAiSuperResolution.ActiveBackend.CPU ->
            stringResource(R.string.ui_player_view_debug_ai_backend_cpu)
        null -> stringResource(R.string.ui_player_view_debug_ai_backend_not_started)
    }
}

@Composable
private fun RealtimeVulkanRuntimeState.debugLabel(
    kind: RealtimeVulkanRuntimeKind,
): String {
    return when (this) {
        ComponentState.NotDownloaded ->
            stringResource(R.string.ui_player_view_debug_vulkan_runtime_not_downloaded)
        is ComponentState.Downloading ->
            stringResource(
                R.string.ui_player_view_debug_vulkan_runtime_downloading,
                (progress * 100).toInt(),
            )
        ComponentState.Verifying ->
            stringResource(R.string.ui_player_view_debug_vulkan_runtime_verifying)
        ComponentState.Extracting ->
            stringResource(R.string.ui_player_view_debug_vulkan_runtime_extracting)
        ComponentState.Loading ->
            stringResource(R.string.ui_player_view_debug_vulkan_runtime_loading)
        ComponentState.Ready -> stringResource(
            if (RealtimeVulkanEnhancementRuntimeManager.isReady(kind)) {
                R.string.ui_player_view_debug_vulkan_runtime_ready
            } else {
                R.string.ui_player_view_debug_vulkan_runtime_loading
            },
        )
        is ComponentState.Error ->
            stringResource(R.string.ui_player_view_debug_vulkan_runtime_error, message)
    }
}

@Preview
@Composable
private fun VideoMetadataPreview() {
    MyTvTheme {
        VideoPlayerMetadata(
            metadataProvider = {
                VideoPlayer.Metadata(
                    video = VideoPlayer.Metadata.Video(
                        width = 1920,
                        height = 1080,
                        color = "BT2020/Limited range/HLG/8/8",
                        bitrate = 10605096,
                        mimeType = "video/hevc",
                        decoder = "c2.goldfish.h264.decoder",
                    ),

                    audio = VideoPlayer.Metadata.Audio(
                        channels = 2,
                        sampleRate = 32000,
                        bitrate = 256 * 1024,
                        mimeType = "audio/mp4a-latm",
                    ),
                )
            }
        )
    }
}
