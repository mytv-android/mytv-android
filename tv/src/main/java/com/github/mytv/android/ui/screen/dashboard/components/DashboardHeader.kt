package com.github.mytv.android.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.android.ui.screen.main.mainVM
import com.github.mytv.android.ui.screen.dashboard.DashboardScreeIptvSource

@Composable
fun DashboardHeader(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    toSettingsIptvSourceScreen: () -> Unit = {},
){
    val viewModel = mainVM
    Row(
        modifier = modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DashboardScreeIptvSource(
            currentIptvSourceProvider = currentIptvSourceProvider,
            toSettingsIptvSourceScreen = toSettingsIptvSourceScreen,
            clearCurrentIptvSourceCache = { viewModel.clearCacheAndReload() },
        )

        DashboardTime(modifier = Modifier.height(44.dp))
    }
}
