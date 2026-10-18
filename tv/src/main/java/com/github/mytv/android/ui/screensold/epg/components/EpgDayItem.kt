package com.github.mytv.android.ui.screensold.epg.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screensold.components.overlayItemBackground
import com.github.mytv.android.ui.screensold.components.overlayItemColors
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

/** 日期：两行文字（星期 / 日期），当前日期主题色加粗，不填色块；焦点是浮层焦点胶囊 */
@Composable
fun EpgDayItem(
    modifier: Modifier = Modifier,
    dayProvider: () -> String = { "" }, // 格式：E MM-dd
    isSelectedProvider: () -> Boolean = { false },
    onDaySelected: () -> Unit = {},
    onDayConfirmed: () -> Unit = onDaySelected,
) {
    val day = dayProvider()
    val isSelected = isSelectedProvider()
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(isFocused) {
        if (isFocused) {
            onDaySelected()
        }
    }
    val today = EPG_DAY_ITEM_FMT.format(System.currentTimeMillis())
    val tomorrow =
        EPG_DAY_ITEM_FMT.format(System.currentTimeMillis() + 24 * 3600 * 1000)
    val dayAfterTomorrow =
        EPG_DAY_ITEM_FMT.format(System.currentTimeMillis() + 48 * 3600 * 1000)

    val colors = overlayItemColors(isFocused)
    val shape = LocalDynamicCinemaTokens.current.shapes.pill
    val lines = day.split(" ")

    Column(
        modifier = modifier
            .handleKeyEvents(onSelect = onDayConfirmed)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .overlayItemBackground(colors, shape)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            when (day) {
                today -> stringResource(R.string.ui_epg_item_today)
                tomorrow -> stringResource(R.string.ui_epg_item_tomorrow)
                dayAfterTomorrow -> stringResource(R.string.ui_epg_item_day_after_tomorrow)
                else -> lines[0]
            },
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (isSelected) FontWeight.Bold else null,
            color = if (isSelected) colors.accent else colors.variant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Text(
            lines[1],
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = if (isSelected) colors.accent else colors.variant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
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

// 日期条每个 chip 每帧都要格式化三次；文件级单例避免重复解析 Pattern。
private val EPG_DAY_ITEM_FMT = SimpleDateFormat("E MM-dd", Locale.getDefault())
