package com.github.mytv.android.ui.screen.player

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.filterByChannelKeys
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceType
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.network.HttpException
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarType
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.shouldRefreshEpgForRollover
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.IptvChannelProcessor
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.utils.IptvSourcePreview
import java.util.Calendar
import java.util.Objects

class PlayerViewModel : ViewModel() {
    private val log = Logger.create("PlayerViewModel")

    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _filteredChannelGroupList = MutableStateFlow(ChannelGroupList())
    val filteredChannelGroupList: StateFlow<ChannelGroupList> = _filteredChannelGroupList.asStateFlow()

    private val _channelCatalogReady = MutableStateFlow(false)
    val channelCatalogReady: StateFlow<Boolean> = _channelCatalogReady.asStateFlow()

    private var _refreshJob: Job? = null
    private var _epgJob: Job? = null
    private var _epgRolloverJob: Job? = null
    private var lastEpgRefreshDate: String? = null

    private data class EpgLoadResult(
        val epgList: EpgList,
        val completed: Boolean,
    )

    private fun todayDateString(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(System.currentTimeMillis())

    /**
     * 检查播放器进程是否需要在跨天且达到刷新阈值后同步 EPG。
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

        refreshEpg()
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

    // 影响频道列表展示的设置签名；与 publishChannelGroupList 同步，用于在设置跨进程变更后判断是否需要重新处理缓存
    private var lastDisplaySettingsSig: Int? = null

    // 播放器当前频道目录对应的订阅源；设置页（主进程）切换当前源后据此在返回播放器时识别并重载
    private var lastLoadedSource: IptvSource? = null

    private fun displaySettingsSig(): Int = Objects.hash(
        Configs.iptvHybridMode,
        Configs.iptvSimilarChannelMerge,
        Configs.iptvChannelGroupHiddenList,
        Configs.iptvChannelHiddenList,
    )

    /**
     * 从设置页回到播放器时对账跨进程变更：当前订阅源被切换时整目录重载（网络拉取、
     * 失败回退缓存，与经典选台内置切源一致）；仅展示设置（如相似频道合并、隐藏列表）
     * 变化时从缓存重读并按最新设置重新处理频道列表。均无变化时空操作。
     */
    fun applyDisplaySettingsIfChanged(source: IptvSource) {
        val sourceChanged = source != lastLoadedSource
        val sig = displaySettingsSig()
        val settingsChanged = sig != lastDisplaySettingsSig
        if (!sourceChanged && !settingsChanged) return
        lastLoadedSource = source
        lastDisplaySettingsSig = sig
        if (sourceChanged) {
            refreshChannel(source)
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                loadFullCachedChannelGroupListInternal(source)
            }
        }
    }

    fun initializeChannelGroupList(
        initialChannelGroupList: ChannelGroupList,
        source: IptvSource,
    ) {
        lastLoadedSource = source
        _refreshJob?.cancel()
        _epgJob?.cancel()
        _epgRolloverJob?.cancel()
        _refreshJob = viewModelScope.launch(Dispatchers.IO) {
            val processedInitialGroupList = IptvChannelProcessor.processForDisplay(initialChannelGroupList)
            publishChannelGroupList(processedInitialGroupList, catalogReady = false)

            if (!loadFullCachedChannelGroupListInternal(source)) {
                // 无缓存时不能把 SP 小列表（最近播放/历史/收藏）标记为完整频道目录：
                // 语音换台会拿它匹配频道，命中即换到别的源、不命中即误报"未找到频道"。
                // 改为真正拉取当前源，目录就绪后再消费语音关键词。
                _uiState.value = MainUiState.Loading()
                loadSourceInternal(source)
            }
        }
        startEpgRolloverJob()
    }

    fun setInitialChannelGroupList(channelGroupList: ChannelGroupList) {
        viewModelScope.launch(Dispatchers.IO) {
            publishChannelGroupList(
                IptvChannelProcessor.processForDisplay(channelGroupList),
                catalogReady = false,
            )
        }
    }

    fun refreshChannel(source: IptvSource, preview: IptvSourcePreview? = null) {
        lastLoadedSource = source
        _refreshJob?.cancel()
        _epgJob?.cancel()
        _epgRolloverJob?.cancel()
        _refreshJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = MainUiState.Loading()
            _channelCatalogReady.value = false
            loadSourceInternal(source, preview)
        }
        startEpgRolloverJob()
    }

    /** 拉取订阅源频道列表：成功发布完整目录(catalogReady=true)，失败回退缓存并提示。 */
    private suspend fun loadSourceInternal(source: IptvSource, preview: IptvSourcePreview? = null) {
        try {
            ChannelAlias.refresh()
            val groupList = flow {
                emit(IptvSourceLoader.loadForCommit(source, Configs.iptvSourceCacheTime, preview))
            }
                .retryWhen { e, attempt ->
                    if (attempt >= Configs.networkRetryCount) return@retryWhen false
                    if (e !is HttpException) return@retryWhen false
                    _uiState.value = MainUiState.Loading("(${attempt + 1}/${Configs.networkRetryCount})...")
                    delay(Configs.networkRetryInterval)
                    true
                }
                .map { IptvChannelProcessor.processForDisplay(it) }
                .first()

            currentCoroutineContext().ensureActive()
            publishChannelGroupList(groupList, catalogReady = true)
            log.i("切换源成功，加载了${groupList.channelList.size}个频道")
            refreshEpg()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.e("切换源失败，尝试从缓存加载", e)
            if (loadFullCachedChannelGroupListInternal(source)) {
                Snackbar.show("切换源失败，已从缓存加载", type = SnackbarType.ERROR)
            } else {
                _uiState.value = MainUiState.Error(e.message)
                _channelCatalogReady.value = false
                Snackbar.show("切换源失败，且无可用缓存", type = SnackbarType.ERROR)
            }
        }
    }

    fun loadFullCachedChannelGroupList(source: IptvSource) {
        viewModelScope.launch(Dispatchers.IO) {
            loadFullCachedChannelGroupListInternal(source)
        }
    }

    private suspend fun loadFullCachedChannelGroupListInternal(source: IptvSource): Boolean {
        return try {
            val groupList = IptvSourceLoader.loadCachedChannelGroupList(source) ?: return false

            val filteredGroupList = IptvChannelProcessor.processForDisplay(groupList)

            currentCoroutineContext().ensureActive()
            publishChannelGroupList(filteredGroupList, catalogReady = true)
            log.i("从缓存加载了${filteredGroupList.channelList.size}个频道")
            refreshEpg()
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("读取缓存频道列表失败，保留SP频道列表", e)
            false
        }
    }

    private fun publishChannelGroupList(
        channelGroupList: ChannelGroupList,
        epgList: EpgList = EpgList(),
        catalogReady: Boolean = true,
    ) {
        lastDisplaySettingsSig = displaySettingsSig()
        _uiState.value = MainUiState.Ready(
            channelGroupList = channelGroupList,
            filteredChannelGroupList = channelGroupList,
            epgList = epgList,
        )
        _filteredChannelGroupList.value = channelGroupList
        _channelCatalogReady.value = catalogReady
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
            // 收藏可能来自其他订阅源（不在当前目录里），一并算进过滤集，跨源收藏才有节目单
            val filteredChannels =
                (channelGroupList.channelList + Configs.iptvChannelFavoriteList.map { it.channel })
                    .asSequence()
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
                ?.let { IptvSourceLoader.loadEpgSources(Configs.iptvSourceCurrent) }
                ?: Configs.epgSourceList

            val epgLoadResult = if (Configs.epgSourceLoadAll) {
                val sourceEpgLists = mutableListOf<Pair<EpgSource, EpgList>>()
                var completed = false
                epgSources.forEach { epgSourceItem ->
                    val sourceResult = loadSingleEpg(epgSourceItem, filteredChannels, cacheOnly)
                    sourceEpgLists += epgSourceItem to sourceResult.epgList
                    completed = completed || sourceResult.completed
                }
                EpgLoadResult(EpgList.mergeWithSources(sourceEpgLists).epgList, completed)
            } else {
                val epgSource = Configs.epgSourceFollowIptv
                    .takeIf { it }
                    ?.let { epgSources.firstOrNull() }
                    ?: Configs.epgSourceCurrent
                loadSingleEpg(epgSource, filteredChannels, cacheOnly)
            }
            if (!cacheOnly && epgLoadResult.completed) {
                lastEpgRefreshDate = todayDateString()
            }
            val epgList = epgLoadResult.epgList

            val currentState = _uiState.value
            if (currentState is MainUiState.Ready) {
                val channelGroupList = IptvChannelProcessor.mergeEpgMetadata(
                    channelGroupList = currentState.channelGroupList,
                    epgList = epgList,
                )
                val filteredChannelGroupList = IptvChannelProcessor.applyChannelFilters(channelGroupList)
                _uiState.value = currentState.copy(
                    channelGroupList = channelGroupList,
                    filteredChannelGroupList = filteredChannelGroupList,
                    epgList = epgList,
                )
                _filteredChannelGroupList.value = filteredChannelGroupList
                log.i("加载节目单：${epgList.size}个频道")
            }
        }
    }

    private suspend fun loadSingleEpg(
        epgSource: EpgSource,
        filteredChannels: Set<String>,
        cacheOnly: Boolean,
    ): EpgLoadResult {
        return try {
            val repository = EpgRepository(epgSource)
            val sourceEpgList = if (cacheOnly) {
                repository.getCachedEpgListOrNull() ?: EpgList()
            } else {
                repository.getEpgList(Configs.epgRefreshTimeThreshold < 0, filteredChannels)
            }
            // 门户内置 EPG 按门户频道 id 归档，缺少频道元数据时也能由 EpgList.match 兜底
            val matchedEpgList = if (epgSource.type == EpgSourceType.STALKER) {
                sourceEpgList
            } else {
                sourceEpgList.filterByChannelKeys(filteredChannels)
            }
            EpgLoadResult(
                epgList = matchedEpgList,
                completed = true,
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("加载节目单（${epgSource.name}）失败", e)
            EpgLoadResult(EpgList(), completed = false)
        }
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
