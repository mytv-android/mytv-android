package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.utils.Configs

/**
 * 分段列表里的一行频道：台标 + 台名 + 当前节目 + 细进度条。
 * 选中（正在播放）时变 secondaryContainer、16dp 圆角、强调字体，尾部显示「播放中」波形。
 * [corners] 由调用方按位置用 segmentedCorners(index, count) 传入。
 */
@Composable
fun PortraitChannelListItem(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel,
    corners: Corners,
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isSelectedProvider: () -> Boolean = { false },
    isFavoriteProvider: () -> Boolean = { false },
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val channel = channelProvider()
    val isSelected = isSelectedProvider()
    val recent = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)
    val colors = MaterialTheme.colorScheme

    PortraitPressable(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        corners = if (isSelected) SegmentedSelectedCorners else corners,
        pressedCorners = SegmentedSelectedCorners,
        color = if (isSelected) colors.secondaryContainer else portraitContainerColor(),
        contentColor = if (isSelected) colors.onSecondaryContainer else colors.onSurface,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PortraitChannelLogo(channelProvider = channelProvider, modifier = Modifier.width(64.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = channel.name,
                    style = if (isSelected) MaterialTheme.typography.titleMedium.emphasized()
                    else MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val now = recent?.now
                if (now != null) {
                    Text(
                        text = now.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isSelected && Configs.uiShowEpgProgrammeProgress) {
                        PortraitProgressBar(
                            progress = now.progress(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .height(3.dp),
                        )
                    }
                }
            }

            if (isSelected) {
                PlayingIndicator()
            } else if (isFavoriteProvider()) {
                Icon(Filled.Favorite, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.tertiary)
            }
        }
    }
}

/** 「播放中」静态波形：三根高低不同的竖条，颜色跟随内容色。不做无限动画，保持列表安静。 */
@Composable
private fun PlayingIndicator() {
    Row(
        modifier = Modifier.height(16.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(9.dp, 16.dp, 6.dp).forEach { barHeight ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(barHeight)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(LocalContentColor.current),
            )
        }
    }
}
