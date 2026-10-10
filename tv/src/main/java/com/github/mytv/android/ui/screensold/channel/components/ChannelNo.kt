package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.theme.MyTvTheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelNumber(
    modifier: Modifier = Modifier,
    channelNumberProvider: () -> String = { "" },
) {
    if(channelNumberProvider().isNotEmpty()) {
        Box(
            modifier = modifier
                .height(48.dp)
                .background(MaterialTheme.colorScheme.tertiary, MaterialTheme.shapes.medium)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = channelNumberProvider(),
                style = MaterialTheme.typography.displayMediumEmphasized,
                color = MaterialTheme.colorScheme.onTertiary,
            )
        }
    }
}

@Preview
@Composable
private fun ChannelNumberPreview() {
    MyTvTheme {
        ChannelNumber(channelNumberProvider = { "01" })
    }
}