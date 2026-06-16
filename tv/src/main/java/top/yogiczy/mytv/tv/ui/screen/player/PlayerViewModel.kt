package top.yogiczy.mytv.tv.ui.screen.player

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.ChannelUtil
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.File
import java.util.Calendar

class PlayerViewModel : ViewModel() {
    private val log = Logger.create("PlayerViewModel")

    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _filteredChannelGroupList = MutableStateFlow(ChannelGroupList())
    val filteredChannelGroupList: StateFlow<ChannelGroupList> = _filteredChannelGroupList.asStateFlow()

    private var _refreshJob: Job? = null
    private var _epgJob: Job? = null

    fun setInitialChannelGroupList(channelGroupList: ChannelGroupList) {
        _uiState.value = MainUiState.Ready(
            channelGroupList = channelGroupList,
            filteredChannelGroupList = channelGroupList,
            epgList = EpgList(),
        )
        _filteredChannelGroupList.value = channelGroupList
    }

    fun refreshChannel(source: IptvSource) {
        _refreshJob?.cancel()
        _epgJob?.cancel()
        _refreshJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = MainUiState.Loading()
            try {
                ChannelAlias.refresh()
                val groupList = flow {
                    emit(IptvRepository(source).getChannelGroupList(Configs.iptvSourceCacheTime))
                }
                    .retryWhen { e, attempt ->
                        if (attempt >= Configs.networkRetryCount) return@retryWhen false
                        if (e !is HttpException) return@retryWhen false
                        _uiState.value = MainUiState.Loading("(${attempt + 1}/${Configs.networkRetryCount})...")
                        delay(Configs.networkRetryInterval)
                        true
                    }
                    .map { mergeSimilarChannel(it) }
                    .map { hybridChannel(it) }
                    .map { applyChannelFilters(it) }
                    .first()

                _uiState.value = MainUiState.Ready(
                    channelGroupList = groupList,
                    filteredChannelGroupList = groupList,
                    epgList = EpgList(),
                )
                _filteredChannelGroupList.value = groupList
                log.i("切换源成功，加载了${groupList.channelList.size}个频道")
                refreshEpg()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                log.e("切换源失败，尝试从缓存加载", e)
                loadFullCachedChannelGroupList(source)
                Snackbar.show("切换源失败，已从缓存加载", type = SnackbarType.ERROR)
            }
        }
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
                refreshEpg()
            } catch (e: Exception) {
                log.w("读取缓存频道列表失败，保留SP频道列表", e)
            }
        }
    }

    private fun refreshEpg() {
        _epgJob?.cancel()
        _epgJob = viewModelScope.launch(Dispatchers.IO) {
            if (!Configs.epgEnable) return@launch
            val state = _uiState.value
            if (state !is MainUiState.Ready) return@launch

            val refreshThreshold = Configs.epgRefreshTimeThreshold
            val cacheOnly = refreshThreshold >= 0 &&
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < refreshThreshold

            EpgList.clearCache()
            val channelGroupList = state.channelGroupList
            val filteredChannels =
                channelGroupList.channelList.asSequence()
                    .flatMap { channel ->
                        sequenceOf(channel.epgID, channel.epgName, channel.name, channel.standardName)
                            .asSequence()
                    }
                    .filterNotNull()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()

            val epgSources = Configs.epgSourceFollowIptv
                .takeIf { it }
                ?.let {
                    val iptvRepository = IptvRepository(Configs.iptvSourceCurrent)
                    iptvRepository.getEpgUrls().map { epgUrl ->
                        EpgSource(name = Configs.iptvSourceCurrent.name, url = epgUrl)
                    }
                } ?: Configs.epgSourceList

            val epgList = if (Configs.epgSourceLoadAll) {
                var mergedEpgList = EpgList()
                epgSources.forEach { epgSourceItem ->
                    mergedEpgList = EpgList.merge(
                        mergedEpgList,
                        loadSingleEpg(epgSourceItem, filteredChannels, cacheOnly)
                    )
                }
                mergedEpgList
            } else {
                val epgSource = Configs.epgSourceFollowIptv
                    .takeIf { it }
                    ?.let { epgSources.firstOrNull() }
                    ?: Configs.epgSourceCurrent
                loadSingleEpg(epgSource, filteredChannels, cacheOnly)
            }

            val currentState = _uiState.value
            if (currentState is MainUiState.Ready) {
                _uiState.value = currentState.copy(epgList = epgList)
                log.i("加载节目单：${epgList.size}个频道")
            }
        }
    }

    private suspend fun loadSingleEpg(
        epgSource: EpgSource,
        filteredChannels: Set<String>,
        cacheOnly: Boolean,
    ): EpgList {
        return try {
            val repository = EpgRepository(epgSource)
            val sourceEpgList = if (cacheOnly) {
                repository.getCachedEpgListOrNull() ?: EpgList()
            } else {
                repository.getEpgList(Configs.epgRefreshTimeThreshold < 0)
            }
            EpgList(sourceEpgList.filter { epg ->
                epg.id in filteredChannels || epg.channelList.any { it in filteredChannels }
            })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("加载节目单（${epgSource.name}）失败", e)
            EpgList()
        }
    }

    private suspend fun mergeSimilarChannel(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            if (!Configs.iptvSimilarChannelMerge) return@withContext channelGroupList

            ChannelGroupList(channelGroupList.map { group ->
                group.copy(
                    channelList = ChannelList(group.channelList
                        .groupBy { channel -> channel.standardName }
                        .map { (standardName, similarChannels) ->
                            if (similarChannels.size == 1) {
                                similarChannels.first()
                            } else {
                                val firstChannel = similarChannels.first()
                                val mergedLineList = similarChannels
                                    .asSequence()
                                    .flatMap { channel ->
                                        channel.lineList.asSequence().map { line ->
                                            line.copy(name = channel.name)
                                        }
                                    }
                                    .distinctBy { it.url }
                                    .toList()

                                firstChannel.copy(
                                    name = standardName,
                                    lineList = ChannelLineList(mergedLineList)
                                )
                            }
                        }
                    )
                )
            })
        }

    private suspend fun hybridChannel(channelGroupList: ChannelGroupList) =
        withContext(Dispatchers.Default) {
            when (Configs.iptvHybridMode) {
                Configs.IptvHybridMode.DISABLE -> channelGroupList
                Configs.IptvHybridMode.IPTV_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            channel.copy(
                                lineList = ChannelLineList(
                                    channel.lineList + ChannelUtil.getHybridWebViewLines(channel.standardName)
                                )
                            )
                        }))
                    })
                }
                Configs.IptvHybridMode.HYBRID_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            channel.copy(
                                lineList = ChannelLineList(
                                    ChannelUtil.getHybridWebViewLines(channel.standardName) + channel.lineList
                                )
                            )
                        }))
                    })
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
