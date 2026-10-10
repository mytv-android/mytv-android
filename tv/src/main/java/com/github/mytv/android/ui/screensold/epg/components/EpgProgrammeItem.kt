package com.github.mytv.android.ui.screensold.epg.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.DenseListItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource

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
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    var isFocused by remember { mutableStateOf(false) }

    DenseListItem(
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
            ),
        selected = isSelected,
        headlineContent = {
            Text("${timeFormat.format(programme.startAt)}    ${programme.title}", maxLines = if (isFocused) Int.MAX_VALUE else 1)
        },
        trailingContent = {
            if (programme.isLive()) {
                Icon(Filled.PlayArrow, contentDescription = null)
            } else if (isPlaybackProvider()) {
                Text(stringResource(R.string.ui_channel_info_now_replay))
            } else if (programme.endAt < System.currentTimeMillis() && supportPlaybackProvider()) {
                Text(stringResource(R.string.ui_channel_info_replay))
            } else if (programme.startAt > System.currentTimeMillis()) {
                if (hasReservedProvider()) Text(stringResource(R.string.ui_channel_info_reserved))
                else Text(stringResource(R.string.ui_channel_info_reserve))
            }
        },
        supportingContent = {
            programme.description?.let {
                Text(it, maxLines = if (isFocused) Int.MAX_VALUE else 1)
            }
        },
        isFocused = isFocused,
    )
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