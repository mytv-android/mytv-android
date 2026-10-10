package com.github.mytv.android.ui.screensold.iptvsource.components

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.network.NetworkProtocol
import com.github.mytv.core.data.network.resolveNetworkEndpoint
import com.github.mytv.core.data.repositories.iptv.IptvRepository
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.push.PushContent
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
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
    
    ListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunched())
            .handleKeyEvents(onSelect = onSelected),
        selected = isSelected,
        headlineContent = { Text(line.name ?: "${stringResource(R.string.ui_channel_view_source)}${lineIdx + 1}", maxLines = 1) },
        overlineContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tag(
                    line.TagName(),
                    colors = TagDefaults.colors(
                        containerColor = LocalContentColor.current.copy(0.1f)
                    ),
                )

                // 网络协议源（FTP/SMB/WebDAV）额外显示协议，便于确认识别结果
                val networkProtocol = remember(line.protocol, line.url) {
                    line.resolveNetworkEndpoint()?.protocol
                }
                if (networkProtocol != null) {
                    Tag(
                        stringResource(
                            when (networkProtocol) {
                                NetworkProtocol.FTP -> R.string.iptv_source_protocol_ftp
                                NetworkProtocol.SMB -> R.string.iptv_source_protocol_smb
                                NetworkProtocol.WEBDAV -> R.string.iptv_source_protocol_webdav
                            },
                        ),
                        colors = TagDefaults.colors(
                            containerColor = LocalContentColor.current.copy(0.1f)
                        ),
                    )
                }

                if (!line.transformJs.isNullOrEmpty()) {
                    Tag(
                        stringResource(R.string.ui_convert_js),
                        colors = TagDefaults.colors(
                            containerColor = LocalContentColor.current.copy(0.1f)
                        ),
                    )
                }
            }
        },
        supportingContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(line.url, maxLines = 1, modifier = Modifier.basicMarquee())

                if (iptvSourceDetail is IptvSourceDetail.Ready) {
                    val info = StringBuilder().apply {
                        if (iptvSourceDetail.lastUpdate > 0) {
                            val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                                .format(java.util.Date(iptvSourceDetail.lastUpdate))
                            val size = iptvSourceDetail.cacheSize.humanizeBytes()
                            append("\n")
                            append(stringResource(R.string.ui_settings_iptv_source_item_info, iptvSourceDetail.channelGroupCount, iptvSourceDetail.channelCount, size, time))
                        }
                    }.toString()
                    Text(info)
                }
            }
        },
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
                else -> RadioButton(selected = isSelected, onClick = {})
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