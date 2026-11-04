package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.ifElse
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SettingsLogScreen(
    modifier: Modifier = Modifier,
    historyItemList: List<Logger.HistoryItem> = emptyList(),
    onBackPressed: () -> Unit = {},
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    var logItems by remember { mutableStateOf(historyItemList) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(lifecycle, ioDispatcher) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                logItems = withContext(ioDispatcher) { Logger.history }
                delay(1000)
            }
        }
    }
    val locale = Locale.getDefault()
    val timeFormat = remember(locale) { SimpleDateFormat("HH:mm:ss", locale) }
    
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.settings_category_debug)} / ${stringResource(R.string.ui_channel_view_log)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        itemsIndexed(logItems) { index, log ->
            ListItem(
                modifier = Modifier.ifElse(
                    index == 0,
                    Modifier.focusRequester(firstItemFocusRequester)
                ),
                leadingContent = { Icon(log.getLogIcon(), contentDescription = log.level.toString()) },
                headlineContent = { Text(log.tag) },
                supportingContent = { Text("${log.message} ${log.cause ?: ""}") },
                trailingContent = { Text(timeFormat.format(log.time)) },
                tonalElevation = 5.dp,
                selected = false,
                index = if (index == 0) 1 else if (index == logItems.size - 1) -1 else 0,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun Preview() {
    MyTvTheme {
        SettingsLogScreen(
            historyItemList = listOf(
                Logger.HistoryItem(
                    level = Logger.LevelType.DEBUG,
                    tag = "SettingsLogScreen",
                    message = "message level = Logger.LevelType.INFO,",
                    time = System.currentTimeMillis(),
                ),
                Logger.HistoryItem(
                    level = Logger.LevelType.INFO,
                    tag = "SettingsLogScreen",
                    message = "message level = Logger.LevelType.INFO,",
                    time = System.currentTimeMillis(),
                ),
                Logger.HistoryItem(
                    level = Logger.LevelType.WARN,
                    tag = "SettingsLogScreen",
                    message = "message level = Logger.LevelType.INFO,",
                    time = System.currentTimeMillis(),
                ),
                Logger.HistoryItem(
                    level = Logger.LevelType.ERROR,
                    tag = "SettingsLogScreen",
                    message = "message level = Logger.LevelType.INFO,",
                    cause = "java.lang.Exception: 401: Unauthorized",
                    time = System.currentTimeMillis(),
                ),
            )
        )
    }
}