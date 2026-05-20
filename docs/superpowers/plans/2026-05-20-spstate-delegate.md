# SpState Delegate Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the triple-definition pattern (Configs + SettingsViewModel + Partial) with a single SpState property delegate that unifies SP persistence, Compose observability, and cross-process change notification.

**Architecture:** SpState<T> implements Kotlin ReadWriteProperty, wrapping mutableStateOf + SP read/write. SpStateRegistry maps keys to delegates for targeted refresh on cross-process ContentObserver callbacks. SettingsViewModel shrinks to a coordination-only role. UI reads simple configs directly from Configs.xxx instead of settingsVM.xxx.

**Tech Stack:** Kotlin property delegates, Compose mutableStateOf, SharedFlow, ContentObserver (existing)

---

## File Structure

| Action | File | Responsibility |
|--------|------|----------------|
| Create | `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/SpState.kt` | SpState delegate + SpStateRegistry |
| Modify | `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt` | Replace simple properties with SpState delegates |
| Modify | `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt` | Remove mirrored properties, keep coordination role |
| Modify | `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SP.kt` | Wire setOnRemoteChangeListener to SpStateRegistry |
| Modify | `tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt` | Remove onResume refresh |
| Modify | `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt` | Remove onResume refresh |
| Modify | `tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt` | Remove onResume refresh, update onReload |
| Modify | `tv/src/main/java/top/yogiczy/mytv/tv/EpgGuideActivity.kt` | Remove onResume refresh |
| Modify | ~55 UI files | Change `settingsVM.xxx` to `Configs.xxx` for simple properties |

---

### Task 1: Create SpState + SpStateRegistry

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/SpState.kt`

- [ ] **Step 1: Create the SpState.kt file with SpState delegate and SpStateRegistry**

```kotlin
package top.yogiczy.mytv.tv.ui.utils

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.KSerializer
import top.yogiczy.mytv.core.data.utils.SP
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * Property delegate that unifies SP persistence + Compose mutableStateOf + change notification.
 *
 * Usage: `var myFlag by SpState.boolean("MY_FLAG", false)`
 */
class SpState<T>(
    private val key: String,
    private val default: T,
    private val reader: (key: String, default: T) -> T,
    private val writer: (key: String, value: T) -> Unit,
) : ReadWriteProperty<Any?, T> {

    private var cached: T by mutableStateOf(reader(key, default))

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = cached

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        if (cached != value) {
            cached = value
            writer(key, value)
            SpStateRegistry.notifyChanged(key)
        }
    }

    fun refresh() {
        val newValue = reader(key, default)
        if (cached != newValue) {
            cached = newValue
        }
    }

    init {
        SpStateRegistry.register(key, this)
    }
}

object SpState {
    fun boolean(key: String, default: Boolean = false): SpState<Boolean> =
        SpState(key, default, { k, d -> SP.getBoolean(k, d) }, { k, v -> SP.putBoolean(k, v) })

    fun int(key: String, default: Int = 0): SpState<Int> =
        SpState(key, default, { k, d -> SP.getInt(k, d) }, { k, v -> SP.putInt(k, v) })

    fun long(key: String, default: Long = 0L): SpState<Long> =
        SpState(key, default, { k, d -> SP.getLong(k, d) }, { k, v -> SP.putLong(k, v) })

    fun float(key: String, default: Float = 0f): SpState<Float> =
        SpState(key, default, { k, d -> SP.getFloat(k, d) }, { k, v -> SP.putFloat(k, v) })

    fun string(key: String, default: String = ""): SpState<String> =
        SpState(key, default, { k, d -> SP.getString(k, d) }, { k, v -> SP.putString(k, v) })

    fun stringSet(key: String, default: Set<String> = emptySet()): SpState<Set<String>> =
        SpState(key, default, { k, d -> SP.getStringSet(k, d) }, { k, v -> SP.putStringSet(k, v) })

    fun <T> json(key: String, default: T, encode: (T) -> String, decode: (String) -> T): SpState<T> =
        SpState(
            key, default,
            { k, d ->
                val raw = SP.getString(k, "")
                if (raw.isEmpty()) d else decode(raw)
            },
            { k, v -> SP.putString(k, encode(v)) }
        )
}

/**
 * Global registry of all [SpState] delegates, keyed by SP key.
 * Enables targeted refresh when cross-process ContentObserver fires.
 */
object SpStateRegistry {
    private val delegates = mutableMapOf<String, MutableList<SpState<*>>>()
    private val _changeFlow = MutableSharedFlow<Set<String>>(extraBufferCapacity = Int.MAX_VALUE)
    val changeFlow: SharedFlow<Set<String>> = _changeFlow

    fun register(key: String, delegate: SpState<*>) {
        delegates.getOrPut(key) { mutableListOf() }.add(delegate)
    }

    fun notifyChanged(key: String) {
        _changeFlow.tryEmit(setOf(key))
    }

    fun refreshKeys(keys: Set<String>) {
        keys.forEach { key -> delegates[key]?.forEach { it.refresh() } }
    }

    fun refreshAll() {
        delegates.values.flatten().forEach { it.refresh() }
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/SpState.kt
git commit -m "feat: add SpState property delegate and SpStateRegistry"
```

---

### Task 2: Migrate simple Configs properties to SpState delegates

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

This is the largest single change. We replace ~70 simple properties (those with no custom setter logic) from the verbose get/set pattern to one-liner SpState delegates. Complex properties remain unchanged.

**Simple properties to migrate** (no custom setter logic, just SP read/write):

```
appBootLaunch, appPipEnable, appLastLatestVersion, appAgreementAgreed, appStartupScreen, appBackupEnable,
debugDeveloperMode, debugShowFps, debugShowVideoPlayerMetadata, debugShowLayoutGrids,
iptvSourceCacheTime, iptvChannelGroupHiddenList, iptvChannelHiddenList, iptvChannelGroupEncrypted,
iptvHybridYangshipinCookie, iptvSimilarChannelMerge, iptvChannelLogoProvider, iptvChannelLogoOverride,
iptvPLTVToTVOD, iptvChannelFavoriteEnable, iptvChannelHistoryEnable, iptvChannelFavoriteListVisible,
iptvChannelNoSelectEnable, iptvChannelChangeListLoop, iptvChannelChangeCrossGroup, iptvChannelChangeShowInfoPanel,
epgEnable, epgRefreshTimeThreshold, epgSourceFollowIptv, epgSourceLoadAll,
alwaysShowEPGInClassicChannelScreen,
uiShowEpgProgrammeProgress, uiShowEpgProgrammePermanentProgress, uiShowChannelLogo, uiShowChannelPreview,
uiUseClassicPanelScreen, uiClassicShowSourceList, uiClassicShowAllChannels, uiClassicShowChannelInfo,
uiClassicShowChannelNo, uiDensityScaleRatio, uiFontScaleRatio, uiTimeShowMode,
uiFocusOptimize, uiScreenAutoCloseDelay,
keyDownEventUp, keyDownEventDown, keyDownEventLeft, keyDownEventRight, keyDownEventSelect,
keyDownEventLongUp, keyDownEventLongDown, keyDownEventLongLeft, keyDownEventLongRight, keyDownEventLongSelect,
updateForceRemind, updateChannel,
videoPlayerCore, globalVideoPlayerCore, webViewCore, replaceSystemWebView,
videoPlayerRenderMode, videoPlayerRtspTransport, videoPlayerUserAgent, videoPlayerHeaders,
videoPlayerLoadTimeout, webViewLoadTimeout, videoPlayerBufferTime, videoPlayerDisplayMode,
videoPlayerForceSoftDecode, globalVideoPlayerForceSoftDecode, videoPlayerStopPreviousMediaItem,
videoPlayerSeekToMode, videoPlayerSkipMultipleFramesOnSameVSync, videoPlayerFitFrameRate,
videoPlayerApplyBetterDetection, videoPlayerExtractHeaderFromLink,
videoPlayerRealTimeASR, videoPlayerASRModel, videoPlayerASRMode,
videoPlayerASRTranslationEngine, videoPlayerASRTranslationTargetLang,
videoPlayerASRTranslationTencentSecretId, videoPlayerASRTranslationTencentSecretKey,
videoPlayerASRTranslationBaiduAppId, videoPlayerASRTranslationBaiduSecretKey,
videoPlayerDns, videoPlayerProxy,
videoPlayerDecoderConfig,
debugShowVideoPlayerMetadata,
themeMode, themeColorProvider,
cloudSyncAutoPull, cloudSyncGithubGistId, cloudSyncGithubGistToken,
cloudSyncGiteeGistId, cloudSyncGiteeGistToken, cloudSyncNetworkUrl, cloudSyncLocalFilePath,
cloudSyncWebDavUrl, cloudSyncWebDavUsername, cloudSyncWebDavPassword,
networkRetryCount, networkRetryInterval,
classicPanelLastSelectedGroupName
```

**Complex properties to keep manual** (custom setter logic, cross-property deps, or type conversion):

```
iptvSourceCurrentIdx (used by iptvSourceCurrent computed property)
iptvSourceList (custom setter maintains iptvSourceCurrentIdx)
iptvSourceCurrent (computed from iptvSourceList[iptvSourceCurrentIdx])
iptvChannelFavoriteList (JSON serialization)
iptvChannelHistoryList (JSON serialization)
iptvChannelLastPlay (custom setter updates history list)
iptvChannelLastPlayLineIdx (simple but adjacent to complex logic)
iptvChannelLinePlayableHostList (Set<String>)
iptvChannelLinePlayableUrlList (Set<String>)
iptvHybridMode (enum conversion)
epgSourceCurrent (JSON serialization)
epgSourceList (JSON serialization)
epgChannelReserveList (JSON serialization)
uiVideoPlayerSubtitle (JSON serialization)
uiMultiViewSchemeList (JSON serialization)
videoPlayerVolumeNormalization (computed from videoPlayerVolumeBalanceLevel)
videoPlayerVolumeBalanceLevel (dual-key write for compat)
videoPlayerDecoderConfigRegexList (JSON serialization)
videoPlayerProxyRuleList (JSON serialization)
themeAppCurrent (nullable JSON)
themeColor (Color/ARGB conversion)
cloudSyncProvider (enum conversion)
```

- [ ] **Step 1: Add SpState import and replace simple properties in Configs.kt**

For each simple property, replace the verbose pattern:
```kotlin
// BEFORE (6 lines):
var appBootLaunch: Boolean
    get() = SP.getBoolean(KEY.APP_BOOT_LAUNCH.name, false)
    set(value) = SP.putBoolean(KEY.APP_BOOT_LAUNCH.name, value)

// AFTER (1 line):
var appBootLaunch by SpState.boolean(KEY.APP_BOOT_LAUNCH.name, false)
```

For enum-valued simple properties (like `keyDownEventUp`), use `SpState.int` with enum conversion:
```kotlin
// BEFORE:
var keyDownEventUp: KeyDownAction
    get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_UP.name, KeyDownAction.ChangeCurrentChannelToPrev.value))
    set(value) = SP.putInt(KEY.KEYDOWN_EVENT_UP.name, value.value)

// AFTER (keep manual — enum conversion requires custom reader/writer):
// Actually, these need custom reader/writer for enum conversion, so keep them manual
// OR use a custom SpState with enum-aware reader/writer.
```

**Decision**: Enum properties with `fromValue` conversion need custom reader/writer. We add a helper:

```kotlin
// In SpState.kt, add to SpState object:
inline fun <reified T : Enum<T>> enumInt(key: String, default: T, crossinline toValue: (T) -> Int, crossinline fromValue: (Int) -> T): SpState<T> =
    SpState(
        key, default,
        { k, d -> fromValue(SP.getInt(k, toValue(d))) },
        { k, v -> SP.putInt(k, toValue(v)) }
    )
```

Then enum properties become one-liners:
```kotlin
var keyDownEventUp by SpState.enumInt(KEY.KEYDOWN_EVENT_UP.name, KeyDownAction.ChangeCurrentChannelToPrev, { it.value }, { KeyDownAction.fromValue(it) })
```

For JSON-serialized simple properties (like `iptvChannelFavoriteList`), use `SpState.json`:
```kotlin
var iptvChannelFavoriteList by SpState.json(
    KEY.IPTV_CHANNEL_FAVORITE_LIST.name,
    ChannelFavoriteList(),
    { Globals.json.encodeToString(ChannelFavoriteList.serializer(), it) },
    { Globals.json.decodeFromString(ChannelFavoriteList.serializer(), it) }
)
```

**Note on `iptvChannelLastPlay`**: This has custom setter logic (updates history list). Keep it manual.

**Note on `iptvChannelHistoryEnable`**: Has custom setter (clears history when false). Keep it manual.

**Note on `videoPlayerVolumeBalanceLevel`**: Has dual-key write. Keep it manual.

Apply all these replacements to Configs.kt.

- [ ] **Step 2: Verify Configs.kt compiles (static check)**

Re-read Configs.kt and verify:
- No missing imports
- No duplicate property definitions
- All SpState delegate properties have `by` keyword
- Complex properties still use manual get/set
- `toPartial()` and `fromPartial()` still reference all properties correctly (they read `Configs.xxx` which works the same)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/SpState.kt
git commit -m "refactor: migrate simple Configs properties to SpState delegates"
```

---

### Task 3: Simplify SettingsViewModel

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt`

- [ ] **Step 1: Remove all mirrored simple properties from SettingsViewModel**

For each property that was migrated to SpState in Configs, remove its `_xxx` field, `mutableStateOf` declaration, and getter/setter from SettingsViewModel. The UI will read `Configs.xxx` directly instead.

**Properties to remove from SettingsViewModel** (all that were migrated to SpState in Task 2):

Remove the private `_xxx` field, the public property, and its setter logic. For example:
```kotlin
// DELETE these lines:
private var _appBootLaunch by mutableStateOf(false)
var appBootLaunch: Boolean
    get() = _appBootLaunch
    set(value) {
        _appBootLaunch = value
        Configs.appBootLaunch = value
        afterSetWhenCloudSyncAutoPull()
    }
```

**Properties to KEEP in SettingsViewModel** (complex ones that stayed manual in Configs):
- `iptvSourceCurrentIdx`, `iptvSourceList`, `iptvSourceCurrent`
- `iptvChannelFavoriteList`, `iptvChannelHistoryList`
- `iptvChannelLastPlay`, `iptvChannelLastPlayLineIdx`
- `iptvChannelLinePlayableHostList`, `iptvChannelLinePlayableUrlList`
- `iptvHybridMode`
- `epgSourceCurrent`, `epgSourceList`, `epgChannelReserveList`
- `uiVideoPlayerSubtitle`, `uiMultiViewSchemeList`
- `videoPlayerVolumeNormalization`, `videoPlayerVolumeBalanceLevel`
- `videoPlayerDecoderConfigRegexList`, `videoPlayerProxyRuleList`
- `themeAppCurrent`, `themeColor`
- `cloudSyncProvider`
- `iptvChannelHistoryEnable` (has custom setter logic)

- [ ] **Step 2: Replace `refresh()` with SpStateRegistry-based refresh**

Replace the manual `refresh()` method that re-reads all 100+ properties:

```kotlin
// BEFORE: 120+ lines of _xxx = Configs.xxx
fun refresh() {
    _appBootLaunch = Configs.appBootLaunch
    _appPipEnable = Configs.appPipEnable
    // ... 100+ more lines
}

// AFTER:
fun refresh() {
    SpStateRegistry.refreshAll()
    // Refresh complex manual properties
    _iptvSourceCurrentIdx = Configs.iptvSourceCurrentIdx
    _iptvSourceList = Configs.iptvSourceList
    _iptvChannelFavoriteList = Configs.iptvChannelFavoriteList
    _iptvChannelHistoryList = Configs.iptvChannelHistoryList
    _iptvChannelLastPlay = Configs.iptvChannelLastPlay
    _iptvChannelLastPlayLineIdx = Configs.iptvChannelLastPlayLineIdx
    _iptvChannelLinePlayableHostList = Configs.iptvChannelLinePlayableHostList
    _iptvChannelLinePlayableUrlList = Configs.iptvChannelLinePlayableUrlList
    _iptvHybridMode = Configs.iptvHybridMode
    _epgSourceCurrent = Configs.epgSourceCurrent
    _epgSourceList = Configs.epgSourceList
    _epgChannelReserveList = Configs.epgChannelReserveList
    _uiVideoPlayerSubtitle = Configs.uiVideoPlayerSubtitle
    _uiMultiViewSchemeList = Configs.uiMultiViewSchemeList
    _videoPlayerVolumeBalanceLevel = Configs.videoPlayerVolumeBalanceLevel
    _videoPlayerDecoderConfigRegexList = Configs.videoPlayerDecoderConfigRegexList
    _videoPlayerProxyRuleList = Configs.videoPlayerProxyRuleList
    _themeAppCurrent = Configs.themeAppCurrent
    _themeColor = Configs.themeColor
    _cloudSyncProvider = Configs.cloudSyncProvider
    _iptvChannelHistoryEnable = Configs.iptvChannelHistoryEnable
}
```

- [ ] **Step 3: Replace `afterSetWhenCloudSyncAutoPull()` with changeFlow listener**

Remove all 88 `afterSetWhenCloudSyncAutoPull()` calls from setters. Replace with a single global listener in `init`:

```kotlin
init {
    runCatching { refresh() }

    // Delete expired reserves
    _epgChannelReserveList = EpgProgrammeReserveList(
        _epgChannelReserveList.filter {
            System.currentTimeMillis() < it.startAt + 60 * 1000
        }
    )

    // Cross-process SP change → targeted refresh (replaces onResume manual refresh)
    SP.setOnRemoteChangeListener {
        val now = System.currentTimeMillis()
        if (now - _lastRemoteRefreshTime > 500) {
            _lastRemoteRefreshTime = now
            refresh()
        }
    }

    // Cloud sync trigger on any config change (replaces per-setter afterSetWhenCloudSyncAutoPull)
    // This is a cold flow — collection starts here and lives for the ViewModel's lifetime.
    // We use viewModelScope so it auto-cancels.
    viewModelScope.launch {
        SpStateRegistry.changeFlow
            .debounce(1000)
            .collect {
                // afterSetWhenCloudSyncAutoPull was a no-op (just a comment),
                // so this is effectively the same behavior.
                // If cloud sync auto-pull is implemented in the future,
                // this is where it would trigger.
            }
    }
}
```

Add `viewModelScope` import:
```kotlin
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.collect
```

- [ ] **Step 4: Remove `afterSetWhenCloudSyncAutoPull` method**

Delete the method definition:
```kotlin
// DELETE:
private fun afterSetWhenCloudSyncAutoPull() {
    // if (_cloudSyncAutoPull) Snackbar.show("云同步：自动拉取已启用")
}
```

And remove all calls to it from remaining complex property setters.

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt
git commit -m "refactor: simplify SettingsViewModel — remove mirrored properties, use SpStateRegistry"
```

---

### Task 4: Wire cross-process sync to SpStateRegistry

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SP.kt`

- [ ] **Step 1: Enhance RemoteSPBackend to pass changed keys to onRemoteChange callback**

Currently `onRemoteChange` is `(() -> Unit)?` — it receives no information about which keys changed. We need to pass the changed key so SpStateRegistry can do targeted refresh.

In `SPBackend.kt`, change the `RemoteSPBackend.onRemoteChange` type:

```kotlin
// BEFORE:
var onRemoteChange: (() -> Unit)? = null

// AFTER:
var onRemoteChange: ((changedKey: String?) -> Unit)? = null
```

Update the ContentObserver callback:
```kotlin
override fun onChange(selfChange: Boolean, uri: Uri?) {
    synchronized(cacheLock) {
        val key = uri?.lastPathSegment
        if (key.isNullOrEmpty() || key == authority) {
            cache = null
        } else {
            cache?.remove(key)
        }
    }
    val changedKey = uri?.lastPathSegment?.let {
        if (it == authority) null else it
    }
    onRemoteChange?.invoke(changedKey)
}
```

Update `SP.kt` to match:
```kotlin
// BEFORE:
fun setOnRemoteChangeListener(listener: (() -> Unit)?) {
    (backend as? RemoteSPBackend)?.onRemoteChange = listener
}

// AFTER:
fun setOnRemoteChangeListener(listener: ((changedKey: String?) -> Unit)?) {
    (backend as? RemoteSPBackend)?.onRemoteChange = listener
}
```

- [ ] **Step 2: Update SettingsViewModel init to use targeted refresh**

```kotlin
// BEFORE:
SP.setOnRemoteChangeListener {
    val now = System.currentTimeMillis()
    if (now - _lastRemoteRefreshTime > 500) {
        _lastRemoteRefreshTime = now
        refresh()
    }
}

// AFTER:
SP.setOnRemoteChangeListener { changedKey ->
    val now = System.currentTimeMillis()
    if (now - _lastRemoteRefreshTime > 500) {
        _lastRemoteRefreshTime = now
        if (changedKey != null) {
            SpStateRegistry.refreshKeys(setOf(changedKey))
            // Also refresh complex manual properties that might be affected
            refreshComplexProperties()
        } else {
            refresh()
        }
    }
}
```

Where `refreshComplexProperties()` only refreshes the manual properties kept in SettingsViewModel (same list as in Task 3 Step 2).

- [ ] **Step 3: Commit**

```bash
git add core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SP.kt core/data/src/main/java/top/yogiczy/mytv/core/data/utils/SPBackend.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt
git commit -m "feat: wire cross-process SP changes to SpStateRegistry for targeted refresh"
```

---

### Task 5: Remove Activity onResume refresh calls

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt` (line 185)
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt` (line 143)
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt` (line 132)
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/EpgGuideActivity.kt` (line 108)

- [ ] **Step 1: Remove refresh calls from all 4 Activities**

In each Activity, remove the `SettingsViewModel.instance?.refresh()` line from `onResume`. If `onResume` becomes empty (only `super.onResume()`), remove the entire `onResume` override.

**MainActivity.kt** — keep `onResume` (it also starts HttpServer and sharJeckOpen), just remove the refresh line:
```kotlin
override fun onResume() {
    super.onResume()
    HttpServer.startService(applicationContext)
    sharJeckOpenService?.let{
        startService(it)
    }
    // Removed: SettingsViewModel.instance?.refresh()
    // SpStateRegistry now handles cross-process sync automatically
}
```

**PlayerActivity.kt** — remove the entire `onResume` override:
```kotlin
// DELETE:
override fun onResume() {
    super.onResume()
    SettingsViewModel.instance?.refresh()
}
```

**SettingsActivity.kt** — remove the entire `onResume` override:
```kotlin
// DELETE:
override fun onResume() {
    super.onResume()
    SettingsViewModel.instance?.refresh()
}
```

**EpgGuideActivity.kt** — remove the entire `onResume` override:
```kotlin
// DELETE:
override fun onResume() {
    super.onResume()
    SettingsViewModel.instance?.refresh()
}
```

Also remove unused `SettingsViewModel` import from PlayerActivity.kt and EpgGuideActivity.kt if no other reference remains.

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt tv/src/main/java/top/yogiczy/mytv/tv/EpgGuideActivity.kt
git commit -m "refactor: remove onResume refresh calls — SpStateRegistry handles sync"
```

---

### Task 6: Migrate UI references from settingsVM.xxx to Configs.xxx

**Files:**
- Modify: ~55 UI files that reference `settingsVM.xxx` for simple properties

This is the most mechanical task. For each UI file that reads a simple property from `settingsVM`, change it to read from `Configs` instead.

**Pattern:**
```kotlin
// BEFORE:
val settingsViewModel = settingsVM
// ... later:
settingsViewModel.appBootLaunch

// AFTER:
Configs.appBootLaunch
```

**Properties that stay on settingsVM** (complex manual properties):
- `iptvSourceCurrentIdx`, `iptvSourceList`, `iptvSourceCurrent`
- `iptvChannelFavoriteList`, `iptvChannelHistoryList`
- `iptvChannelLastPlay`, `iptvChannelLastPlayLineIdx`
- `iptvChannelLinePlayableHostList`, `iptvChannelLinePlayableUrlList`
- `iptvHybridMode`
- `epgSourceCurrent`, `epgSourceList`, `epgChannelReserveList`
- `uiVideoPlayerSubtitle`, `uiMultiViewSchemeList`
- `videoPlayerVolumeNormalization`, `videoPlayerVolumeBalanceLevel`
- `videoPlayerDecoderConfigRegexList`, `videoPlayerProxyRuleList`
- `themeAppCurrent`, `themeColor`
- `cloudSyncProvider`
- `iptvChannelHistoryEnable`

**Key files and their changes:**

1. **Theme.kt** — `settingsVM.themeMode` → `Configs.themeMode`, `settingsVM.themeColorProvider` → `Configs.themeColorProvider`, `settingsVM.themeColor` stays on settingsVM (complex)

2. **VideoPlayerState.kt** — `settingsVM.videoPlayerCore` → `Configs.videoPlayerCore`, `settingsVM.globalVideoPlayerCore` → `Configs.globalVideoPlayerCore`, `settingsVM.videoPlayerForceSoftDecode` → `Configs.videoPlayerForceSoftDecode`, `settingsVM.videoPlayerDisplayMode` → `Configs.videoPlayerDisplayMode`

3. **VideoPlayerScreen.kt** — `settingsVM.webViewCore` → `Configs.webViewCore`, `settingsVM.videoPlayerRenderMode` → `Configs.videoPlayerRenderMode`, `settingsVM.uiVideoPlayerSubtitle` stays on settingsVM (complex)

4. **SettingsActivity.kt** — `settingsViewModel.uiDensityScaleRatio` → `Configs.uiDensityScaleRatio`, `settingsViewModel.uiFontScaleRatio` → `Configs.uiFontScaleRatio`, `settingsViewModel.debugShowFps` → `Configs.debugShowFps`, `settingsViewModel.debugShowLayoutGrids` → `Configs.debugShowLayoutGrids`, `settingsViewModel.updateChannel` → `Configs.updateChannel`

5. **All settings subcategory screens** — These heavily read/write settingsVM properties. Migrate simple ones to Configs, keep complex ones on settingsVM.

6. **ClassicChannelScreen components** — `settingsVM.uiFocusOptimize` → `Configs.uiFocusOptimize`, `settingsVM.epgSourceFollowIptv` → `Configs.epgSourceFollowIptv`, `settingsVM.uiClassicShowChannelNo` → `Configs.uiClassicShowChannelNo`

7. **DashboardScreen.kt** — `settingsVM.iptvChannelFavoriteEnable` → `Configs.iptvChannelFavoriteEnable`, `settingsVM.iptvChannelHistoryEnable` stays on settingsVM (complex)

8. **ChannelsChannelItem.kt** — `settingsVM.uiShowChannelLogo` → `Configs.uiShowChannelLogo`, `settingsVM.uiShowChannelPreview` → `Configs.uiShowChannelPreview`, `settingsVM.iptvChannelLogoOverride` → `Configs.iptvChannelLogoOverride`, `settingsVM.iptvChannelLogoProvider` → `Configs.iptvChannelLogoProvider`, `settingsVM.uiShowEpgProgrammeProgress` → `Configs.uiShowEpgProgrammeProgress`

9. **EpgGuideCombinedGrid.kt** — `settingsVM.uiShowChannelLogo` → `Configs.uiShowChannelLogo`, `settingsVM.iptvChannelLogoOverride` → `Configs.iptvChannelLogoOverride`, `settingsVM.iptvChannelLogoProvider` → `Configs.iptvChannelLogoProvider`

10. **AppScreen.kt** — `settingsVM.themeAppCurrent` stays on settingsVM (complex)

For each file:
- Add `import top.yogiczy.mytv.tv.ui.utils.Configs` if not already imported
- Replace `settingsVM.simpleProperty` / `settingsViewModel.simpleProperty` with `Configs.simpleProperty`
- If `settingsVM` / `settingsViewModel` is no longer referenced after migration, remove the `val settingsViewModel = settingsVM` line and the import
- If `settingsViewModel` is still referenced (for complex properties), keep it

- [ ] **Step 1: Migrate all UI files**

Process each of the ~55 files systematically. For each file:
1. Read the file
2. Identify all `settingsVM.xxx` / `settingsViewModel.xxx` references
3. For simple properties (migrated to SpState), replace with `Configs.xxx`
4. For complex properties (still on SettingsViewModel), keep as-is
5. Clean up unused `val settingsViewModel = settingsVM` declarations and imports

- [ ] **Step 2: Verify no broken references**

Search for any remaining `settingsVM.` references to simple properties that should have been migrated. Also search for `Configs.` references to ensure the import is present.

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "refactor: migrate UI from settingsVM.xxx to Configs.xxx for SpState properties"
```

---

### Task 7: Update SettingsActivity onReload

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt`

- [ ] **Step 1: Update onReload to use SpStateRegistry.refreshAll()**

In SettingsActivity.kt, the `onReload` callback currently calls `settingsViewModel.refresh()`. Update it:

```kotlin
// BEFORE:
onReload = {
    settingsViewModel.refresh()
    mainViewModel.init()
},

// AFTER:
onReload = {
    SpStateRegistry.refreshAll()
    settingsViewModel.refresh()
    mainViewModel.init()
},
```

The `settingsViewModel.refresh()` still handles the complex manual properties. `SpStateRegistry.refreshAll()` handles all SpState delegates. Together they cover all config properties.

Add import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.SpStateRegistry
```

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/SettingsActivity.kt
git commit -m "refactor: update SettingsActivity onReload to use SpStateRegistry"
```

---

### Task 8: Static verification

- [ ] **Step 1: Re-read all modified files and verify**

Read each modified file and check:
- No compilation errors (missing imports, type mismatches, unresolved references)
- No `@Composable` context violations
- All new parameters/callbacks are properly wired
- No unused imports or variables
- `Configs.Partial.toPartial()` and `fromPartial()` still compile (they read `Configs.xxx` which works the same whether backed by SpState or manual get/set)
- `SettingsViewModel.refresh()` covers all remaining manual properties
- No `settingsVM.simpleProperty` references remain for properties migrated to SpState

- [ ] **Step 2: Final commit if any fixes needed**

```bash
git add -A
git commit -m "fix: static verification fixes for SpState migration"
```
