package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.theme.MyTvTheme
import java.text.DecimalFormat

@Composable
fun SettingsVideoPlayerTranslationScreen(
    modifier: Modifier = Modifier,
    engineProvider: () -> String = { "" },
    toTranslationEngineScreen: () -> Unit = {},
    targetLangProvider: () -> String = { "en" },
    toTranslationTargetLangScreen: () -> Unit = {},
    fontScaleProvider: () -> Float = { 1f },
    colorProvider: () -> Int = { 0 },
    toTranslationStyleScreen: () -> Unit = {},
    hideOriginalProvider: () -> Boolean = { false },
    onHideOriginalChanged: (Boolean) -> Unit = {},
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
    youdaoAppKeyProvider: () -> String = { "" },
    onYoudaoAppKeyChanged: (String) -> Unit = {},
    youdaoAppSecretProvider: () -> String = { "" },
    onYoudaoAppSecretChanged: (String) -> Unit = {},
    microsoftKeyProvider: () -> String = { "" },
    onMicrosoftKeyChanged: (String) -> Unit = {},
    microsoftRegionProvider: () -> String = { "" },
    onMicrosoftRegionChanged: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val engine = engineProvider()

    // 摘要：字号 ×N，颜色 0（透明）表示跟随字幕前景色
    val colorArgb = colorProvider()
    val colorText = if (colorArgb == 0) {
        stringResource(R.string.ui_player_view_asr_translation_color_follow)
    } else {
        String.format("#%06X", colorArgb and 0xFFFFFF)
    }
    val styleSummary = "×${DecimalFormat("#.#").format(fontScaleProvider())}  $colorText"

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
            BreadcrumbTitle(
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
                    "youdao" -> stringResource(R.string.ui_player_view_asr_translation_engine_youdao)
                    "google" -> stringResource(R.string.ui_player_view_asr_translation_engine_google)
                    "microsoft" -> stringResource(R.string.ui_player_view_asr_translation_engine_microsoft)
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
                headlineContent = stringResource(R.string.ui_player_view_asr_translation_style),
                supportingContent = stringResource(R.string.ui_player_view_asr_translation_style_desc),
                trailingContent = styleSummary,
                onSelect = toTranslationStyleScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_player_view_asr_translation_hide_original),
                supportingContent = stringResource(R.string.ui_player_view_asr_translation_hide_original_desc),
                trailingContent = {
                    Switch(hideOriginalProvider(), null)
                },
                onSelect = { onHideOriginalChanged(!hideOriginalProvider()) },
            )
        }

        when (engine) {
            "tencent" -> {
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_tencent_secret_id),
                        trailingText = if (tencentSecretIdProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = tencentSecretIdProvider(),
                        onValueChange = onTencentSecretIdChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_tencent_secret_key),
                        trailingText = if (tencentSecretKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        value = tencentSecretKeyProvider(),
                        onValueChange = onTencentSecretKeyChanged,
                    )
                }
            }
            "baidu" -> {
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_baidu_app_id),
                        trailingText = if (baiduAppIdProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = baiduAppIdProvider(),
                        onValueChange = onBaiduAppIdChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_baidu_secret_key),
                        trailingText = if (baiduSecretKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        value = baiduSecretKeyProvider(),
                        onValueChange = onBaiduSecretKeyChanged,
                    )
                }
            }
            "mtranserver" -> {
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_url),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_url_desc),
                        trailingText = if (mtranserverUrlProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = mtranserverUrlProvider(),
                        onValueChange = onMTranServerUrlChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_token),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_token_desc),
                        trailingText = if (mtranserverTokenProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        value = mtranserverTokenProvider(),
                        onValueChange = onMTranServerTokenChanged,
                    )
                }
            }
            "youdao" -> {
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_youdao_app_key),
                        trailingText = if (youdaoAppKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = youdaoAppKeyProvider(),
                        onValueChange = onYoudaoAppKeyChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_youdao_app_secret),
                        trailingText = if (youdaoAppSecretProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        value = youdaoAppSecretProvider(),
                        onValueChange = onYoudaoAppSecretChanged,
                    )
                }
            }
            "microsoft" -> {
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_microsoft_key),
                        trailingText = if (microsoftKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = microsoftKeyProvider(),
                        onValueChange = onMicrosoftKeyChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_microsoft_region),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_microsoft_region_desc),
                        trailingText = if (microsoftRegionProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        value = microsoftRegionProvider(),
                        onValueChange = onMicrosoftRegionChanged,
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
