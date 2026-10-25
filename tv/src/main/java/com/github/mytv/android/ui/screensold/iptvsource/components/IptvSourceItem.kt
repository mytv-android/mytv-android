package com.github.mytv.android.ui.screensold.iptvsource.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.network.NetworkProtocol
import com.github.mytv.core.data.network.resolveNetworkEndpoint
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.TagName
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.screen.settings.subcategories.IptvSourceDetail
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.core.util.utils.humanizeBytes

@Composable
fun IptvSourceItem(
    modifier: Modifier = Modifier,
    lineProvider: () -> IptvSource = { IptvSource() },
    lineIdxProvider: () -> Int = { 0 },
    isSelectedProvider: () -> Boolean = { false },
    iptvSourceDetailProvider: () -> IptvSourceDetail = { IptvSourceDetail.Loading },
    onSelected: () -> Unit = {},
) {
    val line = lineProvider()
    val lineIdx = lineIdxProvider()
    val isSelected = isSelectedProvider()
    val iptvSourceDetail = iptvSourceDetailProvider()

    // 网络协议源（FTP/SMB/WebDAV）额外显示协议，便于确认识别结果
    val networkProtocol = remember(line.protocol, line.url) {
        line.resolveNetworkEndpoint()?.protocol
    }
    // 类型写成标题后的次要色文字，不用小标签
    val typeList = buildList {
        add(line.TagName())
        if (networkProtocol != null) {
            add(
                stringResource(
                    when (networkProtocol) {
                        NetworkProtocol.FTP -> R.string.iptv_source_protocol_ftp
                        NetworkProtocol.SMB -> R.string.iptv_source_protocol_smb
                        NetworkProtocol.WEBDAV -> R.string.iptv_source_protocol_webdav
                    },
                )
            )
        }
        if (!line.transformJs.isNullOrEmpty()) add(stringResource(R.string.ui_convert_js))
    }

    // 分组与频道数、缓存、更新时间
    val locale = java.util.Locale.getDefault()
    val timeFormat = remember(locale) { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale) }
    val info = if (iptvSourceDetail is IptvSourceDetail.Ready && iptvSourceDetail.lastUpdate > 0) {
        val time = timeFormat.format(java.util.Date(iptvSourceDetail.lastUpdate))
        val size = iptvSourceDetail.cacheSize.humanizeBytes()
        stringResource(R.string.ui_settings_iptv_source_item_info, iptvSourceDetail.channelGroupCount, iptvSourceDetail.channelCount, size, time)
    } else {
        null
    }

    OverlayListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunched())
            .handleKeyEvents(onSelect = onSelected),
        selected = isSelected,
        headline = line.name ?: "${stringResource(R.string.ui_channel_view_source)}${lineIdx + 1}",
        headlineMeta = typeList.filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
        supporting = line.url,
        supportingMaxLines = 1,
        extraSupporting = info,
        trailingContent = {
            when (iptvSourceDetail) {
                is IptvSourceDetail.Loading -> ProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = LocalContentColor.current,
                )

                is IptvSourceDetail.Error -> Icon(
                    Filled.Error,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )

                else -> Unit
            }
        },
    )
}
@Preview
@Composable
private fun IptvSourceItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            IptvSourceItem(
                lineProvider = { IptvSource.EXAMPLE },
                lineIdxProvider = { 0 },
                isSelectedProvider = { true },

            )

            IptvSourceItem(
                lineProvider = { IptvSource.EXAMPLE },
                lineIdxProvider = { 0 },
            )

        }
    }
}