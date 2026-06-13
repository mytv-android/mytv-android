package top.yogiczy.mytv.tv.ui.screen.player

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.File

class PlayerViewModel : ViewModel() {
    private val log = Logger.create("PlayerViewModel")

    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _filteredChannelGroupList = MutableStateFlow(ChannelGroupList())
    val filteredChannelGroupList: StateFlow<ChannelGroupList> = _filteredChannelGroupList.asStateFlow()

    fun setInitialChannelGroupList(channelGroupList: ChannelGroupList) {
        _uiState.value = MainUiState.Ready(
            channelGroupList = channelGroupList,
            filteredChannelGroupList = channelGroupList,
            epgList = EpgList(),
        )
        _filteredChannelGroupList.value = channelGroupList
    }

    fun loadFullCachedChannelGroupList(source: IptvSource) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
                if (!jsonFile.exists() || jsonFile.length() == 0L) return@launch

                val json = jsonFile.readText()
                val groupList = Globals.json.decodeFromString<ChannelGroupList>(json)
                val filteredGroupList = applyChannelFilters(groupList)

                _uiState.value = MainUiState.Ready(
                    channelGroupList = filteredGroupList,
                    filteredChannelGroupList = filteredGroupList,
                    epgList = EpgList(),
                )
                _filteredChannelGroupList.value = filteredGroupList
                log.i("从缓存加载了${filteredGroupList.channelList.size}个频道")
            } catch (e: Exception) {
                log.w("读取缓存频道列表失败，保留SP频道列表", e)
            }
        }
    }

    private fun applyChannelFilters(groupList: ChannelGroupList): ChannelGroupList {
        return ChannelGroupList(
            groupList.filter { it.name !in Configs.iptvChannelGroupHiddenList }.map { group ->
                group.copy(
                    channelList = ChannelList(group.channelList.filter { channel ->
                        Configs.iptvChannelHiddenList.none { regex ->
                            regex.toRegex().matches(channel.name)
                        }
                    })
                )
            }.filter { it.channelList.isNotEmpty() }
        ).withMetadata()
    }

    override fun onCleared() {
        if (instance === this) instance = null
        super.onCleared()
    }

    companion object {
        var instance: PlayerViewModel? = null
    }
}

val playerVM: PlayerViewModel
    @Composable get() = PlayerViewModel.instance ?: viewModel<PlayerViewModel>().also {
        PlayerViewModel.instance = it
    }
