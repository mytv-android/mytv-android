package com.github.mytv.android.ui.screen.dashboard.components

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import java.text.SimpleDateFormat
import java.util.Locale

/** 时钟胶囊：日期用次要色，时间用等宽数字（首页、节目指南顶栏共用） */
@Composable
fun DashboardTime(modifier: Modifier = Modifier) {
    val locale = Locale.getDefault()
    val dateFormat = remember(locale) {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMdEEE"), locale)
    }
    val timeFormat = remember(locale) { SimpleDateFormat("HH:mm:ss", locale) }
    fun format(now: Long) = dateFormat.format(now) to timeFormat.format(now)

    // 每秒取一次时间，文字不变时不触发重组
    val formatted by produceState(format(System.currentTimeMillis())) {
        while (true) {
            delay(1000)
            value = format(System.currentTimeMillis())
        }
    }
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier,
        isFocusable = false,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = dynamicCinema.shapes.pill,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = formatted.first,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatted.second,
                style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}
