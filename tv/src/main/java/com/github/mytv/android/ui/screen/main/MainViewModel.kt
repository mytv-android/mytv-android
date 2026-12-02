package com.github.mytv.android.ui.screen.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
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
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.filterByChannelKeys
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceType
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.network.HttpException
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.core.data.stores.AppStores
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.sync.CloudSync
import com.github.mytv.android.sync.CloudSyncData
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarType
import com.github.mytv.android.ui.screen.shouldRefreshEpgForRollover
import com.github.mytv.android.ui.utils.AppRefreshCoordinator
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FavoriteListOps
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.IptvChannelProcessor
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.widget.HomeWidgetUpdater
import java.util.Calendar
import com.github.mytv.android.R
import androidx.compose.ui.platform.LocalContext
class MainViewModel : ViewModel() {
    private val log = Logger.create("MainViewModel")
    var context: android.content.Context? = null
    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var _lastJob: Job? = null
    private var _epgJob: Job? = null
    private var _epgRolloverJob: Job? = null
    private var _autoRefreshJob: Job? = null
    private var lastEpgRefreshDate: String? = null

    private data class EpgLoadResult(
        val epgList: EpgList,
        val completed: Boolean,
    )

    private fun todayDateString(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(System.currentTimeMillis())

    /**
     * 检查当前进程是否需要在跨天且达到刷新阈值后同步 EPG。
     */
    fun checkEpgRollover() {
        val today = todayDateString()
        val threshold = Configs.epgRefreshTimeThreshold
        if (!shouldRefreshEpgForRollover(
                epgEnabled = Configs.epgEnable,
                uiReady = _uiState.value is MainUiState.Ready,
                refreshInProgress = _epgJob?.isActive == true,
                lastCompletedDate = lastEpgRefreshDate,
                currentDate = today,
                refreshThresholdHour = threshold,
                currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            )
        ) return

        _epgJob = viewModelScope.launch {
            refreshEpg()
            mergeEpgMetadata()
        }
    }

    /**
     * 启动 EPG 日切刷新循环；应用从待机恢复时由 Activity 额外调用 [checkEpgRollover]。
     */
    private fun startEpgRolloverJob() {
        _epgRolloverJob?.cancel()
        _epgRolloverJob = viewModelScope.launch {
            while (true) {
                checkEpgRollover()
                delay(30 * 60 * 1000)
            }
        }
    }

    /**
     * 启动订阅源自动刷新循环（source.autoRefresh 间隔，小时，0=关闭）：
     * 运行期间静默强制重新下载当前源并更新频道列表与节目单，不打断播放。
     */
    private fun startAutoRefreshJob(source: IptvSource) {
        _autoRefreshJob?.cancel()
        if (source.autoRefresh <= 0) return
        val intervalMs = source.autoRefresh * 3_600_000L
        _autoRefreshJob = viewModelScope.launch {
            while (true) {
                delay(intervalMs)
                // 源已切换或配置被修改时终止，由下一次 init 重新启动
                if (Configs.iptvSourceCurrent != source) return@launch
                log.i("自动刷新订阅源（${source.name}）")
                refreshChannel(source, cacheTime = 0, silent = true)
                _epgJob = viewModelScope.launch {
                    refreshEpg()
                    mergeEpgMetadata()
                }
            }
        }
    }

    var needRefresh: () -> Unit = {}

    init {
        viewModelScope.launch {
            pullCloudSyncData()
            AppRefreshCoordinator.requestInit(this@MainViewModel, AppRefreshCoordinator.Reason.SessionStart)
            _lastJob?.join()
            refreshOtherIptvSource()
        }
        // 分组隐藏/频道隐藏正则在设置（或网页面板、云同步）里改动后，
        // Ready 状态下就地重算过滤结果，不再依赖返回时的整包 reload。
        viewModelScope.launch {
            snapshotFlow { Configs.iptvChannelGroupHiddenList to Configs.iptvChannelHiddenList }
                .drop(1)
                .collect { applyChannelFiltersToCurrentState() }
        }
    }

    private suspend fun applyChannelFiltersToCurrentState() {
        val state = _uiState.value as? MainUiState.Ready ?: return
        val filteredChannelGroupList = IptvChannelProcessor.applyChannelFilters(state.channelGroupList)
        if (filteredChannelGroupList != state.filteredChannelGroupList) {
            _uiState.value = state.copy(filteredChannelGroupList = filteredChannelGroupList)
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
        _epgRolloverJob?.cancel()
        _autoRefreshJob?.cancel()
        _lastJob = viewModelScope.launch {
            ChannelAlias.refresh()
            refreshChannel(source)
            _epgJob = viewModelScope.launch {
                refreshEpg()
                mergeEpgMetadata()
            }
        }
        startEpgRolloverJob()
        startAutoRefreshJob(source)
    }

    fun clearCacheAndReload() {
        _lastJob?.cancel()
        _epgJob?.cancel()
        _epgRolloverJob?.cancel()
        _autoRefreshJob?.cancel()
        val source = Configs.iptvSourceCurrent
        _uiState.value = MainUiState.Loading(
            context?.getString(R.string.ui_iptv_source_loading) ?: ""
        )
        _lastJob = viewModelScope.launch {
            IptvSourceLoader.clearCache(source)
            ChannelAlias.refresh()
            refreshChannel(source)
            _epgJob = viewModelScope.launch {
                refreshEpg()
                mergeEpgMetadata()
            }
        }
        startEpgRolloverJob()
        startAutoRefreshJob(source)
    }

    fun init() {
        _lastJob?.cancel()
        _epgJob?.cancel()
        _epgRolloverJob?.cancel()
        _autoRefreshJob?.cancel()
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
        startEpgRolloverJob()
        startAutoRefreshJob(source)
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

    private suspend fun refreshChannel(
        source: IptvSource = Configs.iptvSourceCurrent,
        cacheTime: Long = Configs.iptvSourceCacheTime,
        silent: Boolean = false,
    ) {
        try {
            flow {
                emit(
                    IptvSourceLoader.loadChannelGroupList(source, cacheTime)
                )
            }
                .retryWhen { e, attempt ->
                    if (attempt >= Configs.networkRetryCount) return@retryWhen false
                    if (e !is HttpException) return@retryWhen false

                    if (!silent) {
                        _uiState.value =
                            MainUiState.Loading("${context?.getString(R.string.ui_iptv_source_loading)  ?: ""}(${attempt + 1}/${Configs.networkRetryCount})...")
                    }
                    delay(Configs.networkRetryInterval)
                    true
                }
                .map {
                    if (Configs.iptvSimilarChannelMerge && !silent) {
                        _uiState.value = MainUiState.Loading(
                            context?.getString(R.string.ui_iptv_channel_merge) ?: ""
                        )
                    }
                    IptvChannelProcessor.mergeSimilarChannels(it)
                }
                .map {
                    if (Configs.iptvHybridMode != Configs.IptvHybridMode.DISABLE && !silent) {
                        _uiState.value = MainUiState.Loading(
                            context?.getString(R.string.ui_iptv_channel_hybrid) ?: ""
                        )
                    }
                    IptvChannelProcessor.addHybridWebViewLines(it)
                }
                .map { groupList ->
                    _uiState.value = MainUiState.Ready(
                        channelGroupList = groupList,
                        filteredChannelGroupList = IptvChannelProcessor.applyChannelFilters(groupList),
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
                .map {
                    refreshChannelFusionList(source, it)
                    refreshChannelFavoriteList(source, it)
                }
                .collect()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.e("加载订阅源失败", e)
            if (!silent) _uiState.value = MainUiState.Error(e.message)
        }
    }

    private suspend fun refreshSingleEpg(
        epgSource: EpgSource,
        filteredChannels: Set<String>,
        cacheOnly: Boolean = false,
    ): EpgLoadResult =
        flow {
            val repository = EpgRepository(epgSource)
            val sourceEpgList = if (cacheOnly) {
                repository.getCachedEpgListOrNull() ?: EpgList()
            } else {
                repository.getEpgList(Configs.epgRefreshTimeThreshold < 0, filteredChannels)
            }
            // 门户内置 EPG 按门户频道 id 归档，缺少频道元数据时也能由 EpgList.match 兜底，
            // 因此不按当前频道键过滤
            val matchedEpgList = if (epgSource.type == EpgSourceType.STALKER) {
                sourceEpgList
            } else {
                sourceEpgList.filterByChannelKeys(filteredChannels)
            }
            emit(
                EpgLoadResult(
                    epgList = matchedEpgList,
                    completed = true,
                ),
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
                emit(EpgLoadResult(EpgList(), completed = false))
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
                val currentSource = Configs.iptvSourceCurrent
                // 源级自定义节目单优先；未配置时回落到源内容内嵌的 x-tvg-url / Stalker 门户内置 EPG
                currentSource.epg?.takeIf { url -> url.isNotBlank() }
                    ?.let { url ->
                        listOf(
                            EpgSource(
                                name = currentSource.name,
                                url = url,
                                httpProxy = currentSource.httpProxy,
                            )
                        )
                    }
                    ?: IptvSourceLoader.loadEpgSources(currentSource)
            } ?: Configs.epgSourceList

        var completed = false
        val mergedEpgList = if (Configs.epgSourceLoadAll) {
            val sourceEpgLists = mutableListOf<Pair<EpgSource, EpgList>>()
            epgSources.forEach { epgSourceItem ->
                val sourceResult = refreshSingleEpg(epgSourceItem, filteredChannels, cacheOnly)
                sourceEpgLists += epgSourceItem to sourceResult.epgList
                completed = completed || sourceResult.completed
            }
            EpgList.mergeWithSources(sourceEpgLists)
        } else {
            val epgSource = Configs.epgSourceFollowIptv
                .takeIf { it }
                ?.let { epgSources.firstOrNull() }
                ?: Configs.epgSourceCurrent
            val sourceResult = refreshSingleEpg(epgSource, filteredChannels, cacheOnly)
            completed = sourceResult.completed
            EpgList.mergeWithSources(listOf(epgSource to sourceResult.epgList))
        }
        if (!cacheOnly && completed) {
            lastEpgRefreshDate = todayDateString()
        }
        val epgList = mergedEpgList.epgList
        val currentState = _uiState.value
        if (currentState is MainUiState.Ready) {
            _uiState.value = currentState.copy(epgList = epgList)
            context?.let { HomeWidgetUpdater.onEpgRefreshed(it.applicationContext, epgList) }

            // Persist EPG indexes to Room asynchronously — do not block UI.
            if (AppStores.initialized) {
                val currentSource = Configs.iptvSourceCurrent
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        AppStores.roomLibraryStore.persistEpg(
                            mergedEpgList = mergedEpgList,
                            channelGroupList = currentState.channelGroupList,
                            iptvSource = currentSource,
                        )
                    }
                }
            }
        }
    }

    private suspend fun mergeEpgMetadata() {
        val state = _uiState.value as? MainUiState.Ready ?: return
        val channelGroupList = IptvChannelProcessor.mergeEpgMetadata(
            channelGroupList = state.channelGroupList,
            epgList = state.epgList,
        )
        if (channelGroupList !== state.channelGroupList) {
            _uiState.value = state.copy(
                channelGroupList = channelGroupList,
                epgList = state.epgList,
            )
        }
    }

    private suspend fun refreshOtherIptvSource() {
        val needRefreshNames = Configs.iptvChannelFavoriteList.map { it.iptvSourceName }.distinct()
            .filter { it != Configs.iptvSourceCurrent.name }
        // 融合频道按「名 + 地址」引用订阅源；引用到的非当前源也加载一次，用新目录对账
        val currentSource = Configs.iptvSourceCurrent
        val fusionSourceRefs = Configs.iptvChannelFusionList
            .flatMap { listOf(it.video, it.audio) }
            .mapTo(HashSet()) { it.iptvSourceName to it.iptvSourceUrl }
            .apply { remove(currentSource.name to currentSource.url) }

        (Configs.iptvSourceList)
            .filter { it.name in needRefreshNames || (it.name to it.url) in fusionSourceRefs }
            .filter { it.url.isNotBlank() || it.isAggregate }
            .forEach { iptvSource ->
                runCatching {
                    val channelGroupList =
                        IptvSourceLoader.loadChannelGroupList(iptvSource, Configs.iptvSourceCacheTime)

                    refreshChannelFusionList(iptvSource, channelGroupList)
                    if (iptvSource.name in needRefreshNames) {
                        refreshChannelFavoriteList(iptvSource, channelGroupList)
                    }
                }
            }
    }

    private suspend fun refreshChannelFusionList(
        iptvSource: IptvSource,
        channelGroupList: ChannelGroupList,
    ) = withContext(Dispatchers.Default) {
        // 每一路只在自己的订阅源（名 + 地址）里找，不按标准名找回；找不到记 missing。没有变化时不写 SP
        val fusionList = Configs.iptvChannelFusionList
        val refreshed = FusionListOps.refreshFromSource(
            fusionList, iptvSource.name, iptvSource.url, channelGroupList,
        )
        if (refreshed !== fusionList) {
            Configs.iptvChannelFusionList = refreshed
        }
    }

    private suspend fun refreshChannelFavoriteList(
        iptvSource: IptvSource,
        channelGroupList: ChannelGroupList,
    ) = withContext(Dispatchers.Default) {
        // 分组改名/换组时退到全源按台名、标准名找；找不到记 missing。没有变化时不写 SP
        val favoriteList = Configs.iptvChannelFavoriteList
        val refreshed = FavoriteListOps.refreshFromSource(favoriteList, iptvSource.name, channelGroupList)
        if (refreshed !== favoriteList) {
            Configs.iptvChannelFavoriteList = refreshed
        }
        needRefresh()
    }

    override fun onCleared() {
        context = null
        if (instance === this) {
            instance = null
            AppRefreshCoordinator.resetSessionState()
        }
        super.onCleared()
    }

    companion object {
        var instance: MainViewModel? = null
    }
}

@androidx.compose.runtime.Immutable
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