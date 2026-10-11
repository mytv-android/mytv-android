package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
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
 * 新版频道面板里的频道卡片：卡片规格（card 72%、12dp、聚焦反色 + 1.04 放大，低性能不放大），
 * 台标放 16:9 深色台标位，台名 14sp、节目 12sp；正在播放加三竖条；节目进度是卡片底部 4dp 细线，只画已播部分。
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
    // 卡片聚焦放大 1.04（低性能令牌为 1，不放大也不动画）
    val scale by animateFloatAsState(
        targetValue = if (isFocused) dynamicCinema.focus.scale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "channelItemScale",
    )

    Card(
        modifier = modifier
            .width(124.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(onSelect = onChannelSelected, onLongSelect = onChannelFavoriteToggle),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column {
            ChannelLogo(
                channelProvider = channelProvider,
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 0.dp,
                numberStyle = MaterialTheme.typography.titleMedium,
            )

            Box(modifier = Modifier.height(60.dp)) {
                ChannelItemContent(
                    channelProvider = channelProvider,
                    recentEpgProgramme = recentEpgProgramme,
                    isFocusedProvider = { isFocused },
                    isCurrentPlaying = isCurrentPlayingProvider(),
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
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.SpaceAround,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleSmall,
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
        Text(
            recentEpgProgramme?.now?.title ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = 0.74f),
            maxLines = 1,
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

            ChannelItem(
                channelProvider = { Channel.EXAMPLE },
                recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
                showEpgProgrammeProgressProvider = { true },
                initialFocusedProvider = { true },
            )
        }
    }
}
