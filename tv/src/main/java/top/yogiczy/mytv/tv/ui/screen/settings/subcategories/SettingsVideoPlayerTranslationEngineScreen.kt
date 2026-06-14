package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import top.yogiczy.mytv.tv.ui.material.ListItem
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.visible
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource

private data class TranslationEngineOption(
    val value: String,
    val labelResId: Int,
)

private val translationEngineOptions = listOf(
    TranslationEngineOption("", R.string.ui_player_view_asr_translation_not_configured),
    TranslationEngineOption("tencent", R.string.ui_player_view_asr_translation_engine_tencent),
    TranslationEngineOption("baidu", R.string.ui_player_view_asr_translation_engine_baidu),
    TranslationEngineOption("mtranserver", R.string.ui_player_view_asr_translation_engine_mtranserver),
)

@Composable
fun SettingsVideoPlayerTranslationEngineScreen(
    modifier: Modifier = Modifier,
    engineProvider: () -> String = { "" },
    onEngineChanged: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentEngine = engineProvider()
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            Text(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_settings)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_engine)}"
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(translationEngineOptions) { option ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onEngineChanged(option.value) }),
                    headlineContent = { Text(stringResource(option.labelResId)) },
                    trailingContent = {
                        Icon(
                            Filled.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.visible(currentEngine == option.value),
                        )
                    },
                    selected = false,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerTranslationEngineScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerTranslationEngineScreen()
    }
}
