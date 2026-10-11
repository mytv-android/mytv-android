package com.github.mytv.android.ui.screen.channels.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.designsystem.Icon.Filled

@Composable
fun ChannelsChannelGroupItem(
    modifier: Modifier = Modifier,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    isSelectedProvider: () -> Boolean = { false },
    onChannelGroupSelected: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val channelGroup = channelGroupProvider()
    val isSelected = isSelectedProvider()

    // 筛选 Chip：8dp；静止 card 72% + 次要色文字，已选 secondaryContainer + 前置 ✓，聚焦反色（不缩放）
    val containerColor = if (isSelected) dynamicCinema.state.selected else dynamicCinema.pageCard
    val contentColor = if (isSelected) dynamicCinema.state.onSelected
        else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier.height(36.dp),
        onSelect = onChannelGroupSelected,
        onLongSelect = onChannelGroupSelected,
        color = containerColor,
        focusedColor = dynamicCinema.focus.container,
        contentColor = contentColor,
        focusedContentColor = dynamicCinema.focus.content,
        shape = dynamicCinema.shapes.chip,
        focusedBorder = dynamicCinema.focus.borderStroke,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .ifElse(
                    isSelected,
                    Modifier.padding(start = 10.dp, end = 14.dp),
                    Modifier.padding(horizontal = 14.dp),
                ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelected) {
                Icon(
                    Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }

            Text(
                if (Configs.iptvChannelGroupEncrypted && channelGroup.name.matches(Regex(".*_\\d+$"))) {
                    channelGroup.name.substringBeforeLast("_")
                } else {
                    channelGroup.name
                },
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Preview
@Composable
private fun ChannelsChannelGroupItemPreview() {
    MyTvTheme {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ChannelsChannelGroupItem(
                channelGroupProvider = { ChannelGroup.EXAMPLE },
            )

            ChannelsChannelGroupItem(
                channelGroupProvider = { ChannelGroup.EXAMPLE },
                isSelectedProvider = { true },
            )
        }
    }
}
