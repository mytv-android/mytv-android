package com.github.mytv.android.ui.screensold.datetime.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import java.text.SimpleDateFormat
import java.util.Locale

/** 视频浮层右上角的日期时间：上行“月/日 星期”次要色，下行时分秒；数字等宽，走秒不抖 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DateTimeDetail(
    modifier: Modifier = Modifier,
    timestamp: Long = rememberTimestamp(),
) {
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val dateFormat = remember { SimpleDateFormat("MM/dd EEE", Locale.getDefault()) }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = dateFormat.format(timestamp),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = videoOverlay.contentVariant,
        )
        Text(
            text = timeFormat.format(timestamp),
            style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
            color = videoOverlay.content,
        )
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