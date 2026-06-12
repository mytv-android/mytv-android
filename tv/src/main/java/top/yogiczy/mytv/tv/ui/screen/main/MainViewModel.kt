package top.yogiczy.mytv.tv.ui.screen.main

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
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.stores.AppStores
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.ChannelUtil
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.sync.CloudSync
import top.yogiczy.mytv.tv.sync.CloudSyncData
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.utils.AppRefreshCoordinator
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.util.Calendar
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.platform.LocalContext
class MainViewModel : ViewModel() {
    private val log = Logger.create("MainViewModel")
    var context: android.content.Context? = null
    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var _lastJob: Job? = null
    private var _epgJob: Job? = null

    var needRefresh: () -> Unit = {}

    init {
        viewModelScope.launch {
            pullCloudSyncData()
            AppRefreshCoordinator.requestInit(this@MainViewModel, AppRefreshCoordinator.Reason.SessionStart)
            _lastJob?.join()
            refreshOtherIptvSource()
        }
    }

    /**
     * Internal init called by [AppRefreshCoordinator] for session-start deduplication.
     * Does not cancel existing jobs — the coordinator decides whether to run it.
     */
    internal fun initInternal() {
        val source = Configs.iptvSourceCurrent
        _uiState.value = MainUiState.Loading(
            context?.getString(R.string.ui_iptv_source_loading) ?: ""
        )
        _lastJob = viewModelScope.launch {
            ChannelAlias.refresh()
            refreshChannel(source)
            _epgJob = viewModelScope.launch {
                refreshEpg()
                mergeEpgMetadata()
            }
        }
    }

    fun clearCacheAndReload() {
        _lastJob?.cancel()
        _epgJob?.cancel()
        val source = Configs.iptvSourceCurrent
        _uiState.value = MainUiState.Loading(
            context?.getString(R.string.ui_iptv_source_loading) ?: ""
        )
        _lastJob = viewModelScope.launch {
            IptvRepository(source).clearCache()
            ChannelAlias.refresh()
            refreshChannel(source)
            _epgJob = viewModelScope.launch {
                refreshEpg()
                mergeEpgMetadata()
            }
        }
    }

    fun init() {
        _lastJob?.cancel()
        _epgJob?.cancel()
        val source = Configs.iptvSourceCurrent
        _uiState.value = MainUiState.Loading(
            context?.getString(R.string.ui_iptv_source_loading) ?: ""
        )
        _lastJob = viewModelScope.launch {
            ChannelAlias.refresh()
            refreshChannel(source)
            // refreshChannel 完成后 _uiState 已是 Ready，主界面可立即使用。
            // EPG 网络+解析较慢（XML 可达几十MB），后台异步加载、完成后增量合并到 _uiState，不阻塞主链路与 refreshOtherIptvSource。
            // 用 viewModelScope（而非 launch 当前协程）启动，避免成为 _lastJob 的子协程，让 _lastJob.join() 不必等 EPG。
            _epgJob = viewModelScope.launch {
                refreshEpg()
                mergeEpgMetadata()
            }
        }
    }

    private suspend fun pullCloudSyncData() {
        if (!Configs.cloudSyncAutoPull) return
        _uiState.value = MainUiState.Loading(
            context?.getString(R.string.ui_cloud_sync_pull) ?: "拉取云端数据"
        )
        runCatching {
            val syncData = CloudSync.pull()

            if (syncData != CloudSyncData.EMPTY) {
                syncData.apply()
                needRefresh()
            }
        }
    }

    private suspend fun refreshChannel(source: IptvSource = Configs.iptvSourceCurrent) {
        try {
            flow {
                emit(
                    IptvRepository(source)
                        .getChannelGroupList(Configs.iptvSourceCacheTime)
                )
            }
                .retryWhen { e, attempt ->
                    if (attempt >= Configs.networkRetryCount) return@retryWhen false
                    if (e !is HttpException) return@retryWhen false

                    _uiState.value =
                        MainUiState.Loading("${context?.getString(R.string.ui_iptv_source_loading)  ?: ""}(${attempt + 1}/${Configs.networkRetryCount})...")
                    delay(Configs.networkRetryInterval)
                    true
                }
                .map { mergeSimilarChannel(it) }
                .map { hybridChannel(it) }
                .map { groupList ->
                    _uiState.value = MainUiState.Ready(
                        channelGroupList = groupList,
                        filteredChannelGroupList = withContext(Dispatchers.Default) {
                            ChannelGroupList(groupList.filter { it.name !in Configs.iptvChannelGroupHiddenList }.map { group ->
                                group.copy(
                                    channelList = ChannelList(group.channelList.filter { channel ->
                                        Configs.iptvChannelHiddenList.none { regex ->
                                            regex.toRegex().matches(channel.name)
                                        }
                                    })
                                )
                            }.filter { it.channelList.isNotEmpty() })
                                .withMetadata()
                        }
                    )
                    groupList
                }
                .onEach { groupList ->
                    // Persist channel indexes to Room asynchronously — do not block UI.
                    if (AppStores.initialized) {
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching {
                                AppStores.roomLibraryStore.persistChannels(source, groupList)
                            }
                        }
                    }
                }
                .map { refreshChannelFavoriteList(source, it) }
                .collect()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.e("加载订阅源失败", e)
            _uiState.value = MainUiState.Error(e.message)
        }
    }

    private suspend fun mergeSimilarChannel(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            if (!Configs.iptvSimilarChannelMerge) return@withContext channelGroupList
            _uiState.value = MainUiState.Loading(context?.getString(R.string.ui_iptv_channel_merge) ?: "")

            return@withContext ChannelGroupList(channelGroupList.map { group ->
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
            if (Configs.iptvHybridMode != Configs.IptvHybridMode.DISABLE) {
                _uiState.value = MainUiState.Loading(context?.getString(R.string.ui_iptv_channel_hybrid) ?: "")
            }

            return@withContext when (Configs.iptvHybridMode) {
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

    private suspend fun refreshSingleEpg(
        epgSource: EpgSource,
        filteredChannels: Set<String>,
        cacheOnly: Boolean = false,
    ): EpgList =
        flow {
            val repository = EpgRepository(epgSource)
            val sourceEpgList = if (cacheOnly) {
                repository.getCachedEpgListOrNull() ?: EpgList()
            } else {
                repository.getEpgList(Configs.epgRefreshTimeThreshold < 0)
            }
            emit(
                EpgList(
                    sourceEpgList.filter { epg ->
                        epg.id in filteredChannels || epg.channelList.any { it in filteredChannels }
                    }
                )
            )
        }.retryWhen { e, attempt ->
            if (cacheOnly) return@retryWhen false
            if (attempt >= Configs.networkRetryCount) return@retryWhen false
            if (e !is HttpException) return@retryWhen false
            delay(Configs.networkRetryInterval)
            true
        }
            .catch {
                if (it is kotlinx.coroutines.CancellationException) throw it
                emit(EpgList())
                if (!cacheOnly) {
                    Snackbar.show(
                        context?.getString(R.string.ui_iptv_channel_epg_failed) ?: "",
                        type = SnackbarType.ERROR
                    )
                }
            }
            .first()

    private suspend fun refreshEpg() {
        if (!Configs.epgEnable) return

        val state = _uiState.value
        if (state !is MainUiState.Ready) return

        val refreshThreshold = Configs.epgRefreshTimeThreshold
        val cacheOnly = refreshThreshold >= 0 &&
            Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < refreshThreshold
        if (cacheOnly) {
            val threshold = refreshThreshold.toString().padStart(2, '0') + ":00"
            log.i("当前时间未到${threshold}，不刷新节目单，仅读取缓存")
        }

        EpgList.clearCache()
        val channelGroupList = state.channelGroupList
        val filteredChannels =
            (channelGroupList.channelList + Configs.iptvChannelFavoriteList.map { it.channel })
                .asSequence()
                .flatMap { channel ->
                    sequenceOf<String?>(channel.epgID, channel.epgName, channel.name, channel.standardName).asSequence()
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
                    EpgSource(
                        name = Configs.iptvSourceCurrent.name,
                        url = epgUrl,
                    )
                }
            } ?: Configs.epgSourceList

        val epgList = if (Configs.epgSourceLoadAll) {
            var mergedEpgList = EpgList()
            epgSources.forEach { epgSourceItem ->
                mergedEpgList = EpgList.merge(mergedEpgList, refreshSingleEpg(epgSourceItem, filteredChannels, cacheOnly))
            }
            mergedEpgList
        } else {
            val epgSource = Configs.epgSourceFollowIptv
                .takeIf { it }
                ?.let { epgSources.firstOrNull() }
                ?: Configs.epgSourceCurrent
            refreshSingleEpg(epgSource, filteredChannels, cacheOnly)
        }
        val currentState = _uiState.value
        if (currentState is MainUiState.Ready) {
            _uiState.value = currentState.copy(epgList = epgList)

            // Persist EPG indexes to Room asynchronously — do not block UI.
            if (AppStores.initialized) {
                val currentSource = Configs.iptvSourceCurrent
                val currentEpgSource = if (Configs.epgSourceFollowIptv) {
                    epgSources.firstOrNull() ?: Configs.epgSourceCurrent
                } else {
                    Configs.epgSourceCurrent
                }
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        AppStores.roomLibraryStore.persistEpg(
                            epgSource = currentEpgSource,
                            epgList = epgList,
                            channelGroupList = currentState.channelGroupList,
                            iptvSource = currentSource,
                        )
                    }
                }
            }
        }
    }

    private suspend fun mergeEpgMetadata() = withContext(Dispatchers.Default) {
        if (_uiState.value is MainUiState.Ready) {
            val channelGroupList = (_uiState.value as MainUiState.Ready).channelGroupList
            val epgList = (_uiState.value as MainUiState.Ready).epgList

            if (epgList.all { epg -> epg.logo == null }) return@withContext

            _uiState.value = (_uiState.value as MainUiState.Ready).copy(
                channelGroupList = ChannelGroupList(channelGroupList.map { group ->
                    group.copy(channelList = ChannelList(group.channelList.map { channel ->
                        channel.copy(
                            logo = epgList.match(channel, Configs.epgSourceFollowIptv)?.logo ?: channel.logo
                        )
                    }))
                }),
                epgList = epgList,
            )
        }
    }

    private suspend fun refreshOtherIptvSource() {
        val needRefreshNames = Configs.iptvChannelFavoriteList.map { it.iptvSourceName }.distinct()
            .filter { it != Configs.iptvSourceCurrent.name }

        (Configs.iptvSourceList)
            .filter { it.name in needRefreshNames }
            .filter { it.url.isNotBlank() }
            .forEach { iptvSource ->
                runCatching {
                    val channelGroupList =
                        IptvRepository(iptvSource).getChannelGroupList(Configs.iptvSourceCacheTime)

                    refreshChannelFavoriteList(iptvSource, channelGroupList)
                }
            }
    }

    private suspend fun refreshChannelFavoriteList(
        iptvSource: IptvSource,
        channelGroupList: ChannelGroupList,
    ) = withContext(Dispatchers.Default) {
        Configs.iptvChannelFavoriteList =
            ChannelFavoriteList(Configs.iptvChannelFavoriteList.map { channelFavorite ->
                if (iptvSource.name != channelFavorite.iptvSourceName) return@map channelFavorite

                val newChannel = channelGroupList
                    .firstOrNull { group -> group.name == channelFavorite.groupName }?.channelList
                    ?.firstOrNull { channel -> channel.name == channelFavorite.channel.name }

                channelFavorite.copy(channel = newChannel ?: channelFavorite.channel)
            })
        needRefresh()
    }

    override fun onCleared() {
        context = null
        if (instance === this) instance = null
        super.onCleared()
    }

    companion object {
        var instance: MainViewModel? = null
    }
}

sealed interface MainUiState {
    data class Loading(val message: String? = null) : MainUiState
    data class Error(val message: String? = null) : MainUiState
    data class Ready(
        val channelGroupList: ChannelGroupList = ChannelGroupList(),
        val filteredChannelGroupList: ChannelGroupList = ChannelGroupList(),
        val epgList: EpgList = EpgList(),
    ) : MainUiState
}

val mainVM: MainViewModel
    @Composable get() = MainViewModel.instance ?: viewModel<MainViewModel>().also {
        MainViewModel.instance = it
        it.context = LocalContext.current.applicationContext
    }