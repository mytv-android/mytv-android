package com.github.mytv.android.ui.screensold.epg.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.screensold.components.overlayItemBackground
import com.github.mytv.android.ui.screensold.components.overlayItemColors
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

/**
 * 节目行：纯文字（时间一列 + 节目名 + 状态文字），行不画框，焦点是浮层焦点胶囊。
 * 直播中的节目：时间、节目名、状态用主题色，节目名下一条 2dp 细线只画已播部分；正在播放的节目加粗。
 * 简介静止时一行、聚焦时展开（与原来一致）。
 */
@Composable
fun EpgProgrammeItem(
    modifier: Modifier = Modifier,
    epgProgrammeProvider: () -> EpgProgramme = { EpgProgramme() },
    supportPlaybackProvider: () -> Boolean = { false },
    isPlaybackProvider: () -> Boolean = { false },
    hasReservedProvider: () -> Boolean = { false },
    onPlayback: () -> Unit = {},
    onReserve: () -> Unit = {},
    onLive: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    isSelected: Boolean = false,
) {
    val programme = epgProgrammeProvider()

    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val shape = LocalDynamicCinemaTokens.current.shapes.pill
    val typography = MaterialTheme.typography

    val nowMs = System.currentTimeMillis()
    val isLive = programme.isLive()
    val isPlayback = isPlaybackProvider()
    val isPast = programme.endAt < nowMs
    // 正在播放：回放中的节目，或没在回放时的直播节目
    val isCurrent = isSelected && (isLive || isPlayback)

    val hasReserved = if (!isLive && !isPlayback && !isPast) hasReservedProvider() else false
    val status = when {
        isLive -> stringResource(R.string.ui_portrait_on_air)
        isPlayback -> stringResource(R.string.ui_channel_info_now_replay)
        isPast && supportPlaybackProvider() -> stringResource(R.string.ui_channel_info_replay)
        programme.startAt > nowMs -> {
            if (hasReserved) stringResource(R.string.ui_channel_info_reserved)
            else stringResource(R.string.ui_channel_info_reserve)
        }

        else -> null
    }
    val statusColor = when {
        isLive || isPlayback || isPast -> colors.accent
        hasReserved -> colors.accent
        else -> colors.variant
    }

    Row(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(
                onUp = onMoveUp,
                onDown = onMoveDown,
                onSelect = {
                    val currentTime = System.currentTimeMillis()
                    when {
                        // 节目已结束，支持回放
                        programme.endAt < currentTime && supportPlaybackProvider() -> onPlayback()
                        // 节目正在播放，回到直播
                        programme.startAt <= currentTime && currentTime <= programme.endAt -> onLive()
                        // 节目未开始，预约
                        programme.startAt > currentTime -> onReserve()
                    }
                }
            )
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .overlayItemBackground(colors, shape)
            .focusable()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = EPG_PROGRAMME_TIME_FMT.format(programme.startAt),
            modifier = Modifier.widthIn(min = 44.dp),
            style = typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = if (isLive) colors.accent else colors.variant,
            maxLines = 1,
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = programme.title,
                style = typography.titleMedium,
                fontWeight = if (isCurrent) FontWeight.Bold else null,
                color = when {
                    isLive || isCurrent -> colors.accent
                    isPast -> colors.variant
                    else -> colors.content
                },
                maxLines = if (isFocused) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isLive) {
                ProgressBar(
                    progress = programme.progress(),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .height(2.dp),
                    colors = ProgressBarColors(barColor = Color.Transparent, progressColor = colors.accent),
                )
            }
            // 简介与原来一致：静止一行，聚焦时展开全文
            val description = programme.description
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    modifier = Modifier.padding(top = 4.dp),
                    style = typography.bodyMedium,
                    color = colors.variant,
                    maxLines = if (isFocused) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (status != null) {
            Text(
                text = status,
                style = typography.labelLarge,
                color = statusColor,
                maxLines = 1,
            )
        }
    }
}

@Preview
@Composable
private fun EpgProgrammeItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            EpgProgrammeItem(
                epgProgrammeProvider = { EpgProgramme.EXAMPLE },
            )
            EpgProgrammeItem(
                epgProgrammeProvider = {
                    EpgProgramme.EXAMPLE.copy(
                        startAt = System.currentTimeMillis() - 200000,
                        endAt = System.currentTimeMillis() - 100000,
                    )
                },
            )
            EpgProgrammeItem(
                epgProgrammeProvider = {
                    EpgProgramme.EXAMPLE.copy(
                        startAt = System.currentTimeMillis() + 100000,
                        endAt = System.currentTimeMillis() + 200000,
                    )
                },
            )
            EpgProgrammeItem(
                epgProgrammeProvider = {
                    EpgProgramme.EXAMPLE.copy(
                        startAt = System.currentTimeMillis() + 100000,
                        endAt = System.currentTimeMillis() + 200000,
                    )
                },
                hasReservedProvider = { true },
            )
        }
    }
}

// 每个节目行都会用到；提到文件级单例，避免逐行 new（含 Locale 查询与 Pattern 解析）。
private val EPG_PROGRAMME_TIME_FMT = SimpleDateFormat("HH:mm", Locale.getDefault())
