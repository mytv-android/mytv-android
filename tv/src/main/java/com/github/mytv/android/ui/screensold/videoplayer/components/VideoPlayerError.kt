package com.github.mytv.android.ui.screensold.videoplayer.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.designsystem.Icon.Filled
import kotlin.math.min

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerError(
    modifier: Modifier = Modifier,
    errorProvider: () -> String? = { null },
    errorDetailProvider: () -> String? = { null },
) {
    val errorTarget by remember(errorProvider) { derivedStateOf { errorProvider() } }
    var displayedError by remember { mutableStateOf<String?>(null) }
    var displayedDetail by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(errorTarget) {
        if (errorTarget == null) {
            displayedError = null
            displayedDetail = null
        } else {
            delay(3000)
            displayedError = errorTarget
            // 延迟后再读一次：播放器原始文本通常比错误码晚一步到达
            displayedDetail = errorDetailProvider()
        }
    }

    val error = displayedError ?: return
    val detail = displayedDetail

    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay

    // 中心渐变托底，代替不透明卡片；不加按钮，行为不变
    VideoPlayerCenterOverlay(modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                painter = painterResource(Filled.ErrorRes),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.error,
            )

            Text(
                text = "播放失败",
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = videoOverlay.content,
            )

            Text(
                text = error,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = videoOverlay.contentVariant,
                textAlign = TextAlign.Center,
            )

            // 详细信息 14sp，不再压低透明度
            detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = videoOverlay.content,
                    textAlign = TextAlign.Center,
                )
            }

            getErrorCodeDesc(error)?.let { nnDesc ->
                Text(
                    text = nnDesc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = videoOverlay.content,
                    textAlign = TextAlign.Center,
                )
            }

            Text(
                text = "请尝试切换线路或返回",
                style = MaterialTheme.typography.bodyMedium,
                color = videoOverlay.contentVariant,
            )
        }
    }
}

/**
 * 屏幕中央状态提示（播放失败、组件未就绪、加载中）的托底：中心径向渐变，不画卡片。
 * VideoOverlayScrim(Center) 是以短边为直径的圆，这里按内容区宽高拉成椭圆，四周留出淡出区。
 */
@Composable
internal fun VideoPlayerCenterOverlay(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides LocalDynamicCinemaTokens.current.videoOverlay.content) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            VideoOverlayScrim(
                edge = VideoOverlayEdge.Center,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val diameter = min(size.width, size.height)
                        if (diameter > 0f) {
                            scaleX = size.width / diameter
                            scaleY = size.height / diameter
                        }
                    },
            )

            Box(modifier = Modifier.padding(horizontal = 64.dp, vertical = 40.dp)) {
                content()
            }
        }
    }
}

private fun getErrorCodeDesc(error: String): String? {
    return when (error.substringBefore("(")) {
        "ERROR_UNSUPPORTED_TYPE" -> "不支持的视频类型，请检查视频源。"
        "ERROR_LOAD_TIMEOUT" -> "加载超时，请检查网络连接或视频源。"
        "ERROR_COMPONENT_NOT_READY" -> "播放组件未就绪，请前往设置下载。"
        "MEDIA3_ERROR_UNSPECIFIED" -> "未知错误，请稍后再试。"
        "MEDIA3_ERROR_REMOTE_ERROR" -> "远程错误，请稍后再试。"
        "MEDIA3_ERROR_BEHIND_LIVE_WINDOW" -> "实时窗口错误，请稍后再试。"
        "MEDIA3_ERROR_TIMEOUT" -> "超时错误，请稍后再试。"
        "MEDIA3_ERROR_IO_UNSPECIFIED" -> "IO错误，请稍后再试。"
        "MEDIA3_ERROR_IO_NETWORK_CONNECTION_FAILED" -> "网络连接异常或不支持IPv6，请检查网络设置。"
        "MEDIA3_ERROR_IO_NETWORK_CONNECTION_TIMEOUT" -> "网络连接超时，请检查网络设置。"
        "MEDIA3_ERROR_IO_INVALID_HTTP_CONTENT_TYPE" -> "HTTP请求返回错误类型，请检查视频源。"
        "MEDIA3_ERROR_IO_BAD_HTTP_STATUS" -> "HTTP请求返回错误状态，请检查视频源。"
        "MEDIA3_ERROR_IO_FILE_NOT_FOUND" -> "视频文件未找到，请检查视频源。"
        "MEDIA3_ERROR_IO_NO_PERMISSION" -> "没有权限访问视频文件，请检查权限设置。"
        "MEDIA3_ERROR_IO_CLEARTEXT_NOT_PERMITTED" -> "不允许使用明文访问视频文件，请检查权限设置。"
        "MEDIA3_ERROR_IO_READ_POSITION_OUT_OF_RANGE" -> "视频文件读取位置超出范围，请检查视频源。"
        "MEDIA3_ERROR_PARSING_CONTAINER_MALFORMED" -> "视频容器格式错误，请检查视频源。"
        "MEDIA3_ERROR_PARSING_MANIFEST_MALFORMED" -> "视频流清单格式错误，请检查视频源。"
        "MEDIA3_ERROR_PARSING_CONTAINER_UNSUPPORTED" -> "不支持的视频容器类型，请检查视频源。"
        "MEDIA3_ERROR_PARSING_MANIFEST_UNSUPPORTED" -> "不支持的视频流清单类型，请检查视频源。"
        "MEDIA3_ERROR_DECODER_INIT_FAILED" -> "视频解码器初始化失败，请检查视频源。"
        "MEDIA3_ERROR_DECODER_QUERY_FAILED" -> "视频解码器查询失败，请检查视频源。"
        "MEDIA3_ERROR_DECODING_FAILED" -> "视频解码失败，请检查视频源。"
        "MEDIA3_ERROR_DECODING_FORMAT_EXCEEDS_CAPABILITIES" -> "视频解码格式超出能力范围，请更换设备。"
        "MEDIA3_ERROR_DECODING_FORMAT_UNSUPPORTED" -> "不支持的视频解码格式，请检查视频源。"
        "MEDIA3_ERROR_DECODING_RESOURCES_RECLAIMED" -> "视频解码资源被回收，请检查视频源。"
        "MEDIA3_ERROR_AUDIO_TRACK_INIT_FAILED" -> "音频轨道初始化失败，请检查视频源。"
        "MEDIA3_ERROR_AUDIO_TRACK_WRITE_FAILED" -> "音频轨道写入失败，请检查视频源。"
        "MEDIA3_ERROR_AUDIO_TRACK_OFFLOAD_WRITE_FAILED" -> "音频轨道离线写入失败，请检查视频源。"
        "MEDIA3_ERROR_AUDIO_TRACK_OFFLOAD_INIT_FAILED" -> "音频轨道离线初始化失败，请检查视频源。"
        "MEDIA3_ERROR_VIDEO_FRAME_PROCESSOR_INIT_FAILED" -> "视频帧处理器初始化失败，请检查视频源。"
        "MEDIA3_ERROR_VIDEO_FRAME_PROCESSING_FAILED" -> "视频帧处理失败，请检查视频源。"
        "MEDIA3_ERROR_FAILED_RUNTIME_CHECK" -> "运行时检查失败，请检查视频源。"
        "MEDIA3_ERROR_DRM_UNSPECIFIED" -> "DRM错误，请检查视频源。"
        "MEDIA3_ERROR_DRM_LICENSE_ACQUISITION_FAILED" -> "DRM授权失败，请检查视频源。"
        "MEDIA3_ERROR_DRM_DISALLOWED_OPERATION" -> "DRM不允许的操作，请检查视频源。"
        "MEDIA3_ERROR_DRM_SYSTEM_ERROR" -> "DRM系统错误，请检查视频源。"
        "MEDIA3_ERROR_DRM_DEVICE_REVOKED" -> "DRM设备被吊销，请检查视频源。"
        "MEDIA3_ERROR_DRM_LICENSE_EXPIRED" -> "DRM授权已过期，请检查视频源。"
        "IJK_ERROR_IO" -> "IO错误，请检查网络连接或视频源。"
        "IJK_ERROR_MALFORMED" -> "数据格式错误，请检查视频源。"
        "IJK_ERROR_UNSUPPORTED" -> "不支持的视频格式，请检查视频源。"
        "IJK_ERROR_TIMED_OUT" -> "连接超时，请检查网络连接。"
        "IJK_ERROR_SERVER_DIED" -> "播放服务异常退出，请稍后再试。"
        "IJK_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK" -> "该视频不支持渐进式播放，请检查视频源。"
        "IJK_ERROR_UNKNOWN" -> "未知错误，请稍后再试。"
        "VLC_ERROR_ENCOUNTERED_ERROR" -> "VLC 播放器报错，请查看上方详情。"
        // 未登记的错误码不重复展示：10086–10098 这批的 errorCodeName 本身就是可读消息，
        // 错误码行已经显示过一遍，再回一条只会得到同样的文本。
        else -> null
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun VideoPlayerErrorPreview() {
    MyTvTheme {
        VideoPlayerError(
            errorProvider = { "MEDIA3_ERROR_IO_NETWORK_CONNECTION_FAILED(2001)" }
        )
    }
}