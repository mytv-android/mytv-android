package com.github.mytv.android.ui.screen.push

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import com.github.mytv.core.util.utils.actionView
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.Qrcode
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.utlis.HttpServer
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
@Composable
fun PushScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    LaunchedEffect(Unit) {
        while (true) {
            settingsViewModel.refresh()
            delay(1000)
        }
    }

    AppScreen(
        modifier = modifier,
        header = { Text(stringResource(R.string.ui_dashboard_module_push)) },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        PushContent()
    }
}

@Composable
fun PushContent(modifier: Modifier = Modifier) {
    val serverUrl = HttpServer.serverUrl
    val context = LocalContext.current
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme

    // 二维码放白底卡片：深色主题下改用反色那一档的深色前景，避免浅色码点落在白底上（反相码不少扫码器认不出）
    val isLight = colors.surface.luminance() > 0.5f
    val qrColorScheme = if (isLight) colors else colors.copy(
        primary = colors.inversePrimary,
        secondary = colors.inversePrimary,
        tertiary = colors.inversePrimary,
        surfaceContainerHighest = colors.inverseSurface,
        onSurface = colors.inverseOnSurface,
        tertiaryContainer = colors.tertiary,
    )

    val url = serverUrl + "?lang=${stringResource(R.string.lang_code)}"
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .background(Color.White, dynamicCinema.shapes.hero)
                    .padding(16.dp),
            ) {
                MaterialTheme(colorScheme = qrColorScheme) {
                    Qrcode(
                        modifier = Modifier
                            .width(220.dp)
                            .height(220.dp)
                            .clickableNoIndication { context.actionView(url) },
                        text = url,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "${stringResource(R.string.ui_push_service_started)}${url}",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurface,
            )
            Text(
                stringResource(R.string.ui_push_scan_qr),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun PushScreenPreview() {
    MyTvTheme {
        PushScreen()
    }
}