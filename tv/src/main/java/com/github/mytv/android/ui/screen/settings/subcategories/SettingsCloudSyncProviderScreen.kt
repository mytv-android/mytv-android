package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.visible
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsCloudSyncProviderScreen(
    modifier: Modifier = Modifier,
    providerProvider: () -> CloudSyncProvider = { CloudSyncProvider.GITHUB_GIST },
    onProviderChanged: (CloudSyncProvider) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentProvider = providerProvider()
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_cloud_sync)} / ${stringResource(R.string.cloud_sync_provider)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(CloudSyncProvider.entries) { provider ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onProviderChanged(provider) }),
                    headlineContent = { Text(provider.label) },
                    trailingContent = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SettingsCloudSyncProviderSupportState(provider = provider)

                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.visible(currentProvider == provider),
                            )
                        }
                    },
                    selected = currentProvider == provider,
                )
            }
        }
    }
}

@Composable
private fun SettingsCloudSyncProviderSupportState(
    modifier: Modifier = Modifier,
    provider: CloudSyncProvider,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (provider.supportPull) {
            Text("支持拉取")
        } else {
            Text("不支持拉取", color = MaterialTheme.colorScheme.error)
        }

        if (provider.supportPush) {
            Text("支持推送")
        } else {
            Text("不支持推送", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCloudSyncProviderScreenPreview() {
    MyTvTheme {
        SettingsCloudSyncProviderScreen()
    }
}