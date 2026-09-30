package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.text.DecimalFormat

@Composable
fun SettingsVideoPlayerTranslationScreen(
    modifier: Modifier = Modifier,
    engineProvider: () -> String = { "" },
    toTranslationEngineScreen: () -> Unit = {},
    targetLangProvider: () -> String = { "en" },
    toTranslationTargetLangScreen: () -> Unit = {},
    fontScaleProvider: () -> Float = { 1f },
    toTranslationFontScaleScreen: () -> Unit = {},
    tencentSecretIdProvider: () -> String = { "" },
    onTencentSecretIdChanged: (String) -> Unit = {},
    tencentSecretKeyProvider: () -> String = { "" },
    onTencentSecretKeyChanged: (String) -> Unit = {},
    baiduAppIdProvider: () -> String = { "" },
    onBaiduAppIdChanged: (String) -> Unit = {},
    baiduSecretKeyProvider: () -> String = { "" },
    onBaiduSecretKeyChanged: (String) -> Unit = {},
    mtranserverUrlProvider: () -> String = { "" },
    onMTranServerUrlChanged: (String) -> Unit = {},
    mtranserverTokenProvider: () -> String = { "" },
    onMTranServerTokenChanged: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val engine = engineProvider()

    val langOptions = listOf(
        "en" to "English",
        "zh" to "中文",
        "ja" to "日本語",
        "ko" to "한국어",
        "fr" to "Français",
        "de" to "Deutsch",
        "es" to "Español",
        "ru" to "Русский",
        "pt" to "Português",
        "it" to "Italiano",
        "th" to "ไทย",
        "vi" to "Tiếng Việt",
        "id" to "Bahasa Indonesia",
        "ms" to "Bahasa Melayu",
        "ar" to "العربية",
        "yue" to "粤语",
    )

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            Text(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_channel_view_player)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_settings)}"
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_player_view_asr_translation_engine),
                trailingContent = when (engine) {
                    "tencent" -> stringResource(R.string.ui_player_view_asr_translation_engine_tencent)
                    "baidu" -> stringResource(R.string.ui_player_view_asr_translation_engine_baidu)
                    "mtranserver" -> stringResource(R.string.ui_player_view_asr_translation_engine_mtranserver)
                    else -> stringResource(R.string.ui_player_view_asr_translation_not_configured)
                },
                onSelect = toTranslationEngineScreen,
                link = true,
                index = 1,
            )
        }

        item {
            val currentLang = targetLangProvider().ifBlank { "en" }
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_player_view_asr_translation_target_lang),
                supportingContent = stringResource(R.string.ui_player_view_asr_translation_target_lang_desc),
                trailingContent = langOptions.find { it.first == currentLang }?.second ?: currentLang,
                onSelect = toTranslationTargetLangScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_player_view_asr_translation_font_scale),
                supportingContent = stringResource(R.string.ui_player_view_asr_translation_font_scale_desc),
                trailingContent = "×${DecimalFormat("#.#").format(fontScaleProvider())}",
                onSelect = toTranslationFontScaleScreen,
                link = true,
            )
        }

        when (engine) {
            "tencent" -> {
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_tencent_secret_id),
                        trailingContent = if (tencentSecretIdProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        remoteConfig = true,
                    )
                }
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_tencent_secret_key),
                        trailingContent = if (tencentSecretKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        remoteConfig = true,
                    )
                }
            }
            "baidu" -> {
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_baidu_app_id),
                        trailingContent = if (baiduAppIdProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        remoteConfig = true,
                    )
                }
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_baidu_secret_key),
                        trailingContent = if (baiduSecretKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        remoteConfig = true,
                    )
                }
            }
            "mtranserver" -> {
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_url),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_url_desc),
                        trailingContent = if (mtranserverUrlProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        remoteConfig = true,
                    )
                }
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_token),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_token_desc),
                        trailingContent = if (mtranserverTokenProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        remoteConfig = true,
                    )
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerTranslationScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerTranslationScreen()
    }
}
