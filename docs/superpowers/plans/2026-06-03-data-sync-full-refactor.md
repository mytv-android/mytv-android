# Data Sync Full Refactor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Complete the approved data synchronization refactor so settings, channel data, EPG data, refresh orchestration, and `:player` synchronization no longer depend on Activity lifecycle or scattered global state.

**Architecture:** Continue from Phase 1 store contracts. Implement the remaining work in three execution slices: foundation dependencies and persistent stores, refresh/data indexing, then UI/ViewModel migration. Existing SP/Configs and file-cache paths remain as compatibility layers until the new stores are wired and verified, then hot-path reads move to Store/Room/Coordinator APIs.

**Tech Stack:** Kotlin, Android Jetpack DataStore Preferences, Room with KSP, Kotlin Coroutines Flow/StateFlow, existing SharedPreferences compatibility layer, existing file cache repositories, Jetpack Compose state collection.

---

## Global constraints

- Do not compile locally and do not run Gradle; repository instructions require static checks only.
- Commit after each self-contained task.
- Preserve `handleKeyEvents` and TV remote behavior.
- Do not delete `Configs.KEY`, `Configs.Partial`, `toPartial()`, or `fromPartial()` until every caller is migrated.
- Do not modify domain entities in place unless the task explicitly says so; prefer Room entity/mappers beside them.
- `PlayerActivity` remains in `:player`.
- Automatic source refresh and EPG refresh must not be started from Activity initialization after the coordinator is wired.
- EPG failure must not block channel display or playback.

---

## Slice 2A: Dependencies and store implementations

### Task A1: Add DataStore and Room dependencies

**Files:**
- Modify: `gradle/libs.versions.toml`
- Modify: `core/data/build.gradle.kts`

- [ ] Add versions to `[versions]`:

```toml
datastore = "1.2.1"
room = "2.8.4"
```

- [ ] Add libraries to `[libraries]`:

```toml
androidx-datastore-preferences = { group = "androidx.datastore", name = "datastore-preferences", version.ref = "datastore" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
```

- [ ] In `core/data/build.gradle.kts`, add KSP plugin:

```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}
```

- [ ] Add dependencies:

```kotlin
implementation(libs.androidx.datastore.preferences)
implementation(libs.room.runtime)
implementation(libs.room.ktx)
ksp(libs.room.compiler)
```

- [ ] Static check: version catalog aliases match Gradle usage exactly.

- [ ] Commit:

```powershell
git add -- "gradle/libs.versions.toml" "core/data/build.gradle.kts"
git commit -m @'
feat: add datastore and room dependencies

Prepare the data layer for observable settings and indexed channel/EPG persistence.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task A2: Implement DataStoreSettingsStore

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataStoreSettingsStore.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`

- [ ] Create `DataStoreSettingsStore.kt`:

```kotlin
package top.yogiczy.mytv.core.data.stores

import android.content.Context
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
) : SettingsStore {
    private val dataStore = context.applicationContext.appSettingsDataStore

    override val settings: StateFlow<AppSettings> = dataStore.data
        .map { preferences ->
            AppSettings(
                ui = UiSettings(
                    densityScaleRatio = preferences[KEY_UI_DENSITY] ?: 0f,
                    fontScaleRatio = preferences[KEY_UI_FONT_SCALE] ?: 1f,
                    debugShowFps = preferences[KEY_DEBUG_FPS] ?: false,
                    debugShowLayoutGrids = preferences[KEY_DEBUG_GRIDS] ?: false,
                ),
                source = SourceSettings(
                    currentSourceId = preferences[KEY_SOURCE_CURRENT_ID] ?: "",
                    cacheTimeMillis = preferences[KEY_SOURCE_CACHE_TIME] ?: 0L,
                    hiddenGroupNames = preferences[KEY_SOURCE_HIDDEN_GROUPS]?.toSetValue() ?: emptySet(),
                    hiddenChannelPatterns = preferences[KEY_SOURCE_HIDDEN_CHANNELS]?.toSetValue() ?: emptySet(),
                    similarChannelMerge = preferences[KEY_SOURCE_SIMILAR_MERGE] ?: true,
                ),
                epg = EpgSettings(
                    enabled = preferences[KEY_EPG_ENABLED] ?: true,
                    currentEpgSourceId = preferences[KEY_EPG_SOURCE_ID] ?: "",
                    followIptvSource = preferences[KEY_EPG_FOLLOW_IPTV] ?: false,
                    loadAll = preferences[KEY_EPG_LOAD_ALL] ?: false,
                    refreshTimeThresholdHour = preferences[KEY_EPG_REFRESH_THRESHOLD] ?: 2,
                ),
                playback = PlaybackSettings(
                    currentChannelId = preferences[KEY_PLAYBACK_CHANNEL_ID] ?: "",
                    currentLineIndex = preferences[KEY_PLAYBACK_LINE_INDEX] ?: 0,
                    playerCore = preferences[KEY_PLAYBACK_CORE] ?: 0,
                ),
                cloudSync = CloudSyncSettings(
                    autoPull = preferences[KEY_CLOUD_AUTO_PULL] ?: false,
                    provider = preferences[KEY_CLOUD_PROVIDER] ?: "",
                ),
                version = preferences[KEY_VERSION] ?: 0L,
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            val current = settings.value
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
```

- [ ] Modify `AppStores.kt` to hold the implementation:

```kotlin
package top.yogiczy.mytv.core.data.stores

import android.content.Context

object AppStores {
    lateinit var settings: SettingsStore
        private set

    var initialized: Boolean = false
        private set

    fun init(context: Context) {
        if (!::settings.isInitialized) {
            settings = DataStoreSettingsStore(context.applicationContext)
        }
        initialized = true
    }
}
```

- [ ] Static check: `settings` is initialized once, `DataStoreSettingsStore` imports no Compose APIs, and `update` is transactional through `edit`.

- [ ] Commit:

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataStoreSettingsStore.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt"
git commit -m @'
feat: add datastore settings store

Back SettingsStore with Preferences DataStore while keeping existing Configs compatibility for later migration.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

---

## Slice 2B: Room library foundation

### Task B1: Add Room entities, database, and DAOs

**Files:**
- Create directory: `core/data/src/main/java/top/yogiczy/mytv/core/data/local/`
- Create: `local/AppDatabase.kt`, `local/Converters.kt`
- Create: `local/entities/*.kt`
- Create: `local/dao/*.kt`

- [ ] Create Room entities for `IptvSourceEntity`, `EpgSourceEntity`, `ChannelGroupEntity`, `ChannelEntity`, `ChannelLineEntity`, `EpgChannelEntity`, `EpgProgrammeEntity`, `ChannelEpgMatchEntity`, `RefreshRecordEntity`.

- [ ] Use String IDs and composite indexes:

```kotlin
@Entity(
    tableName = "channels",
    indices = [Index("sourceId", "groupId", "sortIndex"), Index("sourceId", "standardName")],
)
data class ChannelEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val groupId: String,
    val name: String,
    val standardName: String,
    val epgId: String,
    val epgName: String,
    val logo: String?,
    val sortIndex: Int,
    val searchableText: String,
    val hidden: Boolean,
)
```

- [ ] Create DAO methods returning `Flow` for observed UI reads and `suspend` for refresh writes.

- [ ] Create `AppDatabase`:

```kotlin
@Database(
    entities = [
        IptvSourceEntity::class,
        EpgSourceEntity::class,
        ChannelGroupEntity::class,
        ChannelEntity::class,
        ChannelLineEntity::class,
        EpgChannelEntity::class,
        EpgProgrammeEntity::class,
        ChannelEpgMatchEntity::class,
        RefreshRecordEntity::class,
    ],
    version = 1,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun epgDao(): EpgDao
    abstract fun refreshRecordDao(): RefreshRecordDao
}
```

- [ ] Static check: entity names match database entities, DAO return types import `Flow`, no domain entities are modified.

- [ ] Commit:

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/local"
git commit -m @'
feat: add room library database schema

Add Room entities, DAOs, and database scaffolding for indexed channel and EPG data.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task B2: Add RoomLibraryStore

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RoomLibraryStore.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`

- [ ] Implement `LibraryStore` using Room DAOs and `MutableStateFlow(LibraryState())`.

- [ ] Wire `AppStores.library` using `Room.databaseBuilder(context, AppDatabase::class.java, "mytv-data.db")`.

- [ ] Static check: Store returns Room `Flow` results; no network calls inside Store.

- [ ] Commit:

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RoomLibraryStore.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt"
git commit -m @'
feat: add room-backed library store

Expose channel and EPG library observations through Room-backed Store APIs.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

---

## Slice 2C: Refresh coordinator and EPG indexing

### Task C1: Implement app-level refresh coordinator

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt`

- [ ] Add a singleton coordinator with `SessionStart` and `UserReload` reasons.

- [ ] Coordinator rules:

```text
SessionStart: run once only if MainUiState is not Ready and no refresh is running.
UserReload: cancel/restart through MainViewModel.init() as current behavior does.
Settings refresh: debounce SettingsViewModel.refresh() by 300ms.
```

- [ ] Replace session-start `MainViewModel.init()` calls with coordinator `requestInit(SessionStart)`.

- [ ] Replace UI reload calls with `requestInit(UserReload)`.

- [ ] Replace `needRefresh = { settingsViewModel.refresh() }` with coordinator debounced settings refresh.

- [ ] Static check: no repository behavior changed; only invocation coordination changed.

- [ ] Commit:

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt"
git commit -m @'
feat: coordinate source and epg refresh requests

Deduplicate session-start refreshes and route manual reloads through one coordinator.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task C2: Persist refreshed channel and EPG indexes to Room

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/local/LibraryMappers.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RoomLibraryStore.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`

- [ ] Add mappers from `ChannelGroupList` and `EpgList` to Room entities.

- [ ] After successful `refreshChannel`, write groups/channels/lines to Room asynchronously.

- [ ] After successful `refreshEpg`, write EPG channels/programmes/matches to Room asynchronously.

- [ ] Keep `MainUiState.Ready` behavior unchanged during transition.

- [ ] Static check: EPG match index key uses channel id, not only standard name.

- [ ] Commit:

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/local/LibraryMappers.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RoomLibraryStore.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt"
git commit -m @'
feat: persist refreshed channel and epg indexes

Write refreshed channel and EPG data into Room while preserving existing UI state during migration.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

---

## Slice 2D: Cross-process notifications and UI migration

### Task D1: Implement DataChangeNotifier bridge

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/ContentProviderDataChangeNotifier.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`

- [ ] Implement notifier as in-process `MutableSharedFlow<DataChangeEvent>` first, and use existing SP ContentProvider notification as the cross-process trigger in later compatibility wiring.

- [ ] Wire `AppStores.dataChangeNotifier`.

- [ ] Static check: notification carries only domain/version/ids.

- [ ] Commit:

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/ContentProviderDataChangeNotifier.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt"
git commit -m @'
feat: add data change notification bridge

Introduce a versioned notification path for settings, channel, EPG, and playback domains.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task D2: Stabilize UI observers and remove duplicate reload triggers

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/EpgGuideActivity.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt`

- [ ] Wrap EPG guide provider lambdas with `remember<() -> T>` like `MainScreen`.

- [ ] Replace `SettingsActivity` raw `mainViewModel.uiState.value` reads with collected state where needed.

- [ ] Keep `PlayerActivity.onResume()` SP invalidation as a fallback until cross-process notification is fully proven, but ensure it does not trigger subscription or EPG refresh.

- [ ] Static check: no Activity switching path calls repository refresh directly.

- [ ] Commit:

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/EpgGuideActivity.kt" "tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt" "tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt"
git commit -m @'
fix: stabilize cross-activity data observers

Reduce duplicate recomposition and keep player resume from starting heavy data refreshes.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

---

## Final verification

### Task Z: Static verification of full refactor

**Files:** all modified Kotlin and Gradle files.

- [ ] Re-read every modified Kotlin file.
- [ ] Grep `core/data/src/main/java/top/yogiczy/mytv/core/data/stores` for Compose imports; expected no matches.
- [ ] Grep Activity/ViewModel files for automatic refresh calls; expected only coordinator calls for session-start/manual reload.
- [ ] Grep `PlayerActivity.kt` for `IptvRepository|EpgRepository|refreshEpg|refreshChannel`; expected no matches.
- [ ] Grep Room DAOs for indexed EPG current/next lookup by `epgChannelId` and time range.
- [ ] Do not compile locally.
- [ ] Commit cleanup if needed.

---

## Acceptance criteria

- [ ] SettingsStore has a DataStore-backed implementation.
- [ ] AppStores exposes settings, library, and data-change notifier.
- [ ] Room schema exists for source/channel/line/EPG/match/refresh records.
- [ ] Automatic session-start refresh is deduped.
- [ ] Manual reload still refreshes.
- [ ] Activity switching does not trigger duplicate subscription or EPG refresh.
- [ ] `PlayerActivity(:player)` does not perform heavy source/EPG refresh.
- [ ] EPG query path has Room indexed match/programme tables available.
- [ ] Existing UI behavior remains compatible through transition.
