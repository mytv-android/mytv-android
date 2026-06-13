package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import java.io.File

class SettingsIptvSourceRefreshViewModel : ViewModel() {
    val iptvSourceDetails = mutableStateMapOf<Int, IptvSourceDetail>()
    private var refreshJob: Job? = null
    private var cacheLoaded = false

    fun loadCachedDetails(iptvSourceList: IptvSourceList, settingsViewModel: SettingsViewModel) {
        if (cacheLoaded) return
        cacheLoaded = true
        viewModelScope.launch(Dispatchers.IO) {
            iptvSourceList.forEach { iptvSource ->
                if (iptvSourceDetails[iptvSource.hashCode()] != null) return@forEach
                val (cacheSize, lastModified) = settingsViewModel.getIptvFileCacheInfo(iptvSource)
                if (cacheSize > 0) {
                    try {
                        val jsonFile = File(Globals.cacheDir, iptvSource.cacheFileName("json"))
                        if (jsonFile.exists()) {
                            val json = jsonFile.readText()
                            val groupList = Globals.json.decodeFromString<ChannelGroupList>(json)
                            iptvSourceDetails[iptvSource.hashCode()] = IptvSourceDetail.Ready(
                                channelGroupCount = groupList.size,
                                channelCount = groupList.channelListUnique.size,
                                lineCount = groupList.sumOf { it.channelList.sumOf { c -> c.lineList.size } },
                                cacheSize = cacheSize,
                                lastUpdate = lastModified,
                            )
                        }
                    } catch (_: Exception) {
                        // ignore
                    }
                }
            }
        }
    }

    fun refreshAll(
        iptvSourceList: IptvSourceList,
        settingsViewModel: SettingsViewModel,
        refresh: () -> Unit,
    ) {
        if (iptvSourceDetails.values.any { it == IptvSourceDetail.Loading }) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            withContext(Dispatchers.IO) { refresh() }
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
    }

    override fun onCleared() {
        refreshJob?.cancel()
        if (instance === this) instance = null
        super.onCleared()
    }

    companion object {
        var instance: SettingsIptvSourceRefreshViewModel? = null
    }
}
