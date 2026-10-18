package com.github.mytv.android.ui.screen.channels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGrid
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGroupList
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.isPortraitLayout
import androidx.compose.runtime.mutableStateOf
import com.github.mytv.android.ui.screen.components.PasswordDialog
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelBrowser

@Composable
fun ChannelsScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    onBackPressed: () -> Unit = {},
    currentPlayingChannelProvider: () -> Channel? = { null },
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
) {
    TrackScreen("channels")
    var currentChannelGroupIdx by rememberSaveable { mutableIntStateOf(0) }
    val currentChannelGroup = remember(currentChannelGroupIdx) {
        channelGroupListProvider().getOrElse(currentChannelGroupIdx) { ChannelGroup() }
    }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingGroup by remember { mutableStateOf<ChannelGroup?>(null) }

    AppScreen(
        modifier = modifier,
        header = { Text(stringResource(R.string.ui_dashboard_module_all_channels)) },
        canBack = true,
        enableTopBarHidden = true,
        onBackPressed = onBackPressed,
    ) { updateTopBarVisibility ->
        if (isPortraitLayout()) {
            val groupList = channelGroupListProvider()
            PortraitChannelBrowser(
                modifier = Modifier.fillMaxSize(),
                groupLabels = groupList.map { group ->
                    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_SUFFIX_PATTERN)) {
                        group.name.substringBeforeLast("_")
                    } else {
                        group.name
                    }
                },
                selectedGroupIndex = currentChannelGroupIdx,
                onGroupSelected = { index ->
                    val group = groupList[index]
                    // 与横屏 onChannelGroupSelected 相同的加密判断
                    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_SUFFIX_PATTERN)) {
                        pendingGroup = group
                        showPasswordDialog = true
                    } else {
                        currentChannelGroupIdx = index
                    }
                },
                channels = currentChannelGroup.channelList,
                epgListProvider = epgListProvider,
                scrollTargetName = currentPlayingChannelProvider()?.name,
                isSelected = { it.name == currentPlayingChannelProvider()?.name },
                isFavorite = { channel -> channelFavoriteListProvider().any { it.channel.name == channel.name } },
                onChannelClick = onChannelSelected,
                onChannelLongClick = onChannelFavoriteToggle,
            )
        } else {
            Column(
                modifier = Modifier.padding(top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ChannelsChannelGroupList(
                    channelGroupListProvider = channelGroupListProvider,
                    currentChannelGroupProvider = { currentChannelGroup },
                    onChannelGroupSelected = { group ->
                        if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_SUFFIX_PATTERN)) {
                            pendingGroup = group
                            showPasswordDialog = true
                        } else {
                            currentChannelGroupIdx = channelGroupListProvider().indexOf(group)
                        }
                    },
                )

                ChannelsChannelGrid(
                    channelListProvider = { currentChannelGroup.channelList },
                    onChannelSelected = onChannelSelected,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                    updateTopBarVisibility = updateTopBarVisibility,
                    currentPlayingChannelProvider = currentPlayingChannelProvider,
                    favoriteChannelNameListProvider = {
                        channelFavoriteListProvider().map { it.channel.name }
                    },
                )
            }
        }

        if (showPasswordDialog) {
            PasswordDialog(
                onConfirm = {
                    pendingGroup?.let {
                        currentChannelGroupIdx = channelGroupListProvider().indexOf(it)
                    }
                    showPasswordDialog = false
                },
                onDismiss = {
                    showPasswordDialog = false
                    pendingGroup = null
                },
                password = pendingGroup?.name?.substringAfterLast("_") ?: "",
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelsScreenPreview() {
    MyTvTheme {
        ChannelsScreen(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelsScreenEmptyPreview() {
    MyTvTheme {
        ChannelsScreen()
    }
}

// 竖屏分组标签逐个匹配；正则提到文件级，避免每次重组为每个分组重新编译。
private val ENCRYPTED_GROUP_SUFFIX_PATTERN = Regex(".*_\\d+$")
