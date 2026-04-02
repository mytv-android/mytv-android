package top.yogiczy.mytv.tv.ui.screensold.iptvsource


import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.material3.Text

import top.yogiczy.mytv.tv.ui.material.Drawer
import top.yogiczy.mytv.tv.ui.material.DrawerPosition
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.ui.screen.components.AppScaffoldHeaderBtn

import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository

import top.yogiczy.mytv.tv.ui.screensold.iptvsource.components.IptvSourceItemList
import top.yogiczy.mytv.tv.ui.screensold.components.rememberScreenAutoCloseState
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.IptvSourceDetail
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.LocalIptvSourceDetails
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource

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
    val iptvSourceDetails = LocalIptvSourceDetails
    val coroutineScope = rememberCoroutineScope()
    val settingsViewModel = settingsVM

    LaunchedEffect(iptvSourceList) {
        withContext(Dispatchers.IO) {
            iptvSourceList.forEach { iptvSource ->
                if (iptvSourceDetails[iptvSource.hashCode()] == null) {
                    val (cacheSize, lastModified) = settingsViewModel.getIptvFileCacheInfo(iptvSource)
                    if (cacheSize > 0) {
                        try {
                            val jsonFile = java.io.File(top.yogiczy.mytv.core.data.utils.Globals.cacheDir, iptvSource.cacheFileName("json"))
                            if (jsonFile.exists()) {
                                val json = jsonFile.readText()
                                val groupList = top.yogiczy.mytv.core.data.utils.Globals.json.decodeFromString<top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList>(json)
                                iptvSourceDetails[iptvSource.hashCode()] = IptvSourceDetail.Ready(
                                    channelGroupCount = groupList.size,
                                    channelCount = groupList.channelListUnique.size,
                                    lineCount = groupList.sumOf { it.channelList.sumOf { c -> c.lineList.size } },
                                    cacheSize = cacheSize,
                                    lastUpdate = lastModified,
                                )
                            }
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
                }
            }
        }
    }

    suspend fun refreshAll() {
        if (iptvSourceDetails.values.any { it == IptvSourceDetail.Loading }) return
        refresh()
        iptvSourceDetails.clear()
        iptvSourceList.forEach { source ->
            iptvSourceDetails[source.hashCode()] = IptvSourceDetail.Loading
        }

        iptvSourceList.forEach { iptvSource ->
            try {
                val channelGroupList = IptvRepository(iptvSource).getChannelGroupList(0)
                val (cacheSize, lastModified) = settingsViewModel.getIptvFileCacheInfo(iptvSource)
                iptvSourceDetails[iptvSource.hashCode()] = IptvSourceDetail.Ready(
                    channelGroupCount = channelGroupList.size,
                    channelCount = channelGroupList.channelListUnique.size,
                    lineCount = channelGroupList.channelList.sumOf { it.lineList.size },
                    cacheSize = cacheSize,
                    lastUpdate = lastModified,
                )
            } catch (_: Exception) {
                iptvSourceDetails[iptvSource.hashCode()] = IptvSourceDetail.Error
            }
        }
    }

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
                        coroutineScope.launch {
                            refreshAll()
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
            iptvSourceDetailsProvider = { iptvSourceDetails },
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