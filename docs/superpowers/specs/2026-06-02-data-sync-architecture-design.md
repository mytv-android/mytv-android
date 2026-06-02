# Data Synchronization Architecture Design

Date: 2026-06-02

## Summary

The app currently has fragmented state ownership across `Configs`, `SettingsViewModel`, `MainViewModel`, Activity-local state, file caches, and process-local singletons. This causes subscription loading, EPG loading, settings propagation, and cross-Activity synchronization to depend on Activity/ViewModel lifecycle timing instead of a single data model.

This design replaces that implicit model with three explicit stores, Room-backed large data, DataStore-backed settings, a main-process refresh coordinator, and a lightweight cross-process version notification bridge for `PlayerActivity` in `:player`.

## Approved decisions

- Perform a full architecture refactor, implemented in phases to reduce regressions.
- Keep `PlayerActivity` in the independent `:player` process.
- Use DataStore for small settings and Room for channel/EPG/queryable data.
- Keep raw file caches for large original subscription and EPG payloads.
- Subscription and EPG automatic refresh must be asynchronous and run at most once per app startup session.
- Activity switching must not cause repeat refreshes or loading stalls.
- EPG query performance must rely on precomputed indexes and batched queries, not runtime full-list scans.

## Current root-cause evidence

The investigation found these source-level issues:

- `MainViewModel` starts cloud pull, source load, EPG load, and other-source refresh from its init path. Activity/ViewModel lifecycle can therefore affect data refresh timing.
- `MainViewModel.init()` owns subscription and EPG jobs, while `PlayerActivity` runs in `:player`, so there is no process-wide refresh owner.
- `Configs` mixes `SpState`-backed simple values with direct JSON getters/setters for complex settings. Complex values such as source lists, favorites, history, EPG sources, current channel, and theme data bypass the reactive `SpState` path.
- `PlayerActivity.onResume()` manually calls `SP.invalidateRemoteCache()` and `SettingsViewModel.instance?.refresh()`, making settings updates depend on resume timing.
- `SettingsViewModel.instance` and `MainViewModel.instance` are static process-local references, not shared across processes and not a durable data owner.
- `EpgList.match()` caches by `standardName` and scans EPG entries on cache miss, which is fragile for duplicate normalized names and expensive for large EPG data.
- Subscription and EPG network requests create fresh `OkHttpClient` instances and rely on default timeout behavior.

These are architectural issues, so the fix must establish a single observable data model rather than patch each symptom separately.

## Goals

1. Make settings writable from both Composable and non-Composable contexts.
2. Make all settings observable through a single Store API.
3. Keep large channel and EPG data queryable and observable through Room.
4. Keep automatic subscription and EPG refresh independent of Activity lifecycle.
5. Guarantee app-start automatic source refresh runs at most once per app session unless manually requested.
6. Guarantee app-start automatic EPG refresh runs at most once per app session unless manually requested.
7. Ensure `PlayerActivity(:player)` can observe updates but does not trigger heavy source or EPG refreshes.
8. Preserve old data on refresh failure.
9. Make EPG current/next-programme lookup efficient for both single-channel and visible-list queries.

## Non-goals

- Do not merge `PlayerActivity` back into the main process.
- Do not make Activity or ViewModel instances own global data.
- Do not store raw M3U/XML/GZ payloads in DataStore or Room.
- Do not block channel display on EPG refresh.
- Do not remove old `Configs` and old ViewModels in the first implementation phase; they become compatibility layers during migration.

## Architecture

The final ownership model is:

```text
Settings: DataStore + SettingsStore
Channels/EPG: Room + LibraryStore
Raw payloads: file cache
Refresh tasks: main-process RefreshCoordinator
Playback durable selection: PlaybackStore backed by DataStore/Room
Playback transient state: :player process memory
Activities: observe state and send commands only
```

### SettingsStore

`SettingsStore` is the only settings write API.

```kotlin
interface SettingsStore {
    val settings: StateFlow<AppSettings>

    suspend fun update(transform: (AppSettings) -> AppSettings)
    suspend fun updateSource(transform: (SourceSettings) -> SourceSettings)
    suspend fun updateEpg(transform: (EpgSettings) -> EpgSettings)
    suspend fun updatePlayback(transform: (PlaybackSettings) -> PlaybackSettings)
}
```

Non-Composable contexts can write settings by calling Store methods from a coroutine:

```kotlin
appScope.launch {
    settingsStore.updateEpg { it.copy(enabled = false) }
}
```

Consumers observe the same flow:

- Compose uses `collectAsStateWithLifecycle()`.
- ViewModels use `stateIn(viewModelScope, ...)`.
- Plain Kotlin uses `collect`, `map`, and `distinctUntilChanged`.

No caller should directly mutate `Configs.*` after migration. During migration, `Configs` may remain as a compatibility adapter over `SettingsStore`.

### LibraryStore

`LibraryStore` exposes channel and EPG data derived from Room plus refresh state from `RefreshCoordinator`.

```kotlin
interface LibraryStore {
    val libraryState: StateFlow<LibraryState>
    fun observeGroups(sourceId: String): Flow<List<ChannelGroupWithChannels>>
    fun observeFavoriteChannels(): Flow<List<ChannelWithProgramme>>
    fun observeRecentProgramme(channelId: String): Flow<RecentProgramme?>
    fun observeRecentProgrammes(channelIds: List<String>): Flow<Map<String, RecentProgramme>>
}
```

`LibraryState` separates channel and EPG states:

```text
channels: Empty / Cached / Refreshing / Ready / Failed
epg: Disabled / Empty / Cached / Refreshing / Ready / Failed
lastSourceRefreshAt
lastEpgRefreshAt
channelDataVersion
epgDataVersion
```

EPG status never moves the whole app back to a global loading state.

### PlaybackStore

`PlaybackStore` owns current playback selection and player-process transient state.

Durable state:

- current channel id
- current line index
- playback-relevant settings
- last playable line metadata

Transient state:

- buffering state
- player position
- decoder/session state
- surface state

Only durable state is persisted. Transient player internals stay in `:player` memory.

## Persistence design

### DataStore

DataStore stores small and frequently updated configuration:

```text
AppSettings
  ui
    densityScaleRatio
    fontScaleRatio
    themeMode
    themeColorProvider
    debugShowFps
    debugShowLayoutGrids
  source
    currentSourceId
    cacheTimeMillis
    hiddenGroupNames
    hiddenChannelPatterns
    similarChannelMerge
    hybridMode
  epg
    enabled
    currentEpgSourceId
    followIptvSource
    loadAll
    refreshTimeThresholdHour
  playback
    currentChannelId
    currentLineIndex
    playerCore
    decoderConfig
    volumeBalance
  cloudSync
    enabled
    provider
    credentials
```

The implementation can use Preferences DataStore initially if that minimizes migration cost. A structured serializer can be introduced if the final `AppSettings` shape becomes too nested for key-value storage.

### Room

Room stores queryable channel and EPG data:

```text
iptv_sources
  id, name, url, sourceType, credentialsJson, transformJs, userAgent, proxy,
  sortIndex, enabled, contentHash, updatedAt

channel_groups
  id, sourceId, name, sortIndex, hidden

channels
  id, sourceId, groupId, name, standardName, epgId, epgName, logo,
  sortIndex, searchableText, hidden

channel_lines
  id, channelId, url, name, userAgent, referrer, cookie, origin,
  manifestType, licenseType, licenseKey, playbackType, playbackFormat, sortIndex

favorite_channels
  sourceId, channelId, createdAt, sortIndex

channel_history
  channelId, playedAt, lineIndex

epg_sources
  id, name, url, sourceType, enabled, sortIndex, contentHash, updatedAt

epg_channels
  id, epgSourceId, epgId, displayName, standardName, logo

epg_programmes
  id, epgChannelId, startAt, endAt, title, desc

channel_epg_matches
  channelId, epgChannelId, matchType, confidence, updatedAt

refresh_records
  key, type, status, startedAt, finishedAt, errorMessage, dataVersion
```

Important indexes:

```text
channels(sourceId, groupId, sortIndex)
channels(sourceId, standardName)
channel_lines(channelId, sortIndex)
favorite_channels(sourceId, sortIndex)
channel_history(playedAt)
epg_channels(epgSourceId, epgId)
epg_channels(epgSourceId, standardName)
epg_programmes(epgChannelId, startAt, endAt)
channel_epg_matches(channelId)
refresh_records(key, type)
```

### File cache

Raw payload caches remain file-based:

```text
raw/iptv/{sourceId}-{contentHash}.txt
raw/epg/{epgSourceId}-{contentHash}.xml_or_gz
```

File caches are used for diagnostics and refresh fallback. Room stores parsed, queryable data.

## Refresh model

### Coordinator ownership

`RefreshCoordinator` is created at the application/store layer in the main process. It is not owned by `MainActivity`, `PlayerActivity`, or a screen ViewModel.

```text
Application/Main process
  -> AppStores
  -> RefreshCoordinator.ensureAutoRefreshStarted()
```

Activity creation, destruction, and switching only re-collect state. They do not start automatic network refresh.

### Automatic refresh keys

Automatic refresh uses app-session keys:

```text
SourceRefreshKey = currentSourceId + sourceUrlHash + appSessionId
EpgRefreshKey = epgSettingsVersion + channelDataVersion + appSessionId
```

Rules:

- If a refresh with the same key is running, reuse its job.
- If a refresh with the same key already completed in this app session, do not run it again.
- Manual refresh creates a new explicit request and can cancel or supersede the existing job.
- `:player` process never starts automatic subscription or EPG refresh.

### Startup flow

```text
App start
  -> initialize Stores
  -> read DataStore and Room cache immediately
  -> UI shows cached channels if available
  -> RefreshCoordinator starts source refresh in background, at most once
  -> source refresh writes Room in a transaction
  -> coordinator starts EPG refresh in background, at most once
  -> EPG refresh writes Room indexes in a transaction
```

If no channel cache exists, only the channel area needs a loading state. EPG never blocks channel display or playback.

### Manual refresh

All UI refresh actions call Coordinator commands:

```kotlin
refreshCoordinator.refreshChannels(reason = Manual)
refreshCoordinator.refreshEpg(reason = Manual)
refreshCoordinator.refreshAll(reason = Manual)
```

Screens never call `IptvRepository` or `EpgRepository` directly.

## EPG performance design

EPG refresh performs matching once in the background and writes `channel_epg_matches`.

Match ranking:

```text
epgId exact match: confidence 100
epgName/displayName exact match: confidence 80
standardName normalized match: confidence 60
alias or fuzzy fallback: confidence 40
```

Single-channel current programme query:

```text
channelId
  -> channel_epg_matches
  -> epg_programmes where startAt <= now and endAt > now
```

Visible-list query:

```text
getRecentProgrammes(channelIds, now)
```

The UI should not call `EpgList.match()` on the hot path after migration.

A small memory cache can sit above DAO queries:

```text
RecentProgrammeCache key = channelId + epgDataVersion + timeBucket
```

The time bucket can be one minute or five minutes. When `epgDataVersion` changes, cache keys naturally invalidate.

## Cross-process synchronization

`PlayerActivity` remains in `:player`, but `MainActivity` is not a data store. Long-lived data is on disk, refresh tasks are in the main process, and `:player` observes updates.

### DataChangeNotifier

A lightweight notification bridge sends only versions:

```text
domain = SETTINGS / CHANNELS / EPG / PLAYBACK
version = Long
changedIds = optional small set
```

It does not transport settings objects, channel lists, or EPG data.

Write flow:

```text
Settings update
  -> DataStore update
  -> settingsVersion++
  -> notify(SETTINGS, settingsVersion)

Source refresh success
  -> Room transaction
  -> channelDataVersion++
  -> notify(CHANNELS, channelDataVersion)

EPG refresh success
  -> Room transaction
  -> epgDataVersion++
  -> notify(EPG, epgDataVersion)
```

`:player` flow:

```text
DataChangeObserver receives domain/version
  -> compare with local observed version
  -> re-read affected Store if stale
  -> StateFlow emits updated state
```

If notification is lost, Activity startup reads versions from disk and catches up.

## Error handling

Refresh failure must not clear good data.

### Subscription refresh failure

- Keep old Room channel data.
- Keep old raw file cache.
- Mark source refresh as failed in `refresh_records`.
- Show “background refresh failed, using cached data”.

### EPG refresh failure

- Keep old EPG tables and match indexes.
- Mark EPG refresh as failed.
- Do not affect channel list or playback.

### Settings write failure

- Store write should report failure instead of pretending the in-memory value changed.
- UI can surface a snackbar or retry option.

### JS transform timeout

- Run user transform JavaScript with a timeout boundary.
- On timeout, either fail that source refresh or fall back to untransformed channels. The implementation plan should choose one policy and apply it consistently.

### Network boundaries

- Use a shared data-layer `OkHttpClient`.
- Set explicit connect, read, write, and call timeouts.
- Preserve cancellation through coroutine cancellation.

## Migration plan

### Phase 1: AppStores shell

- Add `AppStores` with `SettingsStore`, `LibraryStore`, `PlaybackStore`, `RefreshCoordinator`, and `DataChangeNotifier` interfaces.
- Keep old `Configs`, `MainViewModel`, and `SettingsViewModel` available.
- No UI behavior change yet.

### Phase 2: Settings migration

- Add DataStore-backed `SettingsStore`.
- Migrate existing SP values to DataStore on first run.
- Make `Configs` delegate to Store where practical during transition.
- Move settings writes from UI and non-Composable code to Store APIs.

Acceptance:

- Settings changes are observable in Main, Settings, EpgGuide, and Player without requiring Activity resume.
- Non-Composable callers can write settings through Store APIs.

### Phase 3: Channel migration

- Add Room entities and DAOs for sources, groups, channels, lines, favorites, and history.
- Make source refresh write Room transactionally.
- Make `LibraryStore` expose Room-backed channel flows.
- Remove automatic source refresh from ViewModel initialization.

Acceptance:

- App startup automatic source refresh runs at most once.
- Switching Activity does not start a source refresh.
- `:player` does not refresh source data.
- Cached channels display before network refresh when cache exists.

### Phase 4: EPG migration

- Add Room entities and DAOs for EPG channels, programmes, and channel matches.
- Build EPG match indexes during refresh.
- Replace hot-path `EpgList.match()` usage with DAO queries and `RecentProgrammeCache`.

Acceptance:

- EPG refresh is asynchronous and does not block channel display.
- App startup automatic EPG refresh runs at most once.
- Visible channel EPG lookup uses indexed/batched DAO queries.

### Phase 5: Cross-process cleanup

- Add version notification bridge.
- Remove `PlayerActivity.onResume()` dependency on remote SP cache refresh.
- Ensure `:player` observes Store updates and does not own heavy refresh tasks.

Acceptance:

- Settings changed in `SettingsActivity` are observed by `PlayerActivity` without relying on navigating back.
- Channel/EPG data refreshed by main process is observable in `:player` through versions and Room/DataStore reads.

### Phase 6: Remove old ownership

- Remove or shrink `Configs` compatibility surface.
- Remove static `ViewModel.instance` global ownership.
- Replace provider-lambda data plumbing with Store-backed state holders where appropriate.
- Remove old EPG matching from UI hot paths.

## Verification requirements

For each phase:

- Re-read modified Kotlin files for static errors, unresolved references, unused imports, and Compose context violations.
- Do not compile locally, per repository instruction.
- Confirm no automatic refresh is launched from Activity or ViewModel initialization except the application-level coordinator.
- Confirm `PlayerActivity(:player)` does not call subscription or EPG refresh repositories.
- Confirm old data is preserved on refresh failure.

Final acceptance criteria:

1. App startup automatic source refresh happens at most once per app session.
2. App startup automatic EPG refresh happens at most once per app session.
3. Activity switching does not trigger duplicate refresh.
4. `PlayerActivity(:player)` can observe settings/channel/EPG updates but does not run heavy refresh.
5. Settings are writable from non-Composable contexts and remain observable.
6. EPG current/next lookups use Room indexes and batching, not full `EpgList` scans.
7. EPG failure does not block channel display or playback.
8. Source refresh failure keeps last good channel data.
