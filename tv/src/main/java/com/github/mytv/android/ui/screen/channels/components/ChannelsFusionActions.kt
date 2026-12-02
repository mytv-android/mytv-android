package com.github.mytv.android.ui.screen.channels.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.utils.adaptiveColumns
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.designsystem.Icon.Outlined

/**
 * 「融合频道」分组里长按弹出的操作，与收藏页长按同一套（居中 Drawer + 两列 ListItem；竖屏 Drawer 自动画成底部弹层）。
 * 电视：校准声音 | 换画面来源；换声音来源 | 删除，返回键关闭，初始焦点在「校准声音」。
 * 竖屏多一个「改名」（电视上不弹键盘），一列排开，触屏弹层不预先高亮。
 * 标题下一行写两路来自哪个台，有一路失效时改用错误色写失效原因。
 */
@Composable
fun ChannelsFusionActions(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    isWarning: Boolean = false,
    onDismissRequest: () -> Unit = {},
    onCalibrate: () -> Unit = {},
    onReplaceVideo: () -> Unit = {},
    onReplaceAudio: () -> Unit = {},
    onRename: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val isPortrait = isPortraitLayout()

    Drawer(
        modifier = modifier.width(5.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            ChannelsFusionActionsHeader(title = title, subtitle = subtitle, isWarning = isWarning)
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ChannelsFusionActionItem(
                    modifier = Modifier.ifElse(!isPortrait, Modifier.focusOnLaunched()),
                    title = stringResource(R.string.ui_fusion_calib_title_saved),
                    icon = rememberVectorPainter(Outlined.SyncAlt),
                    onSelected = onCalibrate,
                )
            }

            item {
                ChannelsFusionActionItem(
                    title = stringResource(R.string.ui_fusion_replace_video),
                    icon = rememberVectorPainter(Outlined.Videocam),
                    onSelected = onReplaceVideo,
                )
            }

            item {
                ChannelsFusionActionItem(
                    title = stringResource(R.string.ui_fusion_calib_swap_saved),
                    icon = rememberVectorPainter(Outlined.VolumeUp),
                    onSelected = onReplaceAudio,
                )
            }

            if (isPortrait) {
                item {
                    ChannelsFusionActionItem(
                        title = stringResource(R.string.ui_fusion_action_rename),
                        icon = painterResource(R.drawable.ic_fusion_rename),
                        onSelected = onRename,
                    )
                }
            }

            item {
                ChannelsFusionActionItem(
                    title = stringResource(R.string.ui_channel_view_delete),
                    icon = rememberVectorPainter(Outlined.Delete),
                    onSelected = onDelete,
                )
            }
        }
    }
}

/** 抽屉标题 + 第二行说明：电视居中，竖屏底部弹层左对齐（同收藏页长按抽屉） */
@Composable
private fun ChannelsFusionActionsHeader(
    title: String,
    subtitle: String,
    isWarning: Boolean,
) {
    val textAlign = if (isPortraitLayout()) TextAlign.Start else TextAlign.Center

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            title,
            modifier = Modifier.fillMaxWidth(),
            textAlign = textAlign,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            textAlign = textAlign,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isWarning) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChannelsFusionActionItem(
    modifier: Modifier = Modifier,
    title: String,
    icon: Painter,
    onSelected: () -> Unit = {},
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .handleKeyEvents(onSelect = onSelected),
        selected = false,
        leadingContent = { Icon(icon, contentDescription = null) },
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}
