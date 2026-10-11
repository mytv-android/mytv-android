package com.github.mytv.android.ui.screensold.iptvsource


import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

import androidx.compose.material3.Text

import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler

import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList

import com.github.mytv.android.ui.screensold.iptvsource.components.IptvSourceItemList
import com.github.mytv.android.ui.screensold.components.OverlayButton
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvSourceRefreshViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.HazeState

@Composable
fun IptvSourceScreen(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () ->IptvSource = { IptvSource() },
    iptvSourceListProvider: () ->IptvSourceList = { IptvSourceList() },
    onIptvSourceChanged: (IptvSource) -> Unit = {},
    refresh: () -> Unit = {},
    hazeState: HazeState? = null,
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
        contentWidth = DrawerDefaults.WideContentWidth,
        hazeState = hazeState,
        header = {
            // “刷新”放在标题行右侧，文字按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_channel_view_source),
                    modifier = Modifier.weight(1f),
                )
                OverlayButton(
                    accentContent = true,
                    onSelect = {
                        refreshViewModel.refreshAll(iptvSourceList, settingsViewModel) {
                            refresh()
                        }
                    },
                ) {
                    Text(stringResource(R.string.ui_channel_view_refresh))
                }
            }
        },
    ) {
        IptvSourceItemList(
            modifier = Modifier.fillMaxWidth(),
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
