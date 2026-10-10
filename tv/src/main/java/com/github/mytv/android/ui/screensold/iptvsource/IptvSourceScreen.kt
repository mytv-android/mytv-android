package com.github.mytv.android.ui.screensold.iptvsource


import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

import androidx.compose.material3.Text

import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn

import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList

import com.github.mytv.android.ui.screensold.iptvsource.components.IptvSourceItemList
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvSourceRefreshViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun IptvSourceScreen(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () ->IptvSource = { IptvSource() },
    iptvSourceListProvider: () ->IptvSourceList = { IptvSourceList() },
    onIptvSourceChanged: (IptvSource) -> Unit = {},
    refresh: () -> Unit = {},
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)
    val iptvSourceList = IptvSourceList(iptvSourceListProvider())
    val settingsViewModel = settingsVM
    val refreshViewModel: SettingsIptvSourceRefreshViewModel =
        SettingsIptvSourceRefreshViewModel.instance ?: viewModel<SettingsIptvSourceRefreshViewModel>().also {
            SettingsIptvSourceRefreshViewModel.instance = it
        }

    refreshViewModel.loadCachedDetails(iptvSourceList, settingsViewModel)

    Drawer(
        modifier = modifier.backHandler { onClose() },
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        header = {
            Row(
                modifier = Modifier.width(200.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.ui_channel_view_source),
                )
                AppScaffoldHeaderBtn(
                    title = stringResource(R.string.ui_channel_view_refresh),
                    imageVector = Filled.Refresh,
                    onSelect = {
                        refreshViewModel.refreshAll(iptvSourceList, settingsViewModel) {
                            refresh()
                        }
                    }
                )
            }
        },
    ) {
        IptvSourceItemList(
            modifier = Modifier.width(268.dp),
            iptvSourceListProvider = iptvSourceListProvider,
            currentIptvSourceProvider = currentIptvSourceProvider,
            iptvSourceDetailsProvider = { refreshViewModel.iptvSourceDetails },
            onSelected = onIptvSourceChanged,
            onUserAction = { screenAutoCloseState.active() },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun IptvSourceScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            IptvSourceScreen(
                currentIptvSourceProvider = { IptvSource.EXAMPLE },
                iptvSourceListProvider = { IptvSourceList.EXAMPLE },
            )
        }
    }
}
