package com.github.mytv.android.ui.screensold.channelline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.util.utils.isIPv6
import com.github.mytv.core.util.utils.nullIfBlank
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.getHybridWebViewUrlTagName
import java.io.IOException
import kotlin.system.measureTimeMillis
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun ChannelLineItem(
    modifier: Modifier = Modifier,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    lineIdxProvider: () -> Int = { 0 },
    isSelectedProvider: () -> Boolean = { false },
    onSelected: () -> Unit = {},
) {
    val line = lineProvider()
    val lineIdx = lineIdxProvider()
    val isSelected = isSelectedProvider()

    val lineDelay = rememberLineDelay(line)

    // 类型写成标题后的次要色文字，不用小标签
    val typeList = buildList {
        if (line.playbackType != null || ChannelUtil.urlSupportPlayback(line.url))
            add(stringResource(R.string.ui_channel_info_replay))
        if (line.hybridType == ChannelLine.HybridType.JavaScript) add("JavaScript")
        if (line.hybridType == ChannelLine.HybridType.StalkerPortal) add("Stalker Portal")
        if (line.hybridType == ChannelLine.HybridType.WebView) {
            add(stringResource(R.string.ui_hybrid_type))
            add(getHybridWebViewUrlTagName(ChannelUtil.getHybridWebViewUrlProvider(line.url)))
        }
        if (line.hybridType == ChannelLine.HybridType.WebViewVideo) add("WebView Video")
    }

    // 延迟写成文字，超时用 error
    val delayText = when {
        line.hybridType == ChannelLine.HybridType.WebView -> null
        lineDelay > 0L -> "$lineDelay ms"
        lineDelay < 0L -> stringResource(R.string.ui_channel_info_timeout)
        else -> null
    }

    OverlayListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected),
        selected = isSelected,
        headline = line.name ?: "${stringResource(R.string.ui_channel_view_route)}${lineIdx + 1}",
        headlineMeta = typeList.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        supporting = line.url,
        supportingMaxLines = 1,
        trailingText = delayText,
        trailingColor = if (lineDelay < 0L) MaterialTheme.colorScheme.error else Color.Unspecified,
    )
}

@Composable
private fun rememberLineDelay(line: ChannelLine): Long {
    // 订阅源级开关：当前源勾选「关闭延迟检测」时不发起测延迟请求，直接不显示延迟标签
    val enabled = remember { !Configs.iptvSourceCurrent.disableDelayDetection }
    var elapsedTime by remember { mutableLongStateOf(0) }
    var hasError by remember { mutableStateOf(false) }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) {
                elapsedTime = measureTimeMillis {
                    try {
                        line.url.request({ builder ->
                            builder
                                .apply {
                                    line.httpUserAgent.nullIfBlank()?.let { header("User-Agent", it) }
                                    line.httpReferrer.nullIfBlank()?.let { header("Referer", it) } // 添加 Referer 请求头
                                    line.httpOrigin.nullIfBlank()?.let { header("Origin", it) } // 添加 Origin 请求头
                                    line.httpCookie.nullIfBlank()?.let { header("Cookie", it) } // 添加 Cookie 请求头
                                }
                        }) { body -> body.string() }
                    } catch (_: IOException) {
                        hasError = true
                    }
                }
            }
        }
    }

    return if (hasError) -1 else elapsedTime
}

@Preview
@Composable
private fun ChannelLineItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ChannelLineItem(
                lineProvider = { ChannelLine.EXAMPLE },
                lineIdxProvider = { 0 },
                isSelectedProvider = { true },
            )

            ChannelLineItem(
                lineProvider = { ChannelLine("http://[2409:8087:5e01:34::20]:6610/ZTE_CMS/00000001000000060000000000000131/index.m3u8?IAS") },
                lineIdxProvider = { 0 },
            )

            ChannelLineItem(
                lineProvider = {
                    ChannelLine(
                        url = "https://tv.cctv.com/live/cctv1/",
                        hybridType = ChannelLine.HybridType.WebView,
                    )
                },
                lineIdxProvider = { 0 },
                isSelectedProvider = { true },
            )
        }
    }
}