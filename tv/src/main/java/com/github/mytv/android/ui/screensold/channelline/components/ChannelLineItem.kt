package com.github.mytv.android.ui.screensold.channelline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.CancellationException
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.network.probeLatency
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.util.utils.nullIfBlank
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.getHybridWebViewUrlTagName
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun ChannelLineItem(
    modifier: Modifier = Modifier,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    lineIdxProvider: () -> Int = { 0 },
    isSelectedProvider: () -> Boolean = { false },
    onSelected: () -> Unit = {},
    onLongSelected: () -> Unit = {},
    // 不能选的原因（频道页选融合频道来源时）：置灰、不测延迟，原因写在第二行
    blockedReason: String? = null,
) {
    val line = lineProvider()
    val lineIdx = lineIdxProvider()
    val isSelected = isSelectedProvider()
    val isDisabled = line.url in settingsVM.iptvChannelLineDisabledUrlList

    val lineDelay = rememberLineDelay(line, disabled = isDisabled || blockedReason != null)

    // 类型写成标题后的次要色文字，不用小标签
    val typeList = buildList {
        if (line.supportPlayback) add(stringResource(R.string.ui_channel_info_replay))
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
        isDisabled -> stringResource(R.string.ui_channel_line_disabled)
        line.hybridType == ChannelLine.HybridType.WebView -> null
        lineDelay > 0L -> "$lineDelay ms"
        lineDelay < 0L -> stringResource(R.string.ui_channel_info_timeout)
        else -> null
    }

    OverlayListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected, onLongSelect = onLongSelected),
        selected = isSelected,
        disabled = isDisabled || blockedReason != null,
        headline = line.name ?: "${stringResource(R.string.ui_channel_view_route)}${lineIdx + 1}",
        headlineMeta = typeList.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        // 聚合配置合并来的线路：第二行写来自哪个子源；不能选时接着写原因（没有子源名时只写原因，免得被长地址挤掉）
        supporting = when {
            blockedReason == null ->
                line.subSourceName?.let { stringResource(R.string.ui_channel_line_from_sub_source, it) } ?: line.url

            line.subSourceName != null ->
                "${stringResource(R.string.ui_channel_line_from_sub_source, line.subSourceName.orEmpty())} · $blockedReason"

            else -> blockedReason
        },
        supportingMaxLines = 1,
        trailingText = delayText,
        trailingColor = if (lineDelay < 0L) MaterialTheme.colorScheme.error else Color.Unspecified,
    )
}

@Composable
private fun rememberLineDelay(line: ChannelLine, disabled: Boolean): Long {
    // 订阅源级开关：当前源勾选「关闭延迟检测」时不发起测延迟请求，直接不显示延迟标签
    val enabled = !disabled && !settingsVM.iptvSourceCurrent.disableDelayDetection
    var elapsedTime by remember(line, enabled) { mutableLongStateOf(0) }

    if (enabled) {
        LaunchedEffect(line, enabled) {
            elapsedTime = try {
                line.url.probeLatency { builder ->
                    builder.apply {
                        line.httpUserAgent.nullIfBlank()?.let { header("User-Agent", it) }
                        line.httpReferrer.nullIfBlank()?.let { header("Referer", it) }
                        line.httpOrigin.nullIfBlank()?.let { header("Origin", it) }
                        line.httpCookie.nullIfBlank()?.let { header("Cookie", it) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                -1L
            }
        }
    }

    return elapsedTime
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