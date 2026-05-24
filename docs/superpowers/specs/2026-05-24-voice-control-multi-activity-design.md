# Voice Control in Multi-Activity Architecture

## Problem

`SharJeckOpenService` hard-codes launching `MainActivity` on every voice command (`SharJeckOpen.kt:133`). In the multi-Activity architecture, when the user is watching live TV in `PlayerActivity` (`:player` process), a voice channel-switch command:

1. Destroys `PlayerActivity` (via `FLAG_ACTIVITY_CLEAR_TOP`)
2. Navigates to `MainActivity` to match the keyword
3. Starts a new `PlayerActivity` from `MainActivity`

This causes visible interruption: playback stops, screen flashes, then resumes on a new channel. The user expects seamless switching — the current channel keeps playing until the new one is ready.

## Design

### Approach: Voice keyword delivered via existing cross-process SP mechanism

Instead of hard-coding `MainActivity` launch, `SharJeckOpenService` writes the voice keyword to a dedicated SP key. Both processes observe this key via `ContentObserver` and act accordingly:

- **PlayerActivity (foreground):** reads the keyword, matches against its local channel list, calls `changeCurrentChannel()` — no Activity restart.
- **MainActivity (foreground):** matches keyword, starts `PlayerActivity` with the matched channel pre-set in SP.
- **No Activity foreground:** `SharJeckOpenService` launches `MainActivity` as fallback (current behavior preserved).

### Data flow

```
User says "小杰，切换到CCTV-5"
        |
        v
SharJeckOpenService.onStartCommand()
  - Extracts keyword = "CCTV-5"
  - Writes SP key "voice_keyword" = "CCTV-5"
  - Checks which Activity is in foreground (via ActivityManager)
        |
        ├── PlayerActivity is foreground
        │     → ContentObserver fires
        │     → MainContent reads keyword, matches channel
        │     → changeCurrentChannel(matchedChannel) — seamless
        │     → SP "voice_keyword" cleared (consumed)
        │
        ├── MainActivity is foreground
        │     → ContentObserver fires (or onNewIntent)
        │     → MainScreen matches keyword
        │     → Writes iptvChannelLastPlay to SP
        │     → Starts PlayerActivity — normal flow
        │     → SP "voice_keyword" cleared (consumed)
        │
        └── No Activity foreground
        │     → Launches MainActivity with voice_keyword intent (current fallback)
```

### Changes by file

#### 1. `SharJeckOpen.kt` — Service behavior change

**SharJeckOpenService.onStartCommand():**
- Instead of always `startActivity(MainActivity)` with `voice_keyword` extra:
  - Write `Configs.voiceKeyword = keyword` to SP (a new dedicated key)
  - Determine foreground Activity via `ActivityManager.getRunningAppTasks()`
  - If `PlayerActivity`-classed task is foreground: do nothing (observer will handle)
  - If `MainActivity`-classed task is foreground: do nothing (observer will handle)
  - If no app task is foreground: launch `MainActivity` as current fallback

**SharJeckOpenUtils:**
- Add `fun getForegroundActivityClass(context): Class<*>?` using `ActivityManager.getRunningAppTasks()?.firstOrNull()?.topActivity?.className` — returns `PlayerActivity::class.java` or `MainActivity::class.java` or `null` (no app task foreground)

#### 2. `Configs.kt` — New SP key

Add:
```kotlin
var voiceKeyword: String?
    get() = SP.getString("voice_keyword", null)
    set(value) = SP.putString("voice_keyword", value)
```

#### 3. `PlayerActivity.kt` — Observe and consume voice keyword

In `onResume()`, after `SP.invalidateRemoteCache()`:
- Read `Configs.voiceKeyword`
- If non-null, pass it to `PlayerScreen` as a state parameter
- Clear `Configs.voiceKeyword` immediately (consume)

Add `voiceKeywordState` similar to `MainActivity`:
```kotlin
private val voiceKeywordState = mutableStateOf<String?>(null)

override fun onResume() {
    super.onResume()
    SP.invalidateRemoteCache()
    SettingsViewModel.instance?.refresh()
    Configs.voiceKeyword?.let {
        voiceKeywordState.value = it
        Configs.voiceKeyword = null  // consume
    }
}
```

Pass `voiceKeyword` and `onVoiceKeywordConsumed` to `PlayerScreen` -> `MainContent`.

#### 4. `PlayerScreen.kt` — Forward voice keyword

Add parameters:
```kotlin
fun PlayerScreen(
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
    ...
)
```

Pass them to `MainContent`.

#### 5. `MainContent.kt` — Handle voice keyword

Add parameters:
```kotlin
fun MainContent(
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
    ...
)
```

Add `LaunchedEffect` matching the pattern from `MainScreen.kt`:
```kotlin
LaunchedEffect(voiceKeyword, uiState) {
    if (voiceKeyword != null && uiState is MainUiState.Ready) {
        val channelList = filteredChannelGroupListProvider().channelList
        val matchChannel = channelList.firstOrNull {
            it.name.equals(voiceKeyword, ignoreCase = true) ||
            it.standardName.equals(voiceKeyword, ignoreCase = true)
        } ?: channelList.firstOrNull {
            it.name.contains(voiceKeyword, ignoreCase = true) ||
            it.standardName.contains(voiceKeyword, ignoreCase = true)
        }

        if (matchChannel != null) {
            mainContentState.changeCurrentChannel(matchChannel)
            Snackbar.show("已为您切换至：${matchChannel.name}")
        } else {
            Snackbar.show("未找到频道：$voiceKeyword", type = SnackbarType.ERROR)
        }
        onVoiceKeywordConsumed()
    }
}
```

This uses the existing `changeCurrentChannel()` which swaps the player URL in-place — no Activity restart.

#### 6. `MainActivity.kt` — SP-based keyword delivery (no change to onNewIntent)

In `onResume()`, read `Configs.voiceKeyword` as secondary source:
```kotlin
override fun onResume() {
    super.onResume()
    // Existing SharJeckOpen restart logic...
    // New: also check SP for voice keyword (from SharJeckOpenService)
    Configs.voiceKeyword?.let {
        voiceKeywordState.value = it
        Configs.voiceKeyword = null  // consume
    }
}
```

The existing `onNewIntent(intent)` path still works for direct intent delivery (fallback when no Activity was foreground).

### Edge cases

1. **Keyword consumed twice:** Both processes could read the same SP key. Solution: whoever reads first writes `null` back. Since `SP` writes are synchronous and `ContentObserver` is per-process, the foreground Activity will always consume first — the other process's `onResume` will find `null`.

2. **PlayerActivity not yet loaded (Loading state):** `LaunchedEffect` gates on `uiState is MainUiState.Ready`, same as `MainScreen.kt`. The keyword stays in state until the channel list is ready.

3. **App in background (neither Activity foreground):** `SharJeckOpenService` detects this and uses the existing `startActivity(MainActivity)` fallback with intent extra — no SP needed.

4. **Race between SP write and ContentObserver:** The foreground process's `onResume` is called when it's already active, so reading SP directly in `onResume` is sufficient. The `ContentObserver` path is for the case where the process is already running but not actively reading — it triggers a cache invalidation, and the next SP read picks up the keyword. For simplicity, we rely on `onResume` + direct read rather than adding a dedicated observer callback.

5. **SharJeckOpenService runs in default process:** It's not declared with `android:process`, so it runs in the default (main) process. Writing to `SP` via `DirectSPBackend` is local — no cross-process call needed from the service side. The `:player` process reads it via `RemoteSPBackend`.

### What stays unchanged

- `SharJeckOpenReceiver` — no change
- `SharJeckOpenUtils.registerLiveTvApp()` / `registerLiveTvReciver()` / `startAISpeech()` — no change
- `SharJeckOpenService` foreground notification — no change
- `MainScreen.kt` voice handling — stays as-is for MainActivity flow
- `AndroidManifest.xml` — no change (service/receiver declarations stay)

### Summary

| Where | Change |
|-------|--------|
| SharJeckOpenService | Write keyword to SP instead of always launching MainActivity; detect foreground Activity |
| Configs.kt | Add `voiceKeyword` SP property |
| PlayerActivity.kt | Read voice keyword from SP in `onResume`, pass to PlayerScreen |
| PlayerScreen.kt | Add `voiceKeyword` + `onVoiceKeywordConsumed` parameters |
| MainContent.kt | Add `voiceKeyword` + `onVoiceKeywordConsumed`; LaunchedEffect for channel matching |
| MainActivity.kt | Read voice keyword from SP in `onResume` as secondary source |

Total: ~6 files, ~50 lines of new code. No architectural change.