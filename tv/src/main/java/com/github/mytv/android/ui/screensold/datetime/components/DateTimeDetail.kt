package com.github.mytv.android.ui.screensold.datetime.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun DateTimeDetail(
    modifier: Modifier = Modifier,
    timestamp: Long = rememberTimestamp(),
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val dateFormat = SimpleDateFormat("MM/dd EEE", Locale.getDefault())
    Box(
        modifier = modifier
            .height(48.dp)
            .padding(horizontal = 12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = dateFormat.format(timestamp),
                style = MaterialTheme.typography.labelMedium,
                color = dynamicCinema.surfaces.overlayContent,
            )
            Text(
                text = timeFormat.format(timestamp),
                style = MaterialTheme.typography.titleLarge,
                color = dynamicCinema.surfaces.overlayContent,
            )
        }
    }
}

@Composable
private fun rememberTimestamp(): Long {
    var timestamp by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            timestamp = System.currentTimeMillis()
        }
    }

    return timestamp
}

@Preview
@Composable
private fun DateTimeDetailPreview() {
    MyTvTheme {
        DateTimeDetail()
    }
}