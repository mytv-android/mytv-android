package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.core.util.utils.humanizeMs
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsNetworkScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toNetworkRetryCountScreen: () -> Unit = {},
    toNetworkRetryIntervalScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_network)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
            modifier = Modifier.focusRequester(firstItemFocusRequester),
            headlineContent = stringResource(R.string.ui_network_retry_count),
            supportingContent = stringResource(R.string.ui_network_retry_count_desc),
            trailingContent = Configs.networkRetryCount.toString(),
            index = 1,
            onSelect = toNetworkRetryCountScreen,
            link = true,
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_network_retry_interval),
            supportingContent = stringResource(R.string.ui_network_retry_interval_desc),
            trailingContent = Configs.networkRetryInterval.humanizeMs(),
            index = -1,
            onSelect = toNetworkRetryIntervalScreen,
            link = true,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsNetworkScreenPreview() {
    MyTvTheme {
        SettingsNetworkScreen()
    }
}
