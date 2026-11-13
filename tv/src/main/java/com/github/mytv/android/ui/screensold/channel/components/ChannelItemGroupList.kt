package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.android.ui.screen.components.PasswordDialog
import com.github.mytv.android.ui.utils.Configs
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.github.mytv.android.ui.material.CenteredBringIntoViewSpec
import com.github.mytv.android.ui.material.LazyColumn
import com.github.mytv.android.ui.material.scrollFadingEdges
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.android.R
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import kotlin.math.max

@Composable
fun ChannelItemGroupList(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    currentChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    onToFavorite: () -> Unit = {},
    onToHistory: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val channelGroupList = channelGroupListProvider()
    val currentChannel = currentChannelProvider()
    val groupCount = channelGroupList.size

    val childPadding = rememberChildPadding()

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingGroup by remember { mutableStateOf<ChannelGroup?>(null) }
    val unlockedGroups = remember { mutableStateListOf<String>() }

    val currentChannelGroupIndex = channelGroupList.indexOfFirst { group ->
        group.channelList.any { it.name == currentChannel.name }
    }
    val groupListState = rememberLazyListState(max(0, currentChannelGroupIndex))

    LaunchedEffect(groupListState) {
        snapshotFlow { groupListState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }
    val baseFlingBehavior = ScrollableDefaults.flingBehavior()
    val flingBehavior = remember {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                return if (initialVelocity.isFinite()) {
                    baseFlingBehavior.run { 
                        this@performFling.performFling(initialVelocity * 0.5f) 
                    }
                } else {
                    0f
                }
            }
        }
    }
    LazyColumn(
        modifier = modifier.scrollFadingEdges(groupListState),
        state = groupListState,
        flingBehavior = flingBehavior,
        bringIntoViewSpec = CenteredBringIntoViewSpec,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(bottom = childPadding.bottom),
    ) { _ ->
        itemsIndexed(channelGroupList) { index, channelGroup ->
            val isEncrypted = Configs.iptvChannelGroupEncrypted && channelGroup.name.matches(Regex(".*_\\d+$"))
            val isUnlocked = !isEncrypted || unlockedGroups.contains(channelGroup.name)

            Row(
                modifier = Modifier.padding(start = childPadding.start),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (isEncrypted) channelGroup.name.substringBeforeLast("_") else channelGroup.name,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    stringResource(R.string.ui_channel_count_short, channelGroup.channelList.size),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = LocalContentColor.current.copy(0.74f),
                )
            }

            Spacer(Modifier.height(6.dp))

            if (isUnlocked) {
                // 首组按上键进收藏、末组按下键进最近观看；末组的上键要留给焦点搜索，回到上一组
                val edgeKeyModifier = when {
                    index == 0 && groupCount > 1 -> Modifier.handleKeyEvents(onUp = onToFavorite)
                    index == groupCount - 1 -> Modifier.handleKeyEvents(onDown = onToHistory)
                    else -> Modifier
                }
                ChannelItemList(
                    modifier = edgeKeyModifier,
                    channelListProvider = { channelGroup.channelList },
                    currentChannelProvider = currentChannelProvider,
                    onChannelSelected = onChannelSelected,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                    showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                    onUserAction = onUserAction,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .padding(horizontal = childPadding.start)
                        .focusable()
                        .handleKeyEvents(onSelect = {
                            pendingGroup = channelGroup
                            showPasswordDialog = true
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.ui_channel_group_encrypted_unlock_tip),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    if (showPasswordDialog) {
        PasswordDialog(
            onConfirm = {
                pendingGroup?.let {
                    unlockedGroups.add(it.name)
                }
                showPasswordDialog = false
                pendingGroup = null
            },
            onDismiss = {
                showPasswordDialog = false
                pendingGroup = null
            },
            password = pendingGroup?.name?.substringAfterLast("_") ?: "",
        )
    }
}

@Preview
@Composable
private fun ChannelItemGroupListPreview() {
    MyTvTheme {
        ChannelItemGroupList(
            modifier = Modifier.padding(20.dp),
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
            epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
            showEpgProgrammeProgressProvider = { true },
        )
    }
}
