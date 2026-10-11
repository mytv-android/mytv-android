package com.github.mytv.android.ui.screensold.main.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.PopupContent
import com.github.mytv.android.ui.screensold.components.OverlayButton
import com.github.mytv.android.ui.utils.focusOnLaunched
import dev.chrisbanes.haze.HazeState

@Composable
fun PlaybackEndedOptionScreen(
    modifier: Modifier = Modifier,
    visibleProvider: () -> Boolean = { false },
    autoNextSecondsProvider: () -> Int = { MainContentState.PLAYBACK_END_AUTO_NEXT_SECONDS },
    onPlayNextProgramme: () -> Unit = {},
    onBackToLive: () -> Unit = {},
    hazeState: HazeState? = null,
) {
    val visible = visibleProvider()
    val initialSeconds = autoNextSecondsProvider().coerceAtLeast(1)
    var remainingSeconds by remember(visible) { mutableIntStateOf(initialSeconds) }

    LaunchedEffect(visible, remainingSeconds) {
        if (!visible) return@LaunchedEffect
        if (remainingSeconds <= 0) {
            onPlayNextProgramme()
            return@LaunchedEffect
        }
        delay(1000)
        remainingSeconds -= 1
    }

    PopupContent(
        visibleProvider = visibleProvider,
        onDismissRequest = onBackToLive,
    ) {
        Drawer(
            onDismissRequest = onBackToLive,
            position = DrawerPosition.Bottom,
            hazeState = hazeState,
        ) {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.sizeIn(maxWidth = 556.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_playback_ended_title),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.ui_playback_ended_next_with_countdown,
                            remainingSeconds,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 浮层里的按钮：没有底色，聚焦是浅色胶囊
                    OverlayButton(
                        modifier = Modifier.focusOnLaunched(),
                        onSelect = onPlayNextProgramme,
                    ) {
                        Text(
                            stringResource(R.string.ui_playback_ended_play_next),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }

                    OverlayButton(
                        onSelect = onBackToLive,
                    ) {
                        Text(
                            stringResource(R.string.ui_playback_ended_back_live),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
}
