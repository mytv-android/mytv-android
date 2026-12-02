package com.github.mytv.android.ui.screensold.channelline

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screensold.channelline.components.ChannelLineItemList
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState

@Composable
fun ChannelLineScreen(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    currentLineProvider: () -> ChannelLine = { ChannelLine() },
    onLineSelected: (ChannelLine) -> Unit = {},
    onLineLongPressed: (ChannelLine) -> Unit = {},
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
    // 不能选的线路及原因（频道页选融合频道来源：画面在用的那条、网页线路），置灰并写在第二行
    blockedReasonProvider: (ChannelLine) -> String? = { null },
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    Drawer(
        modifier = modifier,
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        contentWidth = DrawerDefaults.WideContentWidth,
        hazeState = hazeState,
        header = {
            Column {
                Text(stringResource(R.string.ui_channel_view_route))
                // 副标题给出上下文：当前频道
                Text(
                    text = channelProvider().name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = 0.74f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) {
        ChannelLineItemList(
            modifier = Modifier.fillMaxWidth(),
            lineListProvider = { channelProvider().lineList },
            currentLineProvider = currentLineProvider,
            onSelected = onLineSelected,
            onLineLongPressed = onLineLongPressed,
            onUserAction = { screenAutoCloseState.active() },
            blockedReasonProvider = blockedReasonProvider,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelLineScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelLineScreen(
                channelProvider = { Channel.EXAMPLE },
            )
        }
    }
}
