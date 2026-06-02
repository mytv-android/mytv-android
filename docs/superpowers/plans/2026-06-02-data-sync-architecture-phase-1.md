# Data Sync Architecture Phase 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add the Phase 1 AppStores shell, store contracts, refresh command contracts, and cross-process change-notification contract without changing current runtime behavior.

**Architecture:** This phase is intentionally additive. It creates pure Kotlin contracts in `core:data`, wires no-op store initialization after `SP.init(context)`, and leaves `Configs`, `SpState`, `MainViewModel`, `SettingsViewModel`, repositories, Activity refresh behavior, and cross-process SP behavior unchanged. Later phases will implement the contracts with DataStore, Room, and a real notification bridge.

**Tech Stack:** Kotlin, Android core:data module, Kotlin Coroutines `Flow`/`StateFlow`, JUnit4 for contract tests. No Room or DataStore dependencies are added in Phase 1.

---

## File structure

### Create

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/StoreModels.kt`
  - Pure Kotlin model types for store contracts.
  - Defines `AppSettings`, nested settings sections, `LibraryState`, refresh state models, playback state, and refresh request enums.

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/SettingsStore.kt`
  - Pure interface for observable settings and non-Composable setting updates.

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/LibraryStore.kt`
  - Pure interface for observable channel/EPG library state.
  - Uses `String` IDs and lightweight model types in Phase 1 to avoid pulling Room into the shell.

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/PlaybackStore.kt`
  - Pure interface for durable playback selection and transient playback state.

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RefreshCoordinator.kt`
  - Pure interface for automatic-refresh gate and manual refresh commands.

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataChangeNotifier.kt`
  - Pure interface for domain/version notifications across processes.

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`
  - `object AppStores` with idempotent no-op `init(context)` for Phase 1.
  - Keeps an `initialized` flag only; no SP reads, no repository calls, no network calls.

- `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt`
  - JUnit4 contract tests for model defaults, no-op init, and interface implementation shape.

### Modify

- `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt`
  - Add `AppStores.init(context)` immediately after `SP.init(context)`.
  - Do not modify `SP.init` ordering or other initialization behavior.

### Do not modify in Phase 1

- `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SP.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SPBackend.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SPContentProvider.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/SpState.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/MyTVApplication.kt`

---

## Task 1: Add store model types

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/StoreModels.kt`
- Test: `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt`

- [ ] **Step 1: Create the store models file**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/StoreModels.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

/** Snapshot of small app settings. Phase 2 maps this to DataStore. */
data class AppSettings(
    val ui: UiSettings = UiSettings(),
    val source: SourceSettings = SourceSettings(),
    val epg: EpgSettings = EpgSettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val cloudSync: CloudSyncSettings = CloudSyncSettings(),
    val version: Long = 0L,
)

data class UiSettings(
    val densityScaleRatio: Float = 0f,
    val fontScaleRatio: Float = 1f,
    val debugShowFps: Boolean = false,
    val debugShowLayoutGrids: Boolean = false,
)

data class SourceSettings(
    val currentSourceId: String = "",
    val cacheTimeMillis: Long = 0L,
    val hiddenGroupNames: Set<String> = emptySet(),
    val hiddenChannelPatterns: Set<String> = emptySet(),
    val similarChannelMerge: Boolean = true,
)

data class EpgSettings(
    val enabled: Boolean = true,
    val currentEpgSourceId: String = "",
    val followIptvSource: Boolean = false,
    val loadAll: Boolean = false,
    val refreshTimeThresholdHour: Int = 2,
)

data class PlaybackSettings(
    val currentChannelId: String = "",
    val currentLineIndex: Int = 0,
    val playerCore: Int = 0,
)

data class CloudSyncSettings(
    val autoPull: Boolean = false,
    val provider: String = "",
)

data class LibraryState(
    val channels: DataLoadState = DataLoadState.Empty,
    val epg: DataLoadState = DataLoadState.Empty,
    val lastSourceRefreshAt: Long = 0L,
    val lastEpgRefreshAt: Long = 0L,
    val channelDataVersion: Long = 0L,
    val epgDataVersion: Long = 0L,
)

sealed interface DataLoadState {
    data object Empty : DataLoadState
    data object Cached : DataLoadState
    data object Refreshing : DataLoadState
    data object Ready : DataLoadState
    data class Failed(val message: String?) : DataLoadState
}

data class ChannelGroupSnapshot(
    val id: String,
    val sourceId: String,
    val name: String,
    val channels: List<ChannelSnapshot> = emptyList(),
)

data class ChannelSnapshot(
    val id: String,
    val sourceId: String,
    val groupId: String,
    val name: String,
    val standardName: String,
    val epgId: String = "",
    val epgName: String = "",
    val logo: String? = null,
)

data class RecentProgrammeSnapshot(
    val channelId: String,
    val title: String,
    val startAt: Long,
    val endAt: Long,
)

data class PlaybackState(
    val currentChannelId: String = "",
    val currentLineIndex: Int = 0,
    val transient: PlayerTransientState = PlayerTransientState.Idle,
)

sealed interface PlayerTransientState {
    data object Idle : PlayerTransientState
    data object Buffering : PlayerTransientState
    data object Playing : PlayerTransientState
    data class Failed(val message: String?) : PlayerTransientState
}

enum class RefreshReason {
    Auto,
    Manual,
}

enum class DataChangeDomain {
    SETTINGS,
    CHANNELS,
    EPG,
    PLAYBACK,
}

data class DataChangeEvent(
    val domain: DataChangeDomain,
    val version: Long,
    val changedIds: Set<String> = emptySet(),
)
```

- [ ] **Step 2: Static check the models file by reading it**

Use the Read tool on `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/StoreModels.kt` and verify:

- The package is `top.yogiczy.mytv.core.data.stores`.
- There are no Android or Compose imports.
- `DataChangeDomain` values are exactly `SETTINGS`, `CHANNELS`, `EPG`, `PLAYBACK`.
- `LibraryState` keeps channel and EPG load state separate.

- [ ] **Step 3: Commit Task 1**

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/StoreModels.kt"
git commit -m @'
feat: add data store model contracts

Introduce pure Kotlin model types for the staged data synchronization architecture without changing runtime behavior.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only `StoreModels.kt`.

---

## Task 2: Add SettingsStore contract

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/SettingsStore.kt`
- Test: `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt`

- [ ] **Step 1: Write the SettingsStore interface**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/SettingsStore.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.StateFlow

interface SettingsStore {
    val settings: StateFlow<AppSettings>

    suspend fun update(transform: (AppSettings) -> AppSettings)

    suspend fun updateSource(transform: (SourceSettings) -> SourceSettings) {
        update { settings -> settings.copy(source = transform(settings.source)) }
    }

    suspend fun updateEpg(transform: (EpgSettings) -> EpgSettings) {
        update { settings -> settings.copy(epg = transform(settings.epg)) }
    }

    suspend fun updatePlayback(transform: (PlaybackSettings) -> PlaybackSettings) {
        update { settings -> settings.copy(playback = transform(settings.playback)) }
    }
}
```

- [ ] **Step 2: Static check the interface by reading it**

Use the Read tool on `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/SettingsStore.kt` and verify:

- Only `kotlinx.coroutines.flow.StateFlow` is imported.
- No Compose APIs are imported.
- `update` is `suspend` and returns `Unit`.
- Section update helpers delegate through `update`, so non-Composable callers can use the same write path.

- [ ] **Step 3: Commit Task 2**

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/SettingsStore.kt"
git commit -m @'
feat: add settings store contract

Define the observable settings write API so future migration can move non-Composable and UI writes behind one path.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only `SettingsStore.kt`.

---

## Task 3: Add LibraryStore, PlaybackStore, RefreshCoordinator, and DataChangeNotifier contracts

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/LibraryStore.kt`
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/PlaybackStore.kt`
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RefreshCoordinator.kt`
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataChangeNotifier.kt`

- [ ] **Step 1: Create LibraryStore**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/LibraryStore.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface LibraryStore {
    val libraryState: StateFlow<LibraryState>

    fun observeGroups(sourceId: String): Flow<List<ChannelGroupSnapshot>>

    fun observeFavoriteChannels(): Flow<List<ChannelSnapshot>>

    fun observeRecentProgramme(channelId: String): Flow<RecentProgrammeSnapshot?>

    fun observeRecentProgrammes(channelIds: List<String>): Flow<Map<String, RecentProgrammeSnapshot>>
}
```

- [ ] **Step 2: Create PlaybackStore**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/PlaybackStore.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.StateFlow

interface PlaybackStore {
    val playbackState: StateFlow<PlaybackState>

    suspend fun selectChannel(channelId: String, lineIndex: Int)

    suspend fun updateTransientState(state: PlayerTransientState)
}
```

- [ ] **Step 3: Create RefreshCoordinator**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RefreshCoordinator.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

interface RefreshCoordinator {
    suspend fun ensureAutoRefreshStarted()

    suspend fun refreshChannels(reason: RefreshReason = RefreshReason.Manual)

    suspend fun refreshEpg(reason: RefreshReason = RefreshReason.Manual)

    suspend fun refreshAll(reason: RefreshReason = RefreshReason.Manual) {
        refreshChannels(reason)
        refreshEpg(reason)
    }
}
```

- [ ] **Step 4: Create DataChangeNotifier**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataChangeNotifier.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.Flow

interface DataChangeNotifier {
    val changes: Flow<DataChangeEvent>

    fun notifyChanged(event: DataChangeEvent)
}
```

- [ ] **Step 5: Static check all four contract files**

Use the Read tool on each new file and verify:

- No Android imports.
- No Compose imports.
- `RefreshCoordinator.ensureAutoRefreshStarted()` exists.
- `refreshAll()` delegates to `refreshChannels()` and `refreshEpg()`.
- `LibraryStore.observeRecentProgrammes()` supports batched EPG lookup.
- `DataChangeNotifier` transports only `DataChangeEvent`, not channel or EPG payloads.

- [ ] **Step 6: Commit Task 3**

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/LibraryStore.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/PlaybackStore.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RefreshCoordinator.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataChangeNotifier.kt"
git commit -m @'
feat: add library playback refresh contracts

Define the store and refresh interfaces that later phases will implement without touching current data flow.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing the four contract files.

---

## Task 4: Add AppStores shell and initialize it from AppData

**Files:**
- Create: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt`

- [ ] **Step 1: Create the AppStores shell**

Create `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

import android.content.Context

object AppStores {
    var initialized: Boolean = false
        private set

    fun init(context: Context) {
        context.applicationContext
        initialized = true
    }
}
```

- [ ] **Step 2: Modify AppData imports**

Open `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt` and add this import with the other imports:

```kotlin
import top.yogiczy.mytv.core.data.stores.AppStores
```

The import block should include:

```kotlin
import android.content.Context
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import top.yogiczy.mytv.core.data.stores.AppStores
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.SP
```

- [ ] **Step 3: Initialize AppStores after SP.init**

In `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt`, change the init body from:

```kotlin
SP.init(context)
```

to:

```kotlin
SP.init(context)
AppStores.init(context)
```

Do not change any other lines in `AppData.kt`.

- [ ] **Step 4: Static check AppStores and AppData**

Use the Read tool on:

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt`

Verify:

- `AppStores.init(context)` runs after `SP.init(context)`.
- `AppStores.init` does not read SP, does not touch repositories, and does not start network work.
- `AppStores` imports Android `Context`, but no Compose APIs.
- `AppData.init` remains the single initialization bottleneck; do not add an extra `AppStores.init` call in `MyTVApplication.kt`.

- [ ] **Step 5: Commit Task 4**

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt" "core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt"
git commit -m @'
feat: add app stores initialization shell

Wire a no-op AppStores shell after SP initialization so later phases have a stable store entry point.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing `AppStores.kt` and the one-line AppData initialization hook.

---

## Task 5: Add JUnit4 contract tests without new dependencies

**Files:**
- Create: `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt`

Project instruction says not to compile locally. These tests are still useful as source-level contracts, but the implementation worker must not run Gradle locally unless the user overrides the repository instruction.

- [ ] **Step 1: Create AppStoresTest**

Create `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt` with this exact content:

```kotlin
package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStoresTest {
    @Test
    fun appSettings_defaultsKeepIndependentSections() {
        val settings = AppSettings()

        assertEquals(UiSettings(), settings.ui)
        assertEquals(SourceSettings(), settings.source)
        assertEquals(EpgSettings(), settings.epg)
        assertEquals(PlaybackSettings(), settings.playback)
        assertEquals(CloudSyncSettings(), settings.cloudSync)
        assertEquals(0L, settings.version)
    }

    @Test
    fun libraryState_tracksChannelAndEpgVersionsSeparately() {
        val state = LibraryState(
            channels = DataLoadState.Ready,
            epg = DataLoadState.Refreshing,
            channelDataVersion = 10L,
            epgDataVersion = 3L,
        )

        assertEquals(DataLoadState.Ready, state.channels)
        assertEquals(DataLoadState.Refreshing, state.epg)
        assertEquals(10L, state.channelDataVersion)
        assertEquals(3L, state.epgDataVersion)
    }

    @Test
    fun dataChangeDomains_matchApprovedSpec() {
        assertEquals(
            listOf(
                DataChangeDomain.SETTINGS,
                DataChangeDomain.CHANNELS,
                DataChangeDomain.EPG,
                DataChangeDomain.PLAYBACK,
            ),
            DataChangeDomain.entries.toList(),
        )
    }

    @Test
    fun settingsStore_sectionUpdatesDelegateThroughUpdate() {
        val store = FakeSettingsStore()

        kotlinx.coroutines.runBlocking {
            store.updateEpg { epg -> epg.copy(enabled = false) }
            store.updatePlayback { playback -> playback.copy(currentChannelId = "channel-1") }
        }

        assertFalse(store.settings.value.epg.enabled)
        assertEquals("channel-1", store.settings.value.playback.currentChannelId)
    }

    @Test
    fun refreshCoordinator_refreshAllRunsChannelsThenEpg() {
        val coordinator = RecordingRefreshCoordinator()

        kotlinx.coroutines.runBlocking {
            coordinator.refreshAll(RefreshReason.Manual)
        }

        assertEquals(listOf("channels:Manual", "epg:Manual"), coordinator.calls)
    }

    @Test
    fun dataChangeNotifier_transportsOnlyDomainVersionAndIds() {
        val notifier = RecordingDataChangeNotifier()
        val event = DataChangeEvent(
            domain = DataChangeDomain.EPG,
            version = 5L,
            changedIds = setOf("channel-1"),
        )

        notifier.notifyChanged(event)

        assertEquals(event, notifier.lastEvent)
        assertEquals(DataChangeDomain.EPG, notifier.lastEvent?.domain)
        assertEquals(5L, notifier.lastEvent?.version)
        assertEquals(setOf("channel-1"), notifier.lastEvent?.changedIds)
    }

    private class FakeSettingsStore : SettingsStore {
        private val mutableSettings = MutableStateFlow(AppSettings())
        override val settings = mutableSettings

        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            mutableSettings.value = transform(mutableSettings.value)
        }
    }

    private class RecordingRefreshCoordinator : RefreshCoordinator {
        val calls = mutableListOf<String>()

        override suspend fun ensureAutoRefreshStarted() {
            calls += "auto"
        }

        override suspend fun refreshChannels(reason: RefreshReason) {
            calls += "channels:$reason"
        }

        override suspend fun refreshEpg(reason: RefreshReason) {
            calls += "epg:$reason"
        }
    }

    private class RecordingDataChangeNotifier : DataChangeNotifier {
        override val changes = kotlinx.coroutines.flow.emptyFlow<DataChangeEvent>()
        var lastEvent: DataChangeEvent? = null

        override fun notifyChanged(event: DataChangeEvent) {
            lastEvent = event
        }
    }
}
```

- [ ] **Step 2: Static check the test file by reading it**

Use the Read tool on `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt` and verify:

- It uses only existing JUnit4 dependency and Kotlin coroutines already present in production dependencies.
- It does not require `kotlinx-coroutines-test`, Turbine, MockK, Robolectric, Android Context, DataStore, or Room.
- It does not call `AppStores.init(context)`, because that requires Android `Context` and belongs in instrumentation or Robolectric tests later.

- [ ] **Step 3: Record reference test command without running it**

Do not run this command unless the user overrides the repository instruction:

```powershell
.\gradlew :core:data:test --tests "top.yogiczy.mytv.core.data.stores.AppStoresTest"
```

Expected if run by a human or CI: the contract tests pass.

- [ ] **Step 4: Commit Task 5**

```powershell
git add -- "core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt"
git commit -m @'
test: add app stores contract tests

Lock the Phase 1 store contract shape without requiring Android, Room, DataStore, or coroutine test dependencies.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only `AppStoresTest.kt`.

---

## Task 6: Phase 1 static verification and cleanup

**Files:**
- Read: all new and modified files from Tasks 1-5.
- Do not modify: SP, SPBackend, SPContentProvider, SpState, Configs, MainViewModel, SettingsViewModel, PlayerActivity.

- [ ] **Step 1: Check git status**

```powershell
git status --short
```

Expected: only expected tracked changes are present for the current task, plus pre-existing untracked `.claude/worktrees/` if it still exists.

- [ ] **Step 2: Re-read production Kotlin files**

Use the Read tool on these files:

- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/StoreModels.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/SettingsStore.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/LibraryStore.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/PlaybackStore.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/RefreshCoordinator.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/DataChangeNotifier.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt`

Verify:

- No unresolved imports are visible.
- No Compose types appear in `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/`.
- `AppStores.init(context)` runs after `SP.init(context)`.
- No repository, network, Room, DataStore, or SP read/write is introduced in `AppStores`.
- No Activity or ViewModel initialization code was changed.

- [ ] **Step 3: Re-read test Kotlin file**

Use the Read tool on:

- `core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt`

Verify:

- Test package matches production package.
- It uses JUnit4 `@Test` and `Assert` like existing tests.
- It uses `runBlocking`, matching existing `M3uIptvParserTest.kt` style.
- It does not require new dependencies.

- [ ] **Step 4: Search for accidental forbidden changes**

Use Grep with these patterns:

Pattern: `AppStores.init`

Expected matches:

- `core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt`
- `core/data/src/main/java/top/yogiczy/mytv/core/data/stores/AppStores.kt`

Pattern: `androidx.compose|mutableStateOf|State<`

Path: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores`

Expected: no matches.

Pattern: `IptvRepository|EpgRepository|OkHttp|DataStore|Room`

Path: `core/data/src/main/java/top/yogiczy/mytv/core/data/stores`

Expected: no matches.

- [ ] **Step 5: Document reference test commands without running them**

Per `CLAUDE.md`, do not compile locally. Record these as reference commands only:

```powershell
.\gradlew :core:data:test --tests "top.yogiczy.mytv.core.data.stores.AppStoresTest"
.\gradlew :core:data:test
```

Expected in CI or user-run local environment: tests pass.

- [ ] **Step 6: Final commit if verification changed files**

If static verification required any cleanup edits, commit only those cleanup edits:

```powershell
git add -- "core/data/src/main/java/top/yogiczy/mytv/core/data/stores" "core/data/src/main/java/top/yogiczy/mytv/core/data/AppData.kt" "core/data/src/test/java/top/yogiczy/mytv/core/data/stores/AppStoresTest.kt"
git commit -m @'
fix: clean up app stores phase one contracts

Resolve static issues found during Phase 1 verification without changing runtime behavior.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

If no cleanup edits were needed, do not create an empty commit.

---

## Self-review checklist for implementers

Before reporting Phase 1 complete, answer yes to each item:

- [ ] Phase 1 did not add Room dependencies.
- [ ] Phase 1 did not add DataStore dependencies.
- [ ] Phase 1 did not change `SP`, `SPBackend`, or `SPContentProvider`.
- [ ] Phase 1 did not change `Configs`, `SpState`, `MainViewModel`, `SettingsViewModel`, or `PlayerActivity`.
- [ ] `AppStores.init(context)` is after `SP.init(context)`.
- [ ] Store contracts are pure Kotlin and do not import Compose.
- [ ] Refresh contracts include `ensureAutoRefreshStarted`, `refreshChannels`, `refreshEpg`, and `refreshAll`.
- [ ] Data change notifications use `SETTINGS`, `CHANNELS`, `EPG`, and `PLAYBACK` domains.
- [ ] Tests use existing JUnit4 style and do not require local compilation during agent execution.
- [ ] Git contains focused commits for each task, or one final focused commit if the execution mode intentionally batches tasks.
