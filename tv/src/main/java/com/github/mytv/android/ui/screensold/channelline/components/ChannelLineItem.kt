package com.github.mytv.android.ui.screensold.channelline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.util.utils.isIPv6
import com.github.mytv.core.util.utils.nullIfBlank
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.getHybridWebViewUrlTagName
import com.github.mytv.core.designsystem.Icon.Outlined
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
    val dynamicCinema = LocalDynamicCinemaTokens.current

    ListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected),
        selected = false,
        headlineContent = { Text(line.name ?: "${stringResource(R.string.ui_channel_view_route)}${lineIdx + 1}", maxLines = 1) },
        overlineContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (line.playbackType != null || ChannelUtil.urlSupportPlayback(line.url))
                    Tag(stringResource(R.string.ui_channel_info_replay))
                if (line.hybridType == ChannelLine.HybridType.JavaScript)
                    Tag(Outlined.JavaScript)
                if (line.hybridType == ChannelLine.HybridType.StalkerPortal)
                    Tag("Stalker Portal")
                if (line.hybridType == ChannelLine.HybridType.WebView) {
                    Tag(stringResource(R.string.ui_hybrid_type))
                    Tag(getHybridWebViewUrlTagName(ChannelUtil.getHybridWebViewUrlProvider(line.url)))
                }
                if (line.hybridType == ChannelLine.HybridType.WebViewVideo) {
                    Tag("WebView Video")
                }
                if (line.hybridType != ChannelLine.HybridType.WebView) {
                    if (lineDelay > 0L) {
                        if (lineDelay < 500) {
                            Tag(
                                "$lineDelay ms",
                                colors = TagDefaults.colors(containerColor = dynamicCinema.surfaces.contentHigh),
                            )
                        } else {
                            Tag("$lineDelay ms")
                        }
                    } else if (lineDelay < 0L) {
                        Tag(
                            stringResource(R.string.ui_channel_info_timeout),
                            colors = TagDefaults.colors(containerColor = MaterialTheme.colorScheme.error),
                        )
                    }
                }
            }
        },
        supportingContent = { Text(line.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            RadioButton(selected = isSelected, onClick = {})
        },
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