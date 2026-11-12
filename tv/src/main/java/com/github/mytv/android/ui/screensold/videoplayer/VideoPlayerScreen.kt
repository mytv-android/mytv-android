package com.github.mytv.android.ui.screensold.videoplayer

import android.graphics.PixelFormat
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import android.util.TypedValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppThemeWrapper
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.videoplayer.components.VideoPlayerCenterOverlay
import com.github.mytv.android.ui.screensold.videoplayer.components.VideoPlayerComponentNotReady
import com.github.mytv.android.ui.screensold.videoplayer.components.VideoPlayerError
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.screensold.videoplayer.components.VideoPlayerMetadata
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.FsVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.MpvVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.IjkVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.android.ui.screensold.videoplayer.player.VLCVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.WebViewVideoPlayer
import com.github.mytv.android.ui.screensold.webview.WebViewScreen
import com.github.mytv.android.ui.screensold.webview.WebViewScreen_X5
import com.github.mytv.core.data.entities.channel.ChannelLine
import android.widget.Toast
import android.content.Intent
import android.content.Context
import com.github.mytv.android.X5CorePreLoadService
import com.github.mytv.android.R
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.Configs
import kotlinx.coroutines.delay

/**
 * 音频屏保触发条件：开关开启，且当前流已确认没有视频轨。
 * 轨道列表未就绪（还没探测到）时不触发，避免起播瞬间误把正常频道判成纯音频。
 */
internal fun shouldShowAudioScreensaver(
    enabled: Boolean,
    videoTracks: List<VideoPlayer.Metadata.Video>,
    tracksReady: Boolean,
): Boolean = enabled && tracksReady && videoTracks.isEmpty()

/**
 * AAC 优先：在多音轨里挑第一条 AAC。
 * Media3 的 mime 是 "audio/mp4a-latm"，IJK 是裸 codec 名 "aac"，两种都认；
 * VLC 3.x 的轨道描述不带编码，返回 null，保持播放器默认选择。
 */
internal fun List<VideoPlayer.Metadata.Audio>.preferredAacTrack(): VideoPlayer.Metadata.Audio? =
    firstOrNull { it.mimeType.isAacAudio() }

private fun String?.isAacAudio(): Boolean {
    val codec = this?.substringAfter('/')?.lowercase() ?: return false
    return codec == "aac" || codec == "mp4a-latm" || codec.startsWith("mp4a.")
}

private fun preInitX5Core(context: Context) {
    val intent = Intent(context, X5CorePreLoadService::class.java)
    X5CorePreLoadService.enqueueWork(context, intent)
}

/**
 * The app's subtitle vertical position setting (bottomPaddingFraction) is applied by
 * [SubtitleView] only when the cue has no embedded line position; cues from DASH/TTML,
 * WebVTT and similar in-stream subtitle tracks always carry one (region origin), which
 * silently overrides the setting. Strip the embedded line from text cues before handing
 * them to the app's subtitle view so the setting stays in control. Bitmap cues keep their
 * line: they are positioned by it and would jump to the top without one.
 */
@OptIn(UnstableApi::class)
private fun List<Cue>.withoutEmbeddedLine(): List<Cue> = map { cue ->
    if (cue.bitmap == null && cue.line != Cue.DIMEN_UNSET) {
        cue.buildUpon()
            .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
            .setLineAnchor(Cue.TYPE_UNSET)
            .build()
    } else {
        cue
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    modifier: Modifier = Modifier,
    state: VideoPlayerState = rememberVideoPlayerState(),
    showMetadataProvider: () -> Boolean = { false },
    forceTextureView: Boolean = false,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    closeTempChannelScreen: () -> Unit = { },
    onSelect: () -> Unit = { },
    onLongSelect: () -> Unit = { },
) {
    key(state.instance){
        // 竖屏点全屏时 Activity 直接请求横屏，Compose 内容已按横屏摆好，但 AndroidView 可能仍按
        // 转屏前的位置摆放（Android 11 实测：视频/字幕层整体下移一个状态栏高度，换台重建 Surface
        // 时才暴露）。横竖屏切换后让摆放位置抖动 1px 再复位，强制 AndroidView 重新摆放一次。
        val isPortrait = isPortraitLayout()
        var layoutNudge by remember { mutableStateOf(0) }
        var isFirstLayoutMode by remember { mutableStateOf(true) }
        LaunchedEffect(isPortrait) {
            if (isFirstLayoutMode) {
                isFirstLayoutMode = false
                return@LaunchedEffect
            }
            repeat(3) {
                withFrameNanos { }
                layoutNudge = 1
                withFrameNanos { }
                layoutNudge = 0
                delay(120)
            }
        }

        if (state.instance is WebViewVideoPlayer) {
            val context = LocalContext.current
            val isX5Available = com.tencent.smtt.sdk.QbSdk.canLoadX5(context)
            if (Configs.webViewCore == Configs.WebViewCore.X5 && !isX5Available){
                Configs.webViewCore = Configs.WebViewCore.SYSTEM
                Toast.makeText(
                    context,
                    context.getString(R.string.ui_x5_core_preload_not_supported),
                    Toast.LENGTH_LONG
                ).show()
                preInitX5Core(context)
            }
            when (Configs.webViewCore) {
                Configs.WebViewCore.SYSTEM -> {
                    WebViewScreen(
                        lineProvider = lineProvider,
                        state = state,
                        showMetadataProvider = showMetadataProvider,
                        closeTempChannelScreen = closeTempChannelScreen,
                    )
                }
                Configs.WebViewCore.X5 -> {
                    WebViewScreen_X5(
                        lineProvider = lineProvider,
                        state = state,
                        showMetadataProvider = showMetadataProvider,
                        closeTempChannelScreen = closeTempChannelScreen,
                        onSelect = onSelect,
                        onLongSelect = onLongSelect,
                    )
                }
            }
            return
        }

        val context = LocalContext.current
        // 音频屏保：纯音频频道关掉视频轨（SurfaceView 不渲染，不会被 Compose 遮罩盖住），
        // 再铺上当前主题背景。切回带画面的频道时重新打开视频轨。
        val audioScreensaver = shouldShowAudioScreensaver(
            enabled = Configs.videoPlayerAudioScreensaver,
            videoTracks = state.metadata.videoTracks,
            tracksReady = state.metadata.audioTracks.isNotEmpty(),
        )
        LaunchedEffect(audioScreensaver) {
            state.setVideoTrackEnabled(!audioScreensaver)
        }
        // Keep IJK on an opaque SurfaceView from the start. Hardware HDR formats use the
        // MediaCodec -> Surface path; software-decoded PQ/HLG uses the GLES SDR tone map
        // on the same SurfaceView. TextureView is intentionally not used for either path.
        val useTextureView = state.instance !is IjkVideoPlayer &&
            state.instance !is MpvVideoPlayer &&
            (forceTextureView || Configs.videoPlayerRenderMode == Configs.VideoPlayerRenderMode.TEXTURE_VIEW)
        val useVideoEnhancement = Configs.videoPlayerSuperResolutionMode.isRuntimeSupported ||
            Configs.videoPlayerFrameInterpolationMode.isRuntimeSupported
        // GL 直通：增强全关时也强制走 GL 输出。部分盒子的视频层把有限范围 YUV 合成得偏白，
        // SurfaceTexture 采样这条路和 TextureView 同源，可以绕开。
        val useGlSurfaceView = !useVideoEnhancement &&
            Configs.videoPlayerRenderMode == Configs.VideoPlayerRenderMode.GL_SURFACE_VIEW
        Box(
            modifier = modifier
                .fillMaxSize()
                // 画面外的留边（原始/4:3/16:9 等比例模式）与出画前背景必须是纯黑，不随主题走
                .background(Color.Black),
        ) {
            val displayModeModifier = when (state.displayMode) {
                VideoPlayerDisplayMode.ORIGINAL -> Modifier.aspectRatio(state.aspectRatio)
                VideoPlayerDisplayMode.FILL -> Modifier.fillMaxSize()
                VideoPlayerDisplayMode.CROP -> Modifier
                    .fillMaxWidth()
                    .aspectRatio(state.aspectRatio)

                VideoPlayerDisplayMode.FOUR_THREE -> Modifier.aspectRatio(4f / 3)
                VideoPlayerDisplayMode.SIXTEEN_NINE -> Modifier.aspectRatio(16f / 9)
                VideoPlayerDisplayMode.WIDE -> Modifier.aspectRatio(2.35f / 1)
            }
            if (audioScreensaver) {
                // 视频轨已关闭，Surface 不再出画；铺当前主题背景替代黑屏。
                AppThemeWrapper {}
            } else if (useVideoEnhancement || useGlSurfaceView) {
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(displayModeModifier)
                        .offset { IntOffset(0, layoutNudge) },
                    factory = { VideoEnhancementSurfaceView(context) },
                    update = { view ->
                        view.setEnhancementModes(
                            superResolution = Configs.videoPlayerSuperResolutionMode,
                            frameInterpolation = Configs.videoPlayerFrameInterpolationMode,
                            interpolationTargetFps = Configs.videoPlayerInterpolationTargetFps,
                        )
                        state.setVideoEnhancementView(view)
                    },
                )
            } else if(useTextureView){
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(displayModeModifier)
                        .offset { IntOffset(0, layoutNudge) },
                    factory = {
                        if (state.instance is VLCVideoPlayer) VlcTextureView(context)
                        else TextureView(context)
                    },
                    update = { state.setVideoView(it) },
                )
            }else{
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(displayModeModifier)
                        .offset { IntOffset(0, layoutNudge) },
                    factory = {
                        // Keep the primary video Surface opaque/default-format. The translucent
                        // format below remains limited to VLC's separate subtitle overlay Surface.
                        SurfaceView(context)
                    },
                    update = { state.setVideoView(it) },
                )
            }
            if (state.instance is Media3VideoPlayer || state.instance is IjkVideoPlayer ||
                state.instance is FsVideoPlayer || state.instance is MpvVideoPlayer
            ) {
                val subtitleStyle = settingsVM.uiVideoPlayerSubtitle
                AndroidView(
                    modifier = Modifier.offset { IntOffset(0, layoutNudge) },
                    factory = { SubtitleView(context) },
                    update = { subtitleView ->
                        if (subtitleStyle.useSystemDefault) {
                            subtitleView.setUserDefaultStyle()
                            subtitleView.setUserDefaultTextSize()
                        } else {
                            subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, subtitleStyle.textSize)
                            subtitleView.setStyle(subtitleStyle.style)
                        }
                        subtitleView.setApplyEmbeddedStyles(subtitleStyle.isApplyEmbeddedStyles)
                        subtitleView.setApplyEmbeddedFontSizes(subtitleStyle.isApplyEmbeddedStyles)
                        subtitleView.setBottomPaddingFraction(subtitleStyle.bottomPaddingFraction)
                        state.instance.onCues { cues ->
                            // FS/MPV 的译文 cue 靠 line 定位在内核原生字幕上方，不能剥掉 line。
                            subtitleView.setCues(
                                if (state.instance is FsVideoPlayer || state.instance is MpvVideoPlayer) cues
                                else cues.withoutEmbeddedLine(),
                            )
                        }
                    },
                )
            } else if (state.instance is VLCVideoPlayer) {
                val subtitleStyle = settingsVM.uiVideoPlayerSubtitle
                if (useTextureView) {
                    AndroidView(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .then(displayModeModifier)
                            .offset { IntOffset(0, layoutNudge) },
                        factory = { VlcTextureView(it).apply { isOpaque = false } },
                        update = { state.setSubtitleView(it) },
                    )
                } else {
                    AndroidView(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .then(displayModeModifier)
                            .offset { IntOffset(0, layoutNudge) },
                        factory = { nativeSubtitleView ->
                            SurfaceView(nativeSubtitleView).apply {
                                // Keep embedded subtitles above the video Surface but below app views.
                                setZOrderMediaOverlay(true)
                                holder.setFormat(PixelFormat.TRANSLUCENT)
                            }
                        },
                        update = { state.setSubtitleView(it) },
                    )
                }
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(displayModeModifier)
                        .offset { IntOffset(0, layoutNudge) },
                    factory = { SubtitleView(it) },
                    update = { subtitleView ->
                        // This ordinary View is composed after the native SurfaceView, so app
                        // ASR/translation cues deterministically overlay embedded VLC subtitles.
                        if (subtitleStyle.useSystemDefault) {
                            subtitleView.setUserDefaultStyle()
                            subtitleView.setUserDefaultTextSize()
                        } else {
                            subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, subtitleStyle.textSize)
                            subtitleView.setStyle(subtitleStyle.style)
                        }
                        subtitleView.setApplyEmbeddedStyles(subtitleStyle.isApplyEmbeddedStyles)
                        subtitleView.setApplyEmbeddedFontSizes(subtitleStyle.isApplyEmbeddedStyles)
                        subtitleView.setBottomPaddingFraction(subtitleStyle.bottomPaddingFraction)
                        state.instance.onCues { cues ->
                            subtitleView.post { subtitleView.setCues(cues) }
                        }
                    },
                )
            }
        }

        // 组件状态用 collectAsState 订阅：currentState() 是一次性读值，不触发重组，
        // 组件下载/加载完成后提示不会消失（看起来一直"正在加载组件"）
        val componentState = when (state.instance) {
            is VLCVideoPlayer -> NativeLibraryManager.state(NativeComponent.VLC).collectAsState().value
            is IjkVideoPlayer -> NativeLibraryManager.state(NativeComponent.IJK).collectAsState().value
            is FsVideoPlayer -> NativeLibraryManager.state(NativeComponent.FSPLAYER).collectAsState().value
            is MpvVideoPlayer -> NativeLibraryManager.state(NativeComponent.MPV).collectAsState().value
            else -> null
        }
        val componentAutoDownload = when (state.instance) {
            is VLCVideoPlayer -> NativeComponent.VLC.autoDownload
            is IjkVideoPlayer -> NativeComponent.IJK.autoDownload
            is FsVideoPlayer -> NativeComponent.FSPLAYER.autoDownload
            is MpvVideoPlayer -> NativeComponent.MPV.autoDownload
            else -> false
        }
        VideoPlayerScreenCover(
            showMetadataProvider = showMetadataProvider,
            metadataProvider = state::metadata,
            realtimeBitrateProvider = state::realtimeBitrate,
            realtimeFrameRateProvider = state::realtimeFrameRate,
            asrAheadLeadMsProvider = state::asrAheadLeadMs,
            errorProvider = state::error,
            errorDetailProvider = state::errorDetail,
            componentNotReadyProvider = { state.componentNotReady },
            componentStateProvider = { componentState },
            componentAutoDownloadProvider = { componentAutoDownload },
            loadingMessageProvider = {
                if (state.error != null && !isComponentRecovering(componentState, componentAutoDownload)) null
                else videoPlayerLoadingMessage(
                    isBuffering = state.isBuffering,
                    componentState = componentState,
                    autoDownload = componentAutoDownload,
                )
            },
        )
    }
}

@Composable
fun VideoPlayerScreenCover(
    modifier: Modifier = Modifier,
    showMetadataProvider: () -> Boolean = { false },
    metadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    realtimeFrameRateProvider: () -> Float? = { null },
    asrAheadLeadMsProvider: () -> Long? = { null },
    errorProvider: () -> String? = { null },
    errorDetailProvider: () -> String? = { null },
    componentNotReadyProvider: () -> NativeComponent? = { null },
    componentStateProvider: () -> ComponentState? = { null },
    componentAutoDownloadProvider: () -> Boolean = { false },
    loadingMessageProvider: () -> String? = { null },
) {
    val childPadding = rememberChildPadding()

    Box(modifier = modifier.fillMaxSize()) {
        Visibility(showMetadataProvider) {
            // 播放器信息不画卡片：左边缘渐变托底，宽度 = 内容列 + SideExtent
            Box(modifier = Modifier.fillMaxHeight()) {
                VideoOverlayScrim(
                    edge = VideoOverlayEdge.Start,
                    modifier = Modifier.matchParentSize(),
                )
                VideoPlayerMetadata(
                    modifier = Modifier.padding(start = childPadding.start, top = childPadding.top, end = VideoOverlayScrimDefaults.SideExtent),
                    metadataProvider = metadataProvider,
                    realtimeBitrateProvider = realtimeBitrateProvider,
                    realtimeFrameRateProvider = realtimeFrameRateProvider,
                    asrAheadLeadMsProvider = asrAheadLeadMsProvider,
                )
            }
        }

        VideoPlayerLoading(
            modifier = Modifier.align(Alignment.Center),
            messageProvider = loadingMessageProvider,
        )

        val componentNotReady = componentNotReadyProvider()
        // 组件正在自动补下、补完待加载时继续显示进度，不弹「未就绪」；直到真正失败才提示
        val componentRecovering = componentNotReady != null &&
            isComponentRecovering(componentStateProvider(), componentAutoDownloadProvider())
        if (componentNotReady != null && !componentRecovering) {
            VideoPlayerComponentNotReady(
                modifier = Modifier.align(Alignment.Center),
                component = componentNotReady,
            )
        } else {
            VideoPlayerError(
                modifier = Modifier.align(Alignment.Center),
                errorProvider = errorProvider,
                errorDetailProvider = errorDetailProvider,
            )
        }
    }
}

@Composable
private fun VideoPlayerLoading(
    modifier: Modifier = Modifier,
    messageProvider: () -> String? = { null },
) {
    val message = messageProvider() ?: return
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay

    // 中心渐变托底；加载继续用共享 ProgressIndicator（M3E LoadingIndicator，低性能静态弧），颜色走主题色
    VideoPlayerCenterOverlay(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProgressIndicator(
                modifier = Modifier.size(48.dp),
                color = videoOverlay.accent,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = videoOverlay.content,
            )
        }
    }
}

/**
 * 会自动补下的内核在组件缺失/版本过期后，状态依次经过 NotDownloaded → Downloading →
 * Verifying → Extracting → Loading → Ready。这段期间播放器已挂着 COMPONENT_NOT_READY，
 * 但并不是最终失败，界面应显示进度而不是「组件未就绪」。
 */
private fun isComponentRecovering(
    componentState: ComponentState?,
    autoDownload: Boolean,
): Boolean {
    if (!autoDownload) return false
    return when (componentState) {
        is ComponentState.Downloading,
        ComponentState.Verifying,
        ComponentState.Extracting,
        ComponentState.Loading,
        ComponentState.NotDownloaded,
        -> true

        else -> false
    }
}

private fun videoPlayerLoadingMessage(
    isBuffering: Boolean,
    componentState: ComponentState?,
    autoDownload: Boolean = false,
): String? {
    return when (componentState) {
        is ComponentState.Downloading -> "正在下载组件 ${(componentState.progress * 100).toInt()}%"
        is ComponentState.Verifying -> "正在校验组件…"
        is ComponentState.Extracting -> "正在解压组件…"
        is ComponentState.Loading -> "正在加载组件…"
        // 只有会自动补下的内核才把「未下载」当成准备中，其余仍交给「组件未就绪」提示
        is ComponentState.NotDownloaded -> if (autoDownload) "正在准备组件…" else null
        ComponentState.Ready -> null
        is ComponentState.Error -> null
        null -> null
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun VideoPlayerScreenCoverPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            VideoPlayerScreenCover(
                showMetadataProvider = { true },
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
                },
                errorProvider = { "ERROR_CODE_BEHIND_LIVE_WINDOW" },
            )
        }
    }
}
