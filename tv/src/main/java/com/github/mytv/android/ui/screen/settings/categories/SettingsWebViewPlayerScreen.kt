package com.github.mytv.android.ui.screen.settings.categories

import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.util.utils.headersValid
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.components.webViewCoreChoice
import com.github.mytv.android.ui.screen.settings.components.webViewLayerAccelChoice
import com.github.mytv.android.ui.screen.settings.components.webViewLoadTimeoutChoice
import com.github.mytv.android.ui.screen.settings.components.webViewLoadingStyleChoice
import com.github.mytv.android.ui.screen.settings.components.webViewResolutionChoice
import com.github.mytv.android.ui.screen.settings.components.webViewUaPresetChoice
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

/**
 * 网页源播放：网页内核（内核、替换系统 WebView）、加载与显示（超时、加载样式、缩放、UA、图片、图层加速），最后是清除缓存。
 * 单选项都在选择面板里改（原各自的子页已删除）。
 */
@Composable
fun SettingsWebViewPlayerScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val cacheClearedText = stringResource(R.string.ui_webview_cache_cleared)
    val logger = remember { Logger.create("SettingsWebViewPlayerScreen") }

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.ui_channel_view_webview_player),
        summary = stringResource(R.string.settings_player_webview_desc),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_webview_core, key = "webview_core") {
            item(key = "webview_core") {
                SettingsPickerItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.ui_player_view_webview_core),
                    choice = webViewCoreChoice(),
                )
            }

            item(key = "webview_replace_system") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_replace_system_webview),
                    supportingContent = stringResource(R.string.ui_replace_system_webview_desc),
                    trailingContent = {
                        Switch(Configs.replaceSystemWebView, null)
                    },
                    onSelect = {
                        Configs.replaceSystemWebView = !Configs.replaceSystemWebView
                    },
                )
            }
        }

        settingsSection(R.string.settings_section_webview_loading, key = "webview_loading") {
            item(key = "webview_load_timeout") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_webview_load_timeout),
                    choice = webViewLoadTimeoutChoice(),
                    description = stringResource(R.string.ui_webview_load_timeout_desc),
                )
            }

            item(key = "webview_loading_style") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_webview_loading_style),
                    choice = webViewLoadingStyleChoice(),
                    description = stringResource(R.string.ui_webview_loading_style_desc),
                )
            }

            item(key = "webview_resolution") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_webview_resolution),
                    choice = webViewResolutionChoice(),
                    description = stringResource(R.string.ui_webview_resolution_desc),
                )
            }

            item(key = "webview_ua_preset") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_webview_ua_preset),
                    choice = webViewUaPresetChoice(),
                    description = stringResource(R.string.ui_webview_ua_preset_desc),
                )
            }

            item(key = "webview_load_image") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_webview_load_image),
                    supportingContent = stringResource(R.string.ui_webview_load_image_desc),
                    trailingContent = {
                        Switch(Configs.webViewLoadImage, null)
                    },
                    onSelect = {
                        Configs.webViewLoadImage = !Configs.webViewLoadImage
                    },
                )
            }

            item(key = "webview_layer_accel") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_webview_layer_accel),
                    choice = webViewLayerAccelChoice(),
                    description = stringResource(R.string.ui_webview_layer_accel_desc),
                )
            }
        }

        settingsSection(title = null, key = "webview_cache") {
            item(key = "webview_clear_cache") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_webview_clear_cache),
                    supportingContent = stringResource(R.string.ui_webview_clear_cache_desc),
                    onSelect = {
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            runCatching {
                                // 仅通过系统 WebView 缓存接口清理；X5 内核缓存在未初始化时无法安全构造，
                                // 且 X5 内核与系统 WebView 共用同一份磁盘缓存目录，此处不做额外处理。
                                WebView(Globals.context).clearCache(true)
                            }.onFailure { e ->
                                logger.e("清除WebView缓存失败", e)
                            }
                            logger.i("已清除WebView缓存")
                            Snackbar.show(cacheClearedText)
                        }
                    },
                )
            }
        }
    }
}
