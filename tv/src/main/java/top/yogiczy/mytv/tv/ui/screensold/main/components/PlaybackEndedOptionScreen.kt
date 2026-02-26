package top.yogiczy.mytv.tv.ui.screensold.main.components

import androidx.compose.foundation.focusable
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
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.Button
import top.yogiczy.mytv.tv.ui.material.Drawer
import top.yogiczy.mytv.tv.ui.material.DrawerPosition
import top.yogiczy.mytv.tv.ui.material.PopupContent
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

@Composable
fun PlaybackEndedOptionScreen(
    modifier: Modifier = Modifier,
    visibleProvider: () -> Boolean = { false },
    autoNextSecondsProvider: () -> Int = { MainContentState.PLAYBACK_END_AUTO_NEXT_SECONDS },
    onPlayNextProgramme: () -> Unit = {},
    onBackToLive: () -> Unit = {},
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
                    Button(
                        modifier = Modifier
                            .focusable()
                            .focusOnLaunched()
                            .handleKeyEvents(onSelect = onPlayNextProgramme),
                        onClick = onPlayNextProgramme,
                    ) {
                        Text(stringResource(R.string.ui_playback_ended_play_next))
                    }

                    Button(
                        modifier = Modifier
                            .focusable()
                            .handleKeyEvents(onSelect = onBackToLive),
                        onClick = onBackToLive,
                    ) {
                        Text(stringResource(R.string.ui_playback_ended_back_live))
                    }
                }
            }
        }
    }
}
