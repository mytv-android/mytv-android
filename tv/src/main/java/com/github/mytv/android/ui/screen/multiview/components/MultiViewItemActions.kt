package com.github.mytv.android.ui.screen.multiview.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.material.DenseListItem
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.screen.multiview.MULTI_VIEW_MAX_COUNT
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Outlined
import androidx.compose.ui.res.stringResource
@Composable
fun MultiViewItemActions(
    modifier: Modifier = Modifier,
    onDismissRequest: () -> Unit = {},
    viewIndexProvider: () -> Int = { 0 },
    viewCountProvider: () -> Int = { 0 },
    isZoomInProvider: () -> Boolean = { false },
    isPlayingProvider: () -> Boolean = { false },
    isMutedProvider: () -> Boolean = { false },
    onAddChannel: () -> Unit = {},
    onSearchAndAddChannel: () -> Unit = {},
    onChangeChannel: () -> Unit = {},
    onRemoveChannel: () -> Unit = {},
    onViewZoomIn: () -> Unit = {},
    onViewZoomOut: () -> Unit = {},
    onVideoPlayerPlay: () -> Unit = {},
    onVideoPlayerPause: () -> Unit = {},
    onVideoPlayerMute: () -> Unit = {},
    onVideoPlayerUnMute: () -> Unit = {},
    onVideoPlayerReload: () -> Unit = {},
    onSwitchLine: () -> Unit = {},
    onEpg: () -> Unit = {},
    onSaveScheme: () -> Unit = {},
    onSaveSchemeWithName: () -> Unit = {},
    onOpenSchemeList: () -> Unit = {},
    onApplyRecentFourChannels: () -> Unit = {},
) {
    val viewIndex = viewIndexProvider()
    val viewCount = viewCountProvider()

    val stateLabel = buildList {
        if (isZoomInProvider()) add(stringResource(R.string.ui_multiview_action_zoom_in))
        if (isMutedProvider()) add(stringResource(R.string.ui_multiview_action_mute))
    }.takeIf { it.isNotEmpty() }?.joinToString(" · ")

    // 操作面板按右侧面板规格：右边缘渐变、焦点胶囊，标题下一行写当前状态（放大 · 静音）；
    // 按钮仍是原来的两列网格（方向键左右可在两列间移动），「返回」占满一行
    Drawer(
        modifier = modifier,
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.End,
        contentWidth = DrawerDefaults.WideContentWidth,
        header = {
            Column {
                Text(stringResource(R.string.ui_multiview_action_operate_screen) + "${viewIndex + 1}")
                if (stateLabel != null) {
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.74f),
                        maxLines = 1,
                    )
                }
            }
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
            MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_add),
                imageVector = Outlined.Add,
                onSelected = onAddChannel,
                disabled = viewCount >= MULTI_VIEW_MAX_COUNT,
                modifier = Modifier.focusOnLaunched(),
            )
            }

            item {
            MultiViewItemActionItem(
                title = stringResource(R.string.ui_dashboard_module_search),
                imageVector = Outlined.Search,
                onSelected = onSearchAndAddChannel,
                disabled = viewCount >= MULTI_VIEW_MAX_COUNT,
            )
            }

            item {
            MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_switch),
                imageVector = Outlined.SyncAlt,
                onSelected = onChangeChannel,
            )
            }

            item {
            MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_delete),
                imageVector = Outlined.Delete,
                onSelected = onRemoveChannel,
                disabled = viewCount <= 1,
            )
            }

            item {
            if (isZoomInProvider()) {
                MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_zoom_out),
                imageVector = Outlined.ZoomInMap,
                onSelected = onViewZoomOut,
                disabled = viewCount <= 1,
                )
            } else {
                MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_zoom_in),
                imageVector = Outlined.ZoomOutMap,
                onSelected = onViewZoomIn,
                disabled = viewCount <= 1,
                )
            }
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_multiview_action_switch_line),
                    imageVector = Outlined.SyncAlt,
                    onSelected = onSwitchLine,
                )
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_multiview_action_epg),
                    imageVector = Outlined.TvGuide,
                    onSelected = onEpg,
                )
            }

            item {
            if (isPlayingProvider()) {
                MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_pause),
                imageVector = Outlined.PauseCircle,
                onSelected = onVideoPlayerPause,
                )
            } else {
                MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_play),
                imageVector = Outlined.PlayCircle,
                onSelected = onVideoPlayerPlay,
                )
            }
            }

            item {
            if (isMutedProvider()) {
                MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_unmute),
                imageVector = Outlined.VolumeUp,
                onSelected = onVideoPlayerUnMute,
                )
            } else {
                MultiViewItemActionItem(
                title = stringResource(R.string.ui_multiview_action_mute),
                imageVector = Outlined.VolumeOff,
                onSelected = onVideoPlayerMute,
                )
            }
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_multiview_action_save_scheme),
                    imageVector = Outlined.Check,
                    onSelected = onSaveScheme,
                )
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_multiview_action_save_scheme_with_name),
                    imageVector = Outlined.Topic,
                    onSelected = onSaveSchemeWithName,
                )
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_multiview_scheme_plan_list),
                    imageVector = Outlined.LibraryBooks,
                    onSelected = onOpenSchemeList,
                )
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_multiview_action_recent_four),
                    imageVector = Outlined.GridView,
                    onSelected = onApplyRecentFourChannels,
                )
            }

            item {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_channel_view_refresh),
                    imageVector = Outlined.Refresh,
                    onSelected = onVideoPlayerReload,
                )
            }

            item(span = { GridItemSpan(2) }) {
                MultiViewItemActionItem(
                    title = stringResource(R.string.ui_return),
                    imageVector = Outlined.ArrowBackIosNew,
                    onSelected = onDismissRequest,
                )
            }
        }
    }
}

@Composable
private fun MultiViewItemActionItem(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector,
    onSelected: () -> Unit = {},
    disabled: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    // 浮层行：静止透明，聚焦 = 浮层焦点胶囊
    DenseListItem(
        modifier = modifier
            .fillMaxWidth()
            .ifElse(
                !disabled,
                Modifier.handleKeyEvents(onSelect = onSelected),
            ),
        selected = false,
        leadingContent = { Icon(imageVector, contentDescription = null) },
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        enabled = !disabled,
        focusedContainerColor = dynamicCinema.videoOverlay.focus.container,
        focusedContentColor = dynamicCinema.videoOverlay.focus.content,
        shape = dynamicCinema.shapes.pill,
        interactionSource = interactionSource,
        isFocused = isFocused,
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun MultiViewItemActionsPreview() {
    MyTvTheme {
        AppScreen {
            MultiViewItemActions()
        }
    }
}