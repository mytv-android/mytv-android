package com.github.mytv.android.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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

@Composable
fun DashboardTime(modifier: Modifier = Modifier) {
    val timeFormat = remember { SimpleDateFormat("MM/dd EEE HH:mm:ss", Locale.getDefault()) }
    val formatted by produceState(timeFormat.format(System.currentTimeMillis())) {
        while (true) {
            delay(1000)
            value = timeFormat.format(System.currentTimeMillis())
        }
    }
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier,
        isFocusable = false,
        color = dynamicCinema.surfaces.content.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatted,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                )
            )
        }
    }
}
