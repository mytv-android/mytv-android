# SpState Delegate: Observable SP + Compose State Unification

**Date:** 2026-05-20
**Status:** Draft
**Scope:** Data synchronization across multi-activity/multi-process architecture

## Problem

The app migrated from single-activity to multi-activity (MainActivity, PlayerActivity, SettingsActivity) with PlayerActivity running in a separate `:player` process. This created several issues:

1. **Triple definition**: Every config property is defined in `Configs` (SP read/write), mirrored in `SettingsViewModel` (100+ `mutableStateOf` fields with getter/setter), and mirrored again in `Configs.Partial` (cloud sync serialization). Adding a new config requires touching 3 places.

2. **No real-time cross-process sync**: PlayerActivity only refreshes settings in `onResume`. Changes made in SettingsActivity are invisible until the user returns to PlayerActivity.

3. **Manual refresh everywhere**: Every Activity calls `SettingsViewModel.instance?.refresh()` in `onResume`, which re-reads all 100+ SP values — wasteful and error-prone.

4. **Singleton ViewModel hack**: `SettingsViewModel` uses a `companion object { var instance }` to share state across Activities that don't share a NavHost.

## Design

### SpState Property Delegate

A `SpState<T>` class that implements Kotlin's `ReadWriteProperty`, combining SP persistence + Compose `mutableStateOf` + change notification in one abstraction.

```kotlin
class SpState<T>(
    private val key: String,
    private val default: T,
    private val reader: (key: String, default: T) -> T,
    private val writer: (key: String, value: T) -> Unit,
) : ReadWriteProperty<Any?, T> {
    private var cached: T by mutableStateOf(initialValue())

    private fun initialValue(): T = reader(key, default)

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = cached

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        if (cached != value) {
            cached = value
            writer(key, value)
            SpStateRegistry.notifyChanged(key)
        }
    }

    fun refresh() {
        cached = reader(key, default)
    }
}
```

Factory functions on `SpState` companion:

```kotlin
object SpState {
    fun boolean(key: String, default: Boolean = false): SpState<Boolean>
    fun int(key: String, default: Int = 0): SpState<Int>
    fun long(key: String, default: Long = 0L): SpState<Long>
    fun float(key: String, default: Float = 0f): SpState<Float>
    fun string(key: String, default: String = ""): SpState<String>
    fun <T> json(key: String, default: T, serializer: KSerializer<T>): SpState<T>
}
```

### SpStateRegistry

Global registry mapping SP keys to `SpState` instances. Used for targeted refresh on cross-process changes.

```kotlin
object SpStateRegistry {
    private val delegates = mutableMapOf<String, MutableList<SpState<*>>>()
    private val _changeFlow = MutableSharedFlow<Set<String>>(extraBufferCapacity = 1)
    val changeFlow: SharedFlow<Set<String>> = _changeFlow

    fun register(key: String, delegate: SpState<*>) { ... }
    fun notifyChanged(key: String) { _changeFlow.tryEmit(setOf(key)) }
    fun refreshKeys(keys: Set<String>) { keys.forEach { delegates[it]?.forEach { it.refresh() } } }
    fun refreshAll() { delegates.values.flatten().forEach { it.refresh() } }
}
```

Each `SpState` auto-registers its key in `init {}`.

### Configs Refactoring

Simple properties become one-liners:

```kotlin
object Configs {
    var appBootLaunch by SpState.boolean(KEY.APP_BOOT_LAUNCH.name, false)
    var appPipEnable by SpState.boolean(KEY.APP_PIP_ENABLE.name, false)
    var iptvSourceCacheTime by SpState.long(KEY.IPTV_SOURCE_CACHE_TIME.name, Constants.IPTV_SOURCE_CACHE_TIME)
    // ... ~70 simple properties
}
```

**Complex properties** (custom setter logic, cross-property dependencies, dual-key writes) remain manually implemented. Estimated ~5-8 properties:
- `iptvSourceList` / `iptvSourceCurrentIdx` / `iptvSourceCurrent` (cross-property dependency)
- `iptvChannelLastPlay` (updates history list as side effect)
- `videoPlayerVolumeBalanceLevel` (dual-key write for compatibility)
- `iptvChannelHistoryEnable` (clears history when set to false)

### SettingsViewModel Simplification

Reduced from ~1200 lines to a coordination-only role:

- **Remove**: All `_xxx` fields, `mutableStateOf` declarations, simple property getters/setters
- **Keep**:
  - `reload()` — reinitialize channel data
  - `getIptvFileCacheInfo()` / `getEpgFileCacheInfo()` — file cache queries
  - Cloud sync trigger — collect `SpStateRegistry.changeFlow`, debounce, call `afterSetWhenCloudSyncAutoPull()`
  - `companion object { var instance }` — still needed for Activities without shared NavHost

UI code migrates from `settingsVM.appBootLaunch` to `Configs.appBootLaunch` for simple properties (those using SpState delegates). Complex properties that remain manual still go through `SettingsViewModel`.

### Cross-Process Real-Time Sync

**Main process** (`DirectSPBackend`):
- `SpState.setValue` writes to SP and calls `SpStateRegistry.notifyChanged(key)`
- `SpStateRegistry.changeFlow` emits the key
- Local consumers (ViewModels, Compose) react immediately

**`:player` process** (`RemoteSPBackend`):
- `ContentObserver` already detects SP changes from the main process
- On callback: clear cache, then call `SpStateRegistry.refreshKeys(changedKeys)` instead of full `refresh()`
- If changed keys cannot be determined from ContentObserver, fall back to `SpStateRegistry.refreshAll()` (equivalent to current `refresh()` behavior, but automatic)

**Remove** all `onResume` refresh calls from Activities:
- `PlayerActivity.onResume`: delete `SettingsViewModel.instance?.refresh()`
- `MainActivity.onResume`: delete `SettingsViewModel.instance?.refresh()`
- `SettingsActivity.onResume`: delete `SettingsViewModel.instance?.refresh()`

### Cloud Sync

Current pattern: each setter calls `afterSetWhenCloudSyncAutoPull()`.

New pattern: single global listener on `SpStateRegistry.changeFlow` with debounce (1 second). After any config change, triggers cloud sync check. Eliminates per-setter sync calls.

### Configs.Partial

`toPartial()` / `fromPartial()` remain as-is. They read/write `Configs.xxx` which now goes through `SpState` — no change in behavior. The serialization format (JSON keys) stays identical.

## Migration Steps

1. Create `SpState` + `SpStateRegistry` classes
2. Add `changeFlow` to `SpStateRegistry`
3. Migrate simple `Configs` properties to `SpState` delegates (one at a time, verify each)
4. Simplify `SettingsViewModel` — remove mirrored properties, add `changeFlow` collection
5. Update `RemoteSPBackend` to call `SpStateRegistry.refreshKeys()` on `ContentObserver` callback
6. Remove `onResume` refresh calls from all Activities
7. Migrate UI references from `settingsVM.xxx` to `Configs.xxx` for simple properties
8. Add global cloud sync trigger from `changeFlow`
9. Test cross-process sync end-to-end

## Risk Mitigation

- **Incremental migration**: Properties migrate one at a time. Each migration is independently testable.
- **Complex properties stay manual**: No risk of breaking cross-property logic.
- **Fallback refresh**: If `ContentObserver` doesn't report specific keys, fall back to refreshing all delegates (equivalent to current `refresh()` behavior, but still automatic).
- **No behavioral change**: All user-facing functionality remains identical. Only the plumbing changes.

## What Does NOT Change

- `Configs.KEY` enum
- `Configs.Partial` serialization format
- `SP` / `SPBackend` interface
- `RemoteSPBackend` ContentObserver mechanism (just adds targeted refresh)
- Complex property behavior
- Cloud sync protocol
