package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.android.ui.material.Card
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.PlayingIndicator
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.tryRequestFocus

/**
 * 频道面板里卡片 / 磁贴聚焦放大 1.04 后四边各溢出约 3dp。滚动渐隐的离屏层按列表自身尺寸裁切，
 * 列表要比内容四边各外扩这么多、再用 contentPadding 抵回去，否则焦点卡会被切边。
 */
internal val ChannelItemFocusBleed: Dp = 4.dp

/** 频道卡片尺寸 */
internal val ChannelItemWidth: Dp = 160.dp
internal val ChannelItemHeight: Dp = 64.dp

/**
 * 新版频道面板里的频道卡片：横版 160×64（pageCard、item 圆角、聚焦反色 + 1.04 放大，低性能不放大）。
 * 第一行台名（正在播放时主题色 + 三竖条，聚焦时跑马灯），第二行当前节目；右上角 40×22.5 台标徽标（深色底板）；
 * 节目进度是卡片底部 4dp 细线，只画已播部分。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelItem(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    initialFocusedProvider: () -> Boolean = { false },
    onInitialFocused: () -> Unit = {},
    isCurrentPlayingProvider: () -> Boolean = { false },
    onUserAction: () -> Unit = {},
) {
    val initialFocused = initialFocusedProvider()

    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (initialFocused) {
            onInitialFocused()
            focusRequester.tryRequestFocus()
        }
    }

    val dynamicCinema = LocalDynamicCinemaTokens.current
    val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)
    // 卡片聚焦放大 1.04（低性能令牌为 1，不放大也不动画）；以中心缩放，中线不变，货架按中线定位不受影响
    val scale by animateFloatAsState(
        targetValue = if (isFocused) dynamicCinema.focus.scale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "channelItemScale",
    )

    Card(
        modifier = modifier
            .size(width = ChannelItemWidth, height = ChannelItemHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused || it.hasFocus
                if (it.isFocused) onUserAction()
            }
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = {
                    onChannelFavoriteToggle()
                    onUserAction()
                },
            ),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ChannelItemContent(
                channelProvider = channelProvider,
                recentEpgProgramme = recentEpgProgramme,
                isFocusedProvider = { isFocused },
                isCurrentPlaying = isCurrentPlayingProvider(),
            )

            ChannelLogo(
                channelProvider = channelProvider,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 10.dp)
                    .width(40.dp),
                cornerRadius = 4.dp,
                numberStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            )

            ChannelItemProgress(
                modifier = Modifier.align(Alignment.BottomStart),
                recentEpgProgramme = recentEpgProgramme,
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                isFocusedProvider = { isFocused },
            )
        }
    }
}

@Composable
private fun ChannelItemContent(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    recentEpgProgramme: EpgProgrammeRecent? = null,
    isFocusedProvider: () -> Boolean = { false },
    isCurrentPlaying: Boolean = false,
) {
    val channel = channelProvider()
    val isFocused = isFocusedProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 12.dp, top = 12.dp, end = 12.dp),
    ) {
        // 右侧给台标徽标让位（徽标 40 + 右距 10 - 内边距 12 + 间距 6）
        Row(
            modifier = Modifier
                .height(20.dp)
                .padding(end = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleSmall,
                // 正在播放：台名用主题色；聚焦时跟随焦点内容色
                color = if (isCurrentPlaying && !isFocused) dynamicCinema.state.live else Color.Unspecified,
                maxLines = 1,
                overflow = if (isFocused) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .ifElse(isFocused, Modifier.basicMarquee()),
            )
            if (isCurrentPlaying) {
                PlayingIndicator(
                    color = if (isFocused) dynamicCinema.focus.accent else dynamicCinema.state.live,
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            recentEpgProgramme?.now?.title ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = 0.74f),
            maxLines = 1,
            overflow = if (isFocused) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
        )
    }
}

@Composable
private fun ChannelItemProgress(
    modifier: Modifier = Modifier,
    recentEpgProgramme: EpgProgrammeRecent? = null,
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    isFocusedProvider: () -> Boolean = { false },
) {
    val showEpgProgrammeProgress = showEpgProgrammeProgressProvider()
    val isFocused = isFocusedProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    recentEpgProgramme?.now?.let { nowProgramme ->
        if (showEpgProgrammeProgress) {
            ProgressBar(
                progress = nowProgramme.progress(),
                modifier = modifier
                    .fillMaxWidth()
                    .height(4.dp),
                colors = ProgressBarColors(
                    barColor = Color.Transparent,
                    progressColor = if (isFocused) dynamicCinema.focus.accent else dynamicCinema.state.live,
                ),
            )
        }
    }
}

@Preview
@Composable
private fun ChannelItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ChannelItem(
                channelProvider = { Channel.EXAMPLE },
                recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
                showEpgProgrammeProgressProvider = { true },
            )

            ChannelItem(
                channelProvider = { Channel.EXAMPLE },
                recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
                showEpgProgrammeProgressProvider = { true },
                initialFocusedProvider = { true },
            )

            ChannelItem(
                channelProvider = { Channel.EXAMPLE },
                recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
                showEpgProgrammeProgressProvider = { true },
                isCurrentPlayingProvider = { true },
            )
        }
    }
}
