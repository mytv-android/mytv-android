package com.github.mytv.android.ui.screensold.webview.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.theme.MyTvTheme

@Composable
fun WebViewPlaceholder(
    modifier: Modifier = Modifier,
    message: String = "加载中...",
    // 与播放器一致：占位层底色纯黑，不随主题走
    containerColor: Color = Color.Black,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(containerColor),
    ) {
        Text(
            text = message,
            modifier = Modifier.align(Alignment.Center),
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun WebViewPlaceholderPreview() {
    MyTvTheme {
        WebViewPlaceholder()
    }
}