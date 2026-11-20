package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.settings.components.SettingsAction
import com.github.mytv.android.ui.screen.settings.components.SettingsActionItem
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.AppCacheCategory
import com.github.mytv.android.ui.utils.AppCacheCleaner
import com.github.mytv.core.util.utils.humanizeBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 缓存管理：按类别列出缓存占用，每类单独清除；最后一行清除全部。
 * 占用是异步统计的，统计完成前取值显示「—」。
 */
@Composable
fun SettingsCacheScreen(
    modifier: Modifier = Modifier,
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val cacheClearedText = stringResource(R.string.ui_cache_cleared)
    // null = 还没统计完
    var sizes by remember { mutableStateOf<Map<AppCacheCategory, Long>?>(null) }
    var clearing by remember { mutableStateOf<AppCacheCategory?>(null) }
    var clearingAll by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableLongStateOf(0L) }

    LaunchedEffect(refreshKey) {
        sizes = withContext(Dispatchers.IO) { AppCacheCleaner.categorySizes() }
    }

    // null = 清除全部
    val clear: (AppCacheCategory?) -> Unit = { category ->
        coroutineScope.launch {
            clearing = category
            clearingAll = category == null
            if (category == null) AppCacheCleaner.clearAllCaches()
            else AppCacheCleaner.clearCategory(category)
            clearing = null
            clearingAll = false
            refreshKey = System.currentTimeMillis()

            Snackbar.show(cacheClearedText)
            onReload()
        }
    }

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_cache_title),
        summary = stringResource(R.string.settings_cache_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_cache_usage, key = "cache_usage") {
            AppCacheCategory.entries.forEachIndexed { index, category ->
                item(key = "cache_${category.name}") {
                    SettingsActionItem(
                        modifier = if (index == 0) {
                            Modifier.focusRequester(firstItemFocusRequester)
                        } else {
                            Modifier
                        },
                        title = stringResource(category.titleRes),
                        valueLabel = sizes?.get(category)?.humanizeBytes() ?: "—",
                        actions = listOf(
                            SettingsAction(
                                label = stringResource(R.string.settings_action_clear),
                                loading = clearing == category,
                                onSelect = { clear(category) },
                            ),
                        ),
                    )
                }
            }
        }

        settingsSection(title = null, key = "cache_clear_all") {
            item(key = "cache_clear_all") {
                SettingsActionItem(
                    title = stringResource(R.string.settings_cache_clear_all),
                    valueLabel = sizes?.values?.sum()?.humanizeBytes() ?: "—",
                    actions = listOf(
                        SettingsAction(
                            label = stringResource(R.string.settings_action_clear),
                            loading = clearingAll,
                            onSelect = { clear(null) },
                        ),
                    ),
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCacheScreenPreview() {
    MyTvTheme {
        SettingsCacheScreen()
    }
}
