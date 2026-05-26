# IJK Component Crash Fix & Component Management Panel

**Date:** 2026-05-26
**Status:** Approved

## Problem

1. **IJK crashes after download**: `IjkVideoPlayer` calls `loadSoFiles()` multiple times — once in `ensureLoaded()`, once in `initialize()`, and again via `createIjkLibLoader()`. Double/triple `System.load()` of the same .so causes `UnsatisfiedLinkError`.
2. **Crashes when component not downloaded**: `play()`, `prepare()`, etc. access the `player` property before `initialize()` completes. When `ijkLibLoader` is null, this throws `UnsatisfiedLinkError` instead of showing the guidance card.
3. **No component deletion**: `NativeLibraryManager` has no `delete()` method. Users cannot remove downloaded components.
4. **Download UI is inline**: The download status/button is embedded in the player core selection screen. Need a dedicated panel for download/delete management.

## Root Cause Analysis

**Crash path when component not downloaded:**
1. User selects IJK as player core
2. `VideoPlayerState` creates `IjkVideoPlayer` and calls `initialize()` (async coroutine)
3. Before `initialize()` completes, `setDataSource()` / `play()` / `prepare()` are called
4. These methods access `player` property, which requires `ijkLibLoader != null`
5. `ijkLibLoader` is null → `UnsatisfiedLinkError` → uncaught crash

**Crash path after download:**
1. `ensureLoaded()` calls `loadSoFiles()` → `System.load()` (first load)
2. `initialize()` calls `loadSoFiles()` again → `System.load()` (second load, redundant)
3. `createIjkLibLoader()` creates an `IjkLibLoader` whose `loadLibrary()` calls `System.load()` (third load)
4. Repeated `System.load()` of the same library causes JVM errors

## Design

### 1. Fix IJK Loading Logic

**`IjkVideoPlayer.kt` changes:**

- Remove `loadSoFiles()` call from `initialize()` — `ensureLoaded()` already loads the .so files
- `createIjkLibLoader()` should NOT call `System.load()`. Since .so is already loaded into the process by `ensureLoaded()`, the `IjkLibLoader.loadLibrary()` only needs to verify the file exists (not load it again)
- Add `initialized` boolean flag: set to `true` only after `ensureLoaded()` succeeds
- All methods that access `player` (`play()`, `pause()`, `prepare()`, `stop()`, `release()`, `setDataSource()`, `setOption()`) must check `!initialized` and return early without touching `player`
- When `ensureLoaded()` fails, call `triggerComponentNotReady(NativeComponent.IJK)` instead of `triggerError()` — this ensures the `VideoPlayerComponentNotReady` guidance card is displayed

**`VLCVideoPlayer.kt` — same pattern applied:**

- Add `initialized` flag and guard all `player` access
- When loading fails, call `triggerComponentNotReady(NativeComponent.VLC)` instead of crashing

**`VideoPlayerState.onError` fix:**

- When `PlaybackException` has `COMPONENT_NOT_READY` error code, set `componentNotReady = e.component` instead of clearing it. This ensures the guidance card is shown.

### 2. NativeLibraryManager: Add delete()

```kotlin
fun delete(component: NativeComponent) {
    // 1. Delete the .so files from app data directory
    val abi = pickAbi(component)
    cleanComponentDir(component, abi)
    // 2. Reset loaded flag so next ensureLoaded() will re-download
    loadedFlags[component] = false
    // 3. Update state to NotDownloaded
    _componentStates[component] = ComponentState.NotDownloaded
}
```

The delete method:
- Removes downloaded .so files from `context.filesDir/components/{component}/{abi}/`
- Resets `loadedFlags[component] = false`
- Sets state to `ComponentState.NotDownloaded`
- Does NOT auto-switch player core (user can re-download or switch manually)

### 3. Settings Panel: Player Component Management

**Navigation:**
- Add new `SettingsSubCategories.VIDEO_PLAYER_COMPONENT` entry in `SettingsSubCategories`
- Add list item in `SettingsVideoPlayerScreen` pointing to the component management screen
- Create navigation route `SettingsRoute.VideoPlayerComponent`

**`SettingsVideoPlayerComponentScreen`:**
- LazyColumn showing VLC and IJK components (Media3 is built-in, excluded)
- Each component row shows:
  - Component name and description
  - Current download state (observed from `NativeLibraryManager.componentStates` Flow)
  - Action button based on state:
    - `NotDownloaded` → "Download" button
    - `Downloading(progress)` → LinearProgressIndicator with percentage
    - `Ready` → "Delete" button
    - `Error(msg)` → "Retry" button

**Delete guard:**
- When user taps "Delete" and the current player core is the same component, show a confirmation dialog warning that the component is in use
- The dialog lets the user confirm deletion anyway (no auto-switch)

**Layout:**
- TV-optimized: focusable items, `handleKeyEvents` for button interactions
- Consistent with existing settings screens (same card/spacing patterns)

## Files to Modify

| File | Change |
|------|--------|
| `IjkVideoPlayer.kt` | Remove duplicate loadSoFiles, add initialized guard, fix componentNotReady trigger |
| `VLCVideoPlayer.kt` | Add initialized guard, fix componentNotReady trigger |
| `NativeLibraryManager.kt` | Add `delete()` method |
| `VideoPlayerState.kt` | Fix `onError` to properly set `componentNotReady` |
| `SettingsSubCategories.kt` | Add `VIDEO_PLAYER_COMPONENT` entry |
| `SettingsVideoPlayerScreen.kt` | Add navigation item to component screen |
| `SettingsRoute.kt` | Add `VideoPlayerComponent` route |
| `SettingsNavGraph.kt` | Add navigation composable for component screen |
| New: `SettingsVideoPlayerComponentScreen.kt` | Component management screen |

## Success Criteria

1. Selecting IJK without downloaded components shows guidance card, no crash
2. Downloading IJK then using it as player core works without crash
3. Component management screen shows download/delete buttons per component
4. Deleting a component removes .so files and resets state
5. Re-downloading after deletion works correctly
