package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsTextEditDialog
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsChannelGroupVisibilityScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    channelGroupNameHiddenListProvider: () -> Set<String> = { emptySet() },
    onChannelGroupNameHiddenListChange: (Set<String>) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    var showAddDialog by remember { mutableStateOf(false) }
    val groups = channelGroupListProvider()
    val groupNames = remember(groups) { groups.mapTo(mutableSetOf()) { it.name } }
    val hiddenNames = channelGroupNameHiddenListProvider()
    // 其他订阅源里隐藏的分组（或网页面板按名称加的）在当前源里看不到，单独列出来便于取消隐藏
    val otherHiddenNames = remember(hiddenNames, groupNames) { hiddenNames.filter { it !in groupNames } }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.settings_category_source)} / ${stringResource(R.string.ui_channel_group_manage)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 4, portrait = 2)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { showAddDialog = true }),
                    leadingContent = { Icon(Filled.Add, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.ui_channel_group_hide_by_name)) },
                    supportingContent = { Text(stringResource(R.string.ui_channel_group_hide_by_name_desc)) },
                    selected = false,
                )
            }

            items(otherHiddenNames) { name ->
                HiddenGroupNameItem(
                    name = name,
                    onUnhide = {
                        onChannelGroupNameHiddenListChange(channelGroupNameHiddenListProvider() - name)
                    },
                )
            }

            items(groups, contentType = { "channel-group" }) { group ->
                ChannelGroupVisibilityItem(
                    channelGroupProvider = { group },
                    visibilityProvider = {
                        !channelGroupNameHiddenListProvider().contains(group.name)
                    },
                    onVisibilityToggle = {
                        if (channelGroupNameHiddenListProvider().contains(group.name)) {
                            onChannelGroupNameHiddenListChange(
                                channelGroupNameHiddenListProvider() - group.name
                            )
                        } else {
                            onChannelGroupNameHiddenListChange(
                                channelGroupNameHiddenListProvider() + group.name
                            )
                        }
                    },
                )
            }
        }
    }

    if (showAddDialog) {
        SettingsTextEditDialog(
            title = stringResource(R.string.ui_channel_group_hide_by_name),
            initialValue = "",
            label = stringResource(R.string.ui_channel_group_name),
            onConfirm = { name ->
                if (name.isNotBlank() && name !in channelGroupNameHiddenListProvider()) {
                    onChannelGroupNameHiddenListChange(channelGroupNameHiddenListProvider() + name)
                }
                showAddDialog = false
            },
            onDismissRequest = { showAddDialog = false },
        )
    }
}

@Composable
private fun HiddenGroupNameItem(
    modifier: Modifier = Modifier,
    name: String,
    onUnhide: () -> Unit = {},
) {
    var isFocused by remember { mutableStateOf(false) }

    ListItem(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(onSelect = onUnhide),
        headlineContent = {
            Text(
                name,
                maxLines = 1,
                modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
            )
        },
        supportingContent = { Text(stringResource(R.string.ui_channel_group_hidden_not_in_source)) },
        trailingContent = {
            Icon(
                Filled.VisibilityOff,
                contentDescription = null,
            )
        },
        selected = false,
    )
}

@Composable
private fun ChannelGroupVisibilityItem(
    modifier: Modifier = Modifier,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    visibilityProvider: () -> Boolean = { false },
    onVisibilityToggle: () -> Unit = {},
) {
    val group = channelGroupProvider()
    val visibility = visibilityProvider()

    var isFocused by remember { mutableStateOf(false) }

    ListItem(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(onSelect = onVisibilityToggle),
        headlineContent = {
            Text(
                group.name,
                maxLines = 1,
                modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
            )
        },
        supportingContent = { Text(stringResource(R.string.ui_channel_count, group.channelList.size)) },
        trailingContent = {
            if (!visibility) {
                Icon(
                    Filled.VisibilityOff,
                    contentDescription = null,
                )
            }
        },
        selected = false,
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsChannelGroupVisibilityScreenPreview() {
    MyTvTheme {
        SettingsChannelGroupVisibilityScreen(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            channelGroupNameHiddenListProvider = { setOf(ChannelGroupList.EXAMPLE.first().name) },
        )
    }
}