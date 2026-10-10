package com.github.mytv.android.ui.screen.channels.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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

    val containerColor = if (isSelected) dynamicCinema.surfaces.contentHigh
        else dynamicCinema.surfaces.content
    val contentColor = if (isSelected) dynamicCinema.focus.content
        else MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = modifier,
        onSelect = onChannelGroupSelected,
        onLongSelect = onChannelGroupSelected,
        color = containerColor,
        focusedColor = dynamicCinema.focus.container,
        contentColor = contentColor,
        focusedContentColor = dynamicCinema.focus.content,
        shape = dynamicCinema.shapes.utility,
        focusedShape = dynamicCinema.shapes.utilityFocused,
        focusedBorder = dynamicCinema.focus.borderStroke,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .ifElse(
                    isSelected,
                    Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (Configs.iptvChannelGroupEncrypted && channelGroup.name.matches(Regex(".*_\\d+$"))) {
                    channelGroup.name.substringBeforeLast("_")
                } else {
                    channelGroup.name
                },
                style = MaterialTheme.typography.labelLarge,
            )

            if (isSelected) {
                Icon(
                    Filled.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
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
