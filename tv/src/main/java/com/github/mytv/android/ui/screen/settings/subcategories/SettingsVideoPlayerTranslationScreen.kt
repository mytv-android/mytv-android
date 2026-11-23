package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.LocalSettingsItemPosition
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsItemPosition
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.components.translationEngineChoice
import com.github.mytv.android.ui.screen.settings.components.translationLlmProtocolChoice
import com.github.mytv.android.ui.screen.settings.components.translationLlmThinkingChoice
import com.github.mytv.android.ui.screen.settings.components.translationPositionChoice
import com.github.mytv.android.ui.screen.settings.components.translationTargetLangChoice
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.theme.MyTvTheme
import java.text.DecimalFormat

@Composable
fun SettingsVideoPlayerTranslationScreen(
    modifier: Modifier = Modifier,
    engineProvider: () -> String = { "" },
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
    llmEndpointProvider: () -> String = { "" },
    onLlmEndpointChanged: (String) -> Unit = {},
    llmModelProvider: () -> String = { "" },
    onLlmModelChanged: (String) -> Unit = {},
    llmApiKeyProvider: () -> String = { "" },
    onLlmApiKeyChanged: (String) -> Unit = {},
    llmUaProvider: () -> String = { "" },
    onLlmUaChanged: (String) -> Unit = {},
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

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_enhance)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_settings)}"
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            // 旧版页面靠行的 index 取分段圆角；选择行没有 index 参数，用位置给出组首的上外角
            CompositionLocalProvider(LocalSettingsItemPosition provides SettingsItemPosition(0, 2)) {
                SettingsPickerItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.ui_player_view_asr_translation_engine),
                    choice = translationEngineChoice(),
                )
            }
        }

        item {
            SettingsPickerItem(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.ui_player_view_asr_translation_target_lang),
                choice = translationTargetLangChoice(),
                description = stringResource(R.string.ui_player_view_asr_translation_target_lang_desc),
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

        item {
            SettingsChoiceItem(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.ui_player_view_asr_translation_position),
                choice = translationPositionChoice(),
                description = stringResource(R.string.ui_player_view_asr_translation_position_desc),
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
            "llm" -> {
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_llm_endpoint),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_llm_endpoint_desc),
                        trailingText = if (llmEndpointProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = llmEndpointProvider(),
                        onValueChange = onLlmEndpointChanged,
                    )
                }
                item {
                    SettingsChoiceItem(
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_player_view_asr_translation_llm_protocol),
                        choice = translationLlmProtocolChoice(),
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_llm_model),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_llm_model_desc),
                        trailingText = if (llmModelProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        value = llmModelProvider(),
                        onValueChange = onLlmModelChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_llm_api_key),
                        trailingText = if (llmApiKeyProvider().isNotBlank())
                            stringResource(R.string.ui_player_view_asr_translation_configured)
                        else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                        index = -1,
                        value = llmApiKeyProvider(),
                        onValueChange = onLlmApiKeyChanged,
                    )
                }
                item {
                    SettingsTextListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_player_view_asr_translation_llm_ua),
                        supportingContent = stringResource(R.string.ui_player_view_asr_translation_llm_ua_desc),
                        value = llmUaProvider(),
                        onValueChange = onLlmUaChanged,
                    )
                }
                item {
                    SettingsChoiceItem(
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_player_view_asr_translation_llm_thinking),
                        choice = translationLlmThinkingChoice(),
                        description = stringResource(R.string.ui_player_view_asr_translation_llm_thinking_desc),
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
