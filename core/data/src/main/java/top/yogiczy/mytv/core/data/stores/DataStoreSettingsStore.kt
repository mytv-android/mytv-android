package top.yogiczy.mytv.core.data.stores

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private val Context.appSettingsDataStore by preferencesDataStore(name = "app_settings")

class DataStoreSettingsStore(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val dataChangeNotifier: DataChangeNotifier? = null,
) : SettingsStore {
    private val dataStore = context.applicationContext.appSettingsDataStore

    /**
     * Maps a [Preferences] object to [AppSettings]. Shared between the read path
     * (dataStore.data.map) and the write path (dataStore.edit) so that the current
     * settings inside edit{} are always derived from the same Preferences snapshot,
     * eliminating the concurrent-update race that occurred when reading settings.value.
     */
    private fun Preferences.toAppSettings(): AppSettings = AppSettings(
        ui = UiSettings(
            densityScaleRatio = this[KEY_UI_DENSITY] ?: 0f,
            fontScaleRatio = this[KEY_UI_FONT_SCALE] ?: 1f,
            debugShowFps = this[KEY_DEBUG_FPS] ?: false,
            debugShowLayoutGrids = this[KEY_DEBUG_GRIDS] ?: false,
        ),
        source = SourceSettings(
            currentSourceId = this[KEY_SOURCE_CURRENT_ID] ?: "",
            cacheTimeMillis = this[KEY_SOURCE_CACHE_TIME] ?: 0L,
            hiddenGroupNames = this[KEY_SOURCE_HIDDEN_GROUPS]?.toSetValue() ?: emptySet(),
            hiddenChannelPatterns = this[KEY_SOURCE_HIDDEN_CHANNELS]?.toSetValue() ?: emptySet(),
            similarChannelMerge = this[KEY_SOURCE_SIMILAR_MERGE] ?: true,
        ),
        epg = EpgSettings(
            enabled = this[KEY_EPG_ENABLED] ?: true,
            currentEpgSourceId = this[KEY_EPG_SOURCE_ID] ?: "",
            followIptvSource = this[KEY_EPG_FOLLOW_IPTV] ?: false,
            loadAll = this[KEY_EPG_LOAD_ALL] ?: false,
            refreshTimeThresholdHour = this[KEY_EPG_REFRESH_THRESHOLD] ?: 2,
        ),
        playback = PlaybackSettings(
            currentChannelId = this[KEY_PLAYBACK_CHANNEL_ID] ?: "",
            currentLineIndex = this[KEY_PLAYBACK_LINE_INDEX] ?: 0,
            playerCore = this[KEY_PLAYBACK_CORE] ?: 0,
        ),
        cloudSync = CloudSyncSettings(
            autoPull = this[KEY_CLOUD_AUTO_PULL] ?: false,
            provider = this[KEY_CLOUD_PROVIDER] ?: "",
        ),
        version = this[KEY_VERSION] ?: 0L,
    )

    override val settings: StateFlow<AppSettings> = dataStore.data
        .map { preferences -> preferences.toAppSettings() }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            val current = preferences.toAppSettings()
            val next = transform(current).copy(version = current.version + 1)
            preferences[KEY_UI_DENSITY] = next.ui.densityScaleRatio
            preferences[KEY_UI_FONT_SCALE] = next.ui.fontScaleRatio
            preferences[KEY_DEBUG_FPS] = next.ui.debugShowFps
            preferences[KEY_DEBUG_GRIDS] = next.ui.debugShowLayoutGrids
            preferences[KEY_SOURCE_CURRENT_ID] = next.source.currentSourceId
            preferences[KEY_SOURCE_CACHE_TIME] = next.source.cacheTimeMillis
            preferences[KEY_SOURCE_HIDDEN_GROUPS] = next.source.hiddenGroupNames.toStoredSet()
            preferences[KEY_SOURCE_HIDDEN_CHANNELS] = next.source.hiddenChannelPatterns.toStoredSet()
            preferences[KEY_SOURCE_SIMILAR_MERGE] = next.source.similarChannelMerge
            preferences[KEY_EPG_ENABLED] = next.epg.enabled
            preferences[KEY_EPG_SOURCE_ID] = next.epg.currentEpgSourceId
            preferences[KEY_EPG_FOLLOW_IPTV] = next.epg.followIptvSource
            preferences[KEY_EPG_LOAD_ALL] = next.epg.loadAll
            preferences[KEY_EPG_REFRESH_THRESHOLD] = next.epg.refreshTimeThresholdHour
            preferences[KEY_PLAYBACK_CHANNEL_ID] = next.playback.currentChannelId
            preferences[KEY_PLAYBACK_LINE_INDEX] = next.playback.currentLineIndex
            preferences[KEY_PLAYBACK_CORE] = next.playback.playerCore
            preferences[KEY_CLOUD_AUTO_PULL] = next.cloudSync.autoPull
            preferences[KEY_CLOUD_PROVIDER] = next.cloudSync.provider
            preferences[KEY_VERSION] = next.version

            dataChangeNotifier?.notifyChanged(
                DataChangeEvent(domain = DataChangeDomain.SETTINGS, version = next.version)
            )
        }
    }

    private fun Set<String>.toStoredSet(): String = joinToString("\n")
    private fun String.toSetValue(): Set<String> = lineSequence().filter { it.isNotBlank() }.toSet()

    private companion object {
        val KEY_UI_DENSITY = floatPreferencesKey("ui_density_scale_ratio")
        val KEY_UI_FONT_SCALE = floatPreferencesKey("ui_font_scale_ratio")
        val KEY_DEBUG_FPS = booleanPreferencesKey("debug_show_fps")
        val KEY_DEBUG_GRIDS = booleanPreferencesKey("debug_show_layout_grids")
        val KEY_SOURCE_CURRENT_ID = stringPreferencesKey("source_current_id")
        val KEY_SOURCE_CACHE_TIME = longPreferencesKey("source_cache_time")
        val KEY_SOURCE_HIDDEN_GROUPS = stringPreferencesKey("source_hidden_groups")
        val KEY_SOURCE_HIDDEN_CHANNELS = stringPreferencesKey("source_hidden_channels")
        val KEY_SOURCE_SIMILAR_MERGE = booleanPreferencesKey("source_similar_merge")
        val KEY_EPG_ENABLED = booleanPreferencesKey("epg_enabled")
        val KEY_EPG_SOURCE_ID = stringPreferencesKey("epg_source_id")
        val KEY_EPG_FOLLOW_IPTV = booleanPreferencesKey("epg_follow_iptv")
        val KEY_EPG_LOAD_ALL = booleanPreferencesKey("epg_load_all")
        val KEY_EPG_REFRESH_THRESHOLD = intPreferencesKey("epg_refresh_threshold")
        val KEY_PLAYBACK_CHANNEL_ID = stringPreferencesKey("playback_channel_id")
        val KEY_PLAYBACK_LINE_INDEX = intPreferencesKey("playback_line_index")
        val KEY_PLAYBACK_CORE = intPreferencesKey("playback_core")
        val KEY_CLOUD_AUTO_PULL = booleanPreferencesKey("cloud_auto_pull")
        val KEY_CLOUD_PROVIDER = stringPreferencesKey("cloud_provider")
        val KEY_VERSION = longPreferencesKey("settings_version")
    }
}
