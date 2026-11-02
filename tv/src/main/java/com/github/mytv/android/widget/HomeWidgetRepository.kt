package com.github.mytv.android.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.github.mytv.android.MyTVApplication
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.main.MainViewModel
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.ProcessUtil
import com.github.mytv.core.data.utils.SP
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

@Serializable
internal data class HomeWidgetSnapshot(
    val channels: List<Channel> = emptyList(),
    val programmes: Map<String, List<EpgProgramme>> = emptyMap(),
)

internal object HomeWidgetState {
    val guideChannel = stringPreferencesKey("guide_channel")
}

internal object HomeWidgetRepository {
    private const val SNAPSHOT_FILE = "home-widgets.json"
    private const val CHANNEL_CATALOG_KEY = "HOME_WIDGET_CHANNEL_CATALOG"

    private fun snapshotFile(context: Context) = File(context.filesDir, SNAPSHOT_FILE)

    fun readSnapshot(context: Context): HomeWidgetSnapshot = runCatching {
        val file = snapshotFile(context)
        if (!file.isFile) return HomeWidgetSnapshot()
        Globals.json.decodeFromString<HomeWidgetSnapshot>(file.readText())
    }.getOrDefault(HomeWidgetSnapshot())

    private fun writeSnapshot(context: Context, snapshot: HomeWidgetSnapshot) {
        val file = snapshotFile(context)
        val temporary = File(context.filesDir, "$SNAPSHOT_FILE.tmp")
        temporary.writeText(Globals.json.encodeToString(snapshot))
        if (!temporary.renameTo(file)) {
            file.writeText(temporary.readText())
            temporary.delete()
        }
        // 深链按 hash 起播时只读 SP，不在 MainActivity 主线程碰快照文件。
        SP.putString(CHANNEL_CATALOG_KEY, Globals.json.encodeToString(ChannelList(snapshot.channels)))
    }

    suspend fun refreshSnapshot(context: Context, epgList: EpgList?): HomeWidgetSnapshot {
        val previous = readSnapshot(context)
        val channels = currentChannels(context)
        val now = System.currentTimeMillis()
        val programmes = if (epgList == null) {
            previous.programmes.filterKeys { key -> channels.any { it.hash.toString() == key } }
        } else {
            buildMap {
                channels.forEach { channel ->
                    val values = epgList.match(channel, Configs.epgSourceFollowIptv)
                        ?.programmeList
                        ?.filter { it.endAt == -1L || it.endAt > now }
                        ?.take(12)
                        .orEmpty()
                    if (values.isNotEmpty()) put(channel.hash.toString(), values)
                }
            }
        }
        return HomeWidgetSnapshot(channels, programmes).also { writeSnapshot(context, it) }
    }

    private suspend fun currentChannels(context: Context): List<Channel> {
        val channels = buildList {
            Configs.iptvChannelLastPlay.takeIf { it.name.isNotBlank() }?.let(::add)
            addAll(Configs.iptvChannelFavoriteList.map { it.channel })
            addAll(Configs.iptvChannelHistoryList.take(20))
            val manager = GlanceAppWidgetManager(context)
            manager.getGlanceIds(GuideWidget::class.java).forEach { id ->
                readGuideChannel(context, id)?.let(::add)
            }
        }
        return channels.distinctBy { it.hash }
    }

    suspend fun readGuideChannel(context: Context, id: GlanceId): Channel? {
        val preferences = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val saved = preferences[HomeWidgetState.guideChannel]
            ?.let { json -> runCatching { Globals.json.decodeFromString<Channel>(json) }.getOrNull() }
        return saved?.takeIf { it.name.isNotBlank() }
            ?: Configs.iptvChannelLastPlay.takeIf { it.name.isNotBlank() }
    }

    suspend fun writeGuideChannel(context: Context, id: GlanceId, channel: Channel) {
        updateAppWidgetState(context, id) { preferences ->
            preferences[HomeWidgetState.guideChannel] = Globals.json.encodeToString(channel)
        }
        registerChannel(channel)
    }

    private fun registerChannel(channel: Channel) {
        val catalog = SP.getString(CHANNEL_CATALOG_KEY, "")
        val channels = catalog.takeIf { it.isNotBlank() }?.let { json ->
            runCatching { Globals.json.decodeFromString<ChannelList>(json) }.getOrNull()
        } ?: ChannelList()
        val updated = ChannelList((channels + channel).distinctBy { it.hash })
        SP.putString(CHANNEL_CATALOG_KEY, Globals.json.encodeToString(updated))
    }

    fun channelByHash(hash: Int): Channel? {
        Configs.iptvChannelLastPlay.takeIf { it.hash == hash }?.let { return it }
        Configs.iptvChannelFavoriteList.firstOrNull { it.channel.hash == hash }
            ?.let { return it.channel }
        Configs.iptvChannelHistoryList.firstOrNull { it.hash == hash }?.let { return it }
        val catalog = SP.getString(CHANNEL_CATALOG_KEY, "")
        if (catalog.isBlank()) return null
        return runCatching {
            Globals.json.decodeFromString<ChannelList>(catalog).firstOrNull { it.hash == hash }
        }.getOrNull()
    }

    fun recentProgrammes(snapshot: HomeWidgetSnapshot, channel: Channel): EpgProgrammeRecent {
        if (!Configs.epgEnable) return EpgProgrammeRecent()
        val now = System.currentTimeMillis()
        val programmes = snapshot.programmes[channel.hash.toString()].orEmpty()
        return EpgProgrammeRecent(
            now = programmes.firstOrNull {
                now >= it.startAt && (it.endAt == -1L || now < it.endAt)
            },
            next = programmes.firstOrNull { it.startAt > now },
        )
    }

    fun visibleProgrammes(snapshot: HomeWidgetSnapshot, channel: Channel): List<EpgProgramme> {
        if (!Configs.epgEnable) return emptyList()
        val now = System.currentTimeMillis()
        return snapshot.programmes[channel.hash.toString()].orEmpty()
            .filter { it.endAt == -1L || it.endAt > now }
    }

    fun nextBoundary(snapshot: HomeWidgetSnapshot): Long? {
        if (!Configs.epgEnable) return null
        val now = System.currentTimeMillis()
        return snapshot.programmes.values.asSequence()
            .flatten()
            .flatMap { sequenceOf(it.startAt, it.endAt) }
            .filter { it > now }
            .minOrNull()
    }
}

internal object HomeWidgetUpdater {
    private val log = Logger.create("HomeWidgetUpdater")
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, throwable ->
            log.e("桌面小组件刷新失败", throwable)
        }
    )
    private val refreshMutex = Mutex()
    private var refreshJob: Job? = null
    private val watchedKeys = setOf(
        Configs.KEY.IPTV_CHANNEL_FAVORITE_LIST.name,
        Configs.KEY.IPTV_CHANNEL_HISTORY_LIST.name,
        Configs.KEY.IPTV_CHANNEL_LAST_PLAY.name,
        Configs.KEY.IPTV_CHANNEL_FAVORITE_ENABLE.name,
        Configs.KEY.IPTV_CHANNEL_HISTORY_ENABLE.name,
        Configs.KEY.EPG_CHANNEL_RESERVE_LIST.name,
        Configs.KEY.EPG_ENABLE.name,
        Configs.KEY.UI_SHOW_CHANNEL_LOGO.name,
        Configs.KEY.UI_SHOW_EPG_PROGRAMME_PROGRESS.name,
        Configs.KEY.IPTV_CHANNEL_LOGO_OVERRIDE.name,
        Configs.KEY.IPTV_CHANNEL_LOGO_PROVIDER.name,
        Configs.KEY.THEME_MODE.name,
        Configs.KEY.THEME_COLOR.name,
        Configs.KEY.THEME_COLOR_PROVIDER.name,
        Configs.KEY.THEME_APP_CURRENT.name,
    )

    fun onConfigChanged(context: Context, changedKey: String?) {
        if (!ProcessUtil.isMainProcess(context)) return
        if (changedKey != null && changedKey !in watchedKeys) return
        val appContext = context.applicationContext
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(150)
            val epgList = (MainViewModel.instance?.uiState?.value as? MainUiState.Ready)?.epgList
            refreshAll(appContext, epgList)
        }
    }

    fun onEpgRefreshed(context: Context, epgList: EpgList) {
        if (!ProcessUtil.isMainProcess(context)) return
        val appContext = context.applicationContext
        refreshJob?.cancel()
        refreshJob = scope.launch { refreshAll(appContext, epgList) }
    }

    fun scheduleSoon(context: Context) {
        scope.launch { scheduleNextBoundary(context.applicationContext) }
    }

    fun refreshAsync(context: Context, onFinished: () -> Unit = {}) {
        scope.launch {
            try {
                val epgList = (MainViewModel.instance?.uiState?.value as? MainUiState.Ready)?.epgList
                refreshAll(context.applicationContext, epgList)
            } finally {
                onFinished()
            }
        }
    }

    suspend fun refreshAll(context: Context, epgList: EpgList? = null) {
        // DE 上下文里 WorkManager 无法初始化，整条小部件刷新链路（Glance updateAll）都要跳过
        if (MyTVApplication.isDeviceProtectedContext) return
        refreshMutex.withLock {
            HomeWidgetRepository.refreshSnapshot(context, epgList)
            coroutineScope {
                launch { ContinueWidget().updateAll(context) }
                launch { FavoritesWidget().updateAll(context) }
                launch { GuideWidget().updateAll(context) }
                launch { RecentWidget().updateAll(context) }
                launch { ShortcutsWidget().updateAll(context) }
            }
            scheduleNextBoundary(context)
        }
    }

    private fun scheduleNextBoundary(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context,
            20401,
            Intent(context, HomeWidgetRefreshReceiver::class.java).setAction(HomeWidgetRefreshReceiver.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.cancel(intent)
        val next = HomeWidgetRepository.nextBoundary(HomeWidgetRepository.readSnapshot(context)) ?: return
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next + 1000L, intent)
    }
}

class HomeWidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REFRESH && intent.action != Intent.ACTION_CONFIGURATION_CHANGED) return
        val pendingResult = goAsync()
        HomeWidgetUpdater.refreshAsync(context) { pendingResult.finish() }
    }

    companion object {
        const val ACTION_REFRESH = "com.github.mytv.android.widget.REFRESH"
    }
}
