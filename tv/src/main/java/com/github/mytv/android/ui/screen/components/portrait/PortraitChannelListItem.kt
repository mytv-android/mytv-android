package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.PlayingIndicator
import com.github.mytv.android.ui.utils.Configs

/**
 * 分段列表里的一行频道：台标 + 台名 + 当前节目 + 细进度条。
 * 选中（正在播放）时变 secondaryContainer、16dp 圆角、强调字体，尾部显示「播放中」三竖条；按下时圆角同样过渡到 16dp。
 * [corners] 由调用方按位置用 segmentedCorners(index, count) 传入。
 * 尾部图标优先级：拖动把手 > 播放中 > 失效警告 > 收藏心形。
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
    // 收藏页：失效收藏尾部显示错误色警告图标，位置同收藏心形
    isStale: Boolean = false,
    // 拖动排序中被拿起：同选中一样用 secondaryContainer 与 16dp 圆角（位移、阴影由调用方加）
    isDragging: Boolean = false,
    // 收藏页「调整顺序」的拖动把手
    dragHandle: (@Composable () -> Unit)? = null,
    // 全部频道页频道融合：第二行改写（不能选的原因、线路数、声音来源、失效原因），为空显示节目单
    subtitle: String? = null,
    // 选择模式里不能选的台：整行半透明
    disabled: Boolean = false,
    // 融合频道：台名后的「融合」标签
    isFusion: Boolean = false,
) {
    val channel = channelProvider()
    val isSelected = isSelectedProvider()
    val isHighlighted = isSelected || isDragging
    val recent = key(channel.name, channel.standardName, channel.epgName, channel.epgID) {
        rememberEpgProgrammeRecent(recentEpgProgrammeProvider)
    }
    val colors = MaterialTheme.colorScheme

    PortraitPressable(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (disabled) Modifier.alpha(DisabledRowAlpha) else Modifier),
        corners = if (isHighlighted) SegmentedSelectedCorners else corners,
        pressedCorners = SegmentedSelectedCorners,
        color = if (isHighlighted) colors.secondaryContainer else portraitContainerColor(),
        contentColor = if (isHighlighted) colors.onSecondaryContainer else colors.onSurface,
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
            ChannelLogo(channelProvider = channelProvider, modifier = Modifier.width(64.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isFusion) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = channel.name,
                            modifier = Modifier.weight(1f, fill = false),
                            style = if (isSelected) MaterialTheme.typography.titleMediumEmphasized
                            else MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Tag(stringResource(R.string.ui_player_view_tag_fusion), size = TagSize.Small)
                    }
                } else {
                    Text(
                        text = channel.name,
                        style = if (isSelected) MaterialTheme.typography.titleMediumEmphasized
                        else MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val now = recent?.now
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (now != null) {
                    Text(
                        text = now.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isSelected && Configs.uiShowEpgProgrammeProgress) {
                        ProgressBar(
                            progress = now.progress(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .height(3.dp),
                        )
                    }
                }
            }

            if (dragHandle != null) {
                dragHandle()
            } else if (isSelected) {
                PlayingIndicator(color = LocalContentColor.current)
            } else if (isStale) {
                Icon(
                    Outlined.Warning,
                    contentDescription = stringResource(R.string.ui_favorites_tag_stale),
                    modifier = Modifier.size(18.dp),
                    tint = colors.error,
                )
            } else if (isFavoriteProvider()) {
                Icon(Filled.Favorite, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}

// 选择模式里不能选的行（同设计稿 .prow.dis）
private const val DisabledRowAlpha = 0.45f
