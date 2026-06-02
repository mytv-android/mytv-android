package top.yogiczy.mytv.tv.ui.screen.push

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.util.utils.actionView
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.components.Qrcode
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.utils.AppRefreshCoordinator
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.clickableNoIndication
import top.yogiczy.mytv.tv.utlis.HttpServer
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
@Composable
fun PushScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    LaunchedEffect(Unit) {
        while (true) {
            AppRefreshCoordinator.requestSettingsRefresh(settingsViewModel)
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

    val url = serverUrl + "?lang=${stringResource(R.string.lang_code)}"
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Qrcode(
                modifier = Modifier
                    .width(220.dp)
                    .height(220.dp)
                    .clickableNoIndication { context.actionView(url) },
                text = url,
            )

            Spacer(Modifier.height(20.dp))
            Text(
                "${stringResource(R.string.ui_push_service_started)}${url}",
                style = MaterialTheme.typography.titleMedium,
                color = dynamicCinema.surfaces.overlayContent,
            )
            Text(
                stringResource(R.string.ui_push_scan_qr),
                style = MaterialTheme.typography.bodyMedium,
                color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.7f),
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