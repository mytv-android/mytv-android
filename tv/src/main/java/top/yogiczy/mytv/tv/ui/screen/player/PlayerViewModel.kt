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
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.filterByChannelKeys
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.screen.shouldRefreshEpgForRollover
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.IptvChannelProcessor
import java.io.File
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

    private fun displaySettingsSig(): Int = Objects.hash(
        Configs.iptvHybridMode,
        Configs.iptvSimilarChannelMerge,
        Configs.iptvChannelGroupHiddenList,
        Configs.iptvChannelHiddenList,
    )

    /**
     * 当展示相关设置（如自动添加网页源、相似频道合并、隐藏列表）跨进程变更后，
     * 重新从缓存读取并按最新设置处理频道列表。无变化时为空操作。
     */
    fun applyDisplaySettingsIfChanged(source: IptvSource) {
        val sig = displaySettingsSig()
        if (sig == lastDisplaySettingsSig) return
        lastDisplaySettingsSig = sig
        viewModelScope.launch(Dispatchers.IO) {
            loadFullCachedChannelGroupListInternal(source)
        }
    }

    fun initializeChannelGroupList(
        initialChannelGroupList: ChannelGroupList,
        source: IptvSource,
    ) {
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

    fun refreshChannel(source: IptvSource) {
        _refreshJob?.cancel()
        _epgJob?.cancel()
        _epgRolloverJob?.cancel()
        _refreshJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = MainUiState.Loading()
            _channelCatalogReady.value = false
            loadSourceInternal(source)
        }
        startEpgRolloverJob()
    }

    /** 拉取订阅源频道列表：成功发布完整目录(catalogReady=true)，失败回退缓存并提示。 */
    private suspend fun loadSourceInternal(source: IptvSource) {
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
                .map { IptvChannelProcessor.processForDisplay(it) }
                .first()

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
            val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
            if (!jsonFile.exists() || jsonFile.length() == 0L) return false

            val json = jsonFile.readText()
            val groupList = Globals.json.decodeFromString<ChannelGroupList>(json)
            val filteredGroupList = IptvChannelProcessor.processForDisplay(groupList)

            publishChannelGroupList(filteredGroupList, catalogReady = true)
            log.i("从缓存加载了${filteredGroupList.channelList.size}个频道")
            refreshEpg()
            true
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
            EpgLoadResult(
                epgList = sourceEpgList.filterByChannelKeys(filteredChannels),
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
