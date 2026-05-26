package top.yogiczy.mytv.tv.ui.screensold.epg.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.DenseListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Locale
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource

@Composable
fun EpgDayItem(
    modifier: Modifier = Modifier,
    dayProvider: () -> String = { "" }, // 格式：E MM-dd
    isSelectedProvider: () -> Boolean = { false },
    onDaySelected: () -> Unit = {},
) {
    val day = dayProvider()
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(isFocused) {
        if (isFocused) {
            onDaySelected()
        }
    }
    val dateFormat = SimpleDateFormat("E MM-dd", Locale.getDefault())
    val today = dateFormat.format(System.currentTimeMillis())
    val tomorrow =
        dateFormat.format(System.currentTimeMillis() + 24 * 3600 * 1000)
    val dayAfterTomorrow =
        dateFormat.format(System.currentTimeMillis() + 48 * 3600 * 1000)

    DenseListItem(
        modifier = modifier
            .handleKeyEvents(onSelect = onDaySelected),
        selected = isSelectedProvider(),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),//primary.copy(alpha = 0.8f),
        focusedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,//onPrimary,
        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f),
        selectedContentColor = MaterialTheme.colorScheme.onSecondary,
        headlineContent = {
            val lines = day.split(" ")

            Text(
                when (day) {
                    today -> stringResource(R.string.ui_epg_item_today)
                    tomorrow -> stringResource(R.string.ui_epg_item_tomorrow)
                    dayAfterTomorrow -> stringResource(R.string.ui_epg_item_day_after_tomorrow)
                    else -> lines[0]
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Text(
                lines[1],
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
        interactionSource = interactionSource,
        isFocused = isFocused,
    )
}

@Preview
@Composable
private fun EpgDayItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            EpgDayItem(
                dayProvider = { "周一 07-09" },
            )

            EpgDayItem(
                dayProvider = { "周一 07-09" },
                isSelectedProvider = { true },
            )
        }
    }
}