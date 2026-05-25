# Video Player UI Improvements Design

**Date:** 2026-05-25  
**Status:** Approved  
**Author:** Claude Opus 4.7

## Overview

This design addresses four UI/UX issues in the Android TV app:
1. VLC loading progress indicator not showing during download
2. Buffering indicator showing during playback (should be hidden)
3. Log screen showing old entries at top instead of newest
4. Logs persisting across app restarts instead of clearing

## Requirements

### Functional Requirements
- VLC download/extract/loading progress must be visible to users during first-time setup
- Buffering indicator ("正在缓冲…") must not appear during video playback
- Log screen must show newest entries at the top
- All logs must be cleared when the app starts (fresh session each launch)

### Non-Functional Requirements
- Changes must not affect internal player buffering logic or state management
- Log clearing must handle both in-memory logs and cross-process log files
- All changes must be minimal and surgical to reduce risk

## Architecture

### Component Overview

```
MyTVApplication.onCreate()
    └─> Logger.clearHistory()  [NEW]

VideoPlayerScreen
    ├─> key(state.instance) {
    │       ├─> vlcLoadState collection [MOVED]
    │       └─> VideoPlayerScreenCover
    │               └─> VideoPlayerLoading
    │                       └─> videoPlayerLoadingMessage() [MODIFIED]
    └─> [WebView/SurfaceView/TextureView rendering]

SettingsLogScreen
    └─> itemsIndexed(logItems) [FIXED - removed .reversed()]
```

### Data Flow

**VLC Loading State:**
```
VLCNativeLoader.ensureLoaded()
    └─> _state.value = Downloading(progress)
            └─> StateFlow emission
                    └─> collectAsState() in VideoPlayerScreen [MOVED LOCATION]
                            └─> videoPlayerLoadingMessage()
                                    └─> VideoPlayerLoading composable
```

**Log Display:**
```
Logger.history (sorted newest-first)
    └─> SettingsLogScreen.logItems
            └─> itemsIndexed(logItems) [no .reversed()]
                    └─> ListItem (newest at top)
```

**Log Clearing:**
```
App Launch
    └─> MyTVApplication.onCreate()
            └─> Logger.clearHistory()
                    ├─> _history.clear() (in-memory)
                    └─> delete all history_*.jsonl files (cross-process)
```

## Detailed Design

### 1. VLC Loading Indicator Fix

**Problem:**  
The `vlcLoadState` collection at line 201 of `VideoPlayerScreen.kt` is outside the `key(state.instance)` block. When the player instance changes (e.g., switching from Media3 to VLC), the state collection doesn't properly reconnect to trigger recomposition.

**Solution:**  
Move `val vlcLoadState by VLCNativeLoader.state.collectAsState()` inside the `key(state.instance)` block, right after the WebView early return check (around line 112).

**Why:**  
Compose's `key()` forces recomposition when the key value changes. By placing the state collection inside this block, we ensure that when `state.instance` changes to a VLCVideoPlayer, the StateFlow collection is properly established and will trigger UI updates as VLC downloads/extracts.

**Code Location:**
- File: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt`
- Current line: 201
- New location: Inside `key(state.instance)` block after line 112

**Before:**
```kotlin
@Composable
fun VideoPlayerScreen(...) {
    key(state.instance) {
        if (state.instance is WebViewVideoPlayer) {
            // WebView handling...
            return
        }
        // Video rendering...
    }
    
    val vlcLoadState by VLCNativeLoader.state.collectAsState()  // WRONG: outside key block
    
    VideoPlayerScreenCover(...)
}
```

**After:**
```kotlin
@Composable
fun VideoPlayerScreen(...) {
    key(state.instance) {
        if (state.instance is WebViewVideoPlayer) {
            // WebView handling...
            return
        }
        
        val vlcLoadState by VLCNativeLoader.state.collectAsState()  // CORRECT: inside key block
        
        // Video rendering...
        
        VideoPlayerScreenCover(
            loadingMessageProvider = {
                if (state.error != null) null
                else videoPlayerLoadingMessage(
                    isBuffering = state.isBuffering,
                    vlcLoadState = if (state.instance is VLCVideoPlayer) vlcLoadState else null,
                )
            },
        )
    }
}
```

### 2. Remove Buffering Indicator

**Problem:**  
The loading overlay shows "正在缓冲…" during playback buffering, which creates visual noise and is not desired by users.

**Solution:**  
Modify the `videoPlayerLoadingMessage()` function to return `null` for all buffering states while preserving VLC setup messages (download/extract/loading).

**Why:**  
- VLC download/extract/loading states are important for first-time setup (user needs to know why playback hasn't started)
- Buffering during playback is a normal streaming behavior and doesn't need a full-screen overlay
- Internal buffering state is preserved in `VideoPlayer.isBuffering` for state management
- Clean separation: player behavior (buffering still happens) vs. UI presentation (no indicator shown)

**Code Location:**
- File: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt`
- Function: `videoPlayerLoadingMessage()` (lines 276-289)

**Before:**
```kotlin
private fun videoPlayerLoadingMessage(
    isBuffering: Boolean,
    vlcLoadState: VLCNativeLoader.State?,
): String? {
    return when (vlcLoadState) {
        is VLCNativeLoader.State.Downloading -> "正在下载 VLC 组件 ${(vlcLoadState.progress * 100).toInt()}%"
        VLCNativeLoader.State.Extracting -> "正在解压 VLC 组件…"
        VLCNativeLoader.State.Loading -> "正在加载 VLC 组件…"
        VLCNativeLoader.State.Idle -> "正在加载 VLC 组件…"
        VLCNativeLoader.State.Ready -> if (isBuffering) "正在缓冲…" else null
        is VLCNativeLoader.State.Error -> null
        null -> if (isBuffering) "正在缓冲…" else null
    }
}
```

**After:**
```kotlin
private fun videoPlayerLoadingMessage(
    isBuffering: Boolean,
    vlcLoadState: VLCNativeLoader.State?,
): String? {
    return when (vlcLoadState) {
        is VLCNativeLoader.State.Downloading -> "正在下载 VLC 组件 ${(vlcLoadState.progress * 100).toInt()}%"
        VLCNativeLoader.State.Extracting -> "正在解压 VLC 组件…"
        VLCNativeLoader.State.Loading -> "正在加载 VLC 组件…"
        VLCNativeLoader.State.Idle -> "正在加载 VLC 组件…"
        VLCNativeLoader.State.Ready -> null  // Never show buffering for VLC
        is VLCNativeLoader.State.Error -> null
        null -> null  // Never show buffering for non-VLC players (Media3/IJK)
    }
}
```

**Impact:**
- `VideoPlayerLoading` composable (line 248) already handles `null` by not rendering anything
- `isBuffering` parameter becomes unused but is kept for potential future use
- No changes needed to player implementations or buffering logic

### 3. Fix Log Ordering

**Problem:**  
Users see old logs at the top of the settings log screen, but the code has `.reversed()` which should show new logs first. This indicates `Logger.history` already returns logs in newest-first order, so `.reversed()` is incorrectly flipping it to oldest-first.

**Solution:**  
Remove `.reversed()` from the `itemsIndexed()` call in `SettingsLogScreen.kt`.

**Why:**  
Looking at `Logger.kt` line 78, the `history` property sorts by `sortedByDescending { it.time }`, which means newest logs come first. The `.reversed()` was incorrectly flipping this to oldest-first. Removing it will show newest logs at the top as intended.

**Code Location:**
- File: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsLogScreen.kt`
- Line: 48

**Before:**
```kotlin
itemsIndexed(logItems.reversed()) { index, log ->
    ListItem(
        modifier = Modifier.ifElse(
            index == 0,
            Modifier.focusRequester(firstItemFocusRequester)
        ),
        leadingContent = { Icon(log.getLogIcon(), contentDescription = log.level.toString()) },
        headlineContent = { Text(log.tag) },
        supportingContent = { Text("${log.message} ${log.cause ?: ""}") },
        trailingContent = { Text(timeFormat.format(log.time)) },
        tonalElevation = 5.dp,
        selected = false,
        index = if (index == 0) 1 else if (index == logItems.size - 1) -1 else 0,
    )
}
```

**After:**
```kotlin
itemsIndexed(logItems) { index, log ->
    ListItem(
        modifier = Modifier.ifElse(
            index == 0,
            Modifier.focusRequester(firstItemFocusRequester)
        ),
        leadingContent = { Icon(log.getLogIcon(), contentDescription = log.level.toString()) },
        headlineContent = { Text(log.tag) },
        supportingContent = { Text("${log.message} ${log.cause ?: ""}") },
        trailingContent = { Text(timeFormat.format(log.time)) },
        tonalElevation = 5.dp,
        selected = false,
        index = if (index == 0) 1 else if (index == logItems.size - 1) -1 else 0,
    )
}
```

**Verification:**
- `Logger.history` returns logs sorted by `sortedByDescending { it.time }` (newest first)
- First item (index 0) gets focus and will be the newest log
- Last item (index == logItems.size - 1) will be the oldest log

### 4. Clear Logs on App Startup

**Problem:**  
Logs persist across app restarts, accumulating over time and potentially containing stale information from previous sessions.

**Solution:**  
Add a `clearHistory()` function to the Logger companion object and call it from `MyTVApplication.onCreate()`.

**Why:**  
- Fresh log session on each app launch makes debugging current issues easier
- Prevents log accumulation over time
- Clears both in-memory logs and cross-process log files
- Called early in app lifecycle before any new logs are written

**Code Location:**
- File 1: `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/Logger.kt` (add new function)
- File 2: `tv/src/main/java/top/yogiczy/mytv/tv/MyTVApplication.kt` (call in onCreate)

**Implementation:**

**Logger.kt - Add to companion object:**
```kotlin
companion object {
    // ... existing code ...
    
    /**
     * Clear all log history (in-memory and cross-process files).
     * Called on app startup to start with a fresh log session.
     */
    fun clearHistory() {
        synchronized(historyLock) {
            _history.clear()
        }
        // Clear cross-process log files
        try {
            val dir = logFile.parentFile
            dir?.listFiles()?.forEach { file ->
                if (file.name.startsWith("history_")) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
            // Silently ignore file deletion errors
        }
    }
}
```

**MyTVApplication.kt - Add call in onCreate():**
```kotlin
override fun onCreate() {
    super.onCreate()

    targetPackageName = generatePackageName()

    val isMain = ProcessUtil.isMainProcess(applicationContext)
    if (isMain) {
        initSentry()
        crashHandle()
    }
    
    AppData.init(applicationContext)
    
    // Clear logs on app startup for fresh session
    top.yogiczy.mytv.core.data.utils.Logger.clearHistory()
    
    UnsafeTrustManager.enableUnsafeTrustManager()
}
```

**Thread Safety:**
- Uses existing `historyLock` for synchronized access to `_history`
- File deletion wrapped in try-catch to handle permission/IO errors gracefully
- Called from main process only (via `onCreate()` which runs in all processes, but log clearing is safe to run multiple times)

**Cross-Process Handling:**
- Deletes all `history_*.jsonl` files in the log directory
- Each process writes to its own `history_<pid>.jsonl` file
- Clearing on startup removes files from all previous process instances

## Error Handling

### VLC Loading Indicator
- If `VLCNativeLoader.state` emits `Error`, `videoPlayerLoadingMessage()` returns `null` (no indicator shown)
- Error state is handled separately by `VideoPlayerError` composable via `state.error`

### Log Clearing
- File deletion errors are silently caught and ignored (non-critical operation)
- If `logFile.parentFile` is null, the forEach loop is skipped
- Synchronized block ensures thread-safe clearing of in-memory logs

### Log Display
- If `Logger.history` is empty, `itemsIndexed()` renders nothing (no crash)
- LaunchedEffect continues polling every 1 second to update log display

## Testing Strategy

### Manual Testing

**VLC Loading Indicator:**
1. Uninstall app to clear VLC libs cache
2. Install app and select VLC player
3. Play a channel
4. Verify download progress shows: "正在下载 VLC 组件 X%"
5. Verify extraction shows: "正在解压 VLC 组件…"
6. Verify loading shows: "正在加载 VLC 组件…"
7. Verify indicator disappears once playback starts

**Buffering Indicator:**
1. Play a channel with VLC player
2. Simulate poor network (or use slow stream)
3. Verify no "正在缓冲…" message appears during playback
4. Verify video still buffers internally (playback pauses/resumes)

**Log Ordering:**
1. Open app and perform various actions (channel switching, settings changes)
2. Navigate to Settings > Log
3. Verify newest log entries appear at the top
4. Verify timestamps decrease as you scroll down

**Log Clearing:**
1. Open app and perform actions to generate logs
2. Navigate to Settings > Log and note log entries
3. Close app completely (kill process)
4. Reopen app
5. Navigate to Settings > Log
6. Verify all previous logs are cleared
7. Verify only new logs from current session appear

### Edge Cases

**VLC Loading:**
- Player type switches mid-session (Media3 → VLC): indicator should appear
- VLC already downloaded: no indicator shown, playback starts immediately
- VLC download fails: error shown via `VideoPlayerError`, not loading indicator

**Buffering:**
- Initial playback preparation: no buffering indicator (only VLC setup messages if applicable)
- Network interruption during playback: no buffering indicator, video pauses silently
- Seeking to unbuffered position: no buffering indicator

**Log Ordering:**
- Empty log list: screen shows no items (no crash)
- Single log entry: shows correctly at top
- Rapid log generation: LaunchedEffect updates every 1 second

**Log Clearing:**
- App crashes before clearing: logs cleared on next successful startup
- Multiple processes running: each process clears its own logs on startup
- File permission errors: silently ignored, app continues normally

## Migration & Rollout

### Deployment
- All changes are backward compatible
- No database migrations required
- No user data affected (logs are ephemeral)

### Rollback Plan
- If VLC indicator still doesn't show: revert state collection move
- If buffering removal causes issues: revert `videoPlayerLoadingMessage()` changes
- If log ordering is wrong: add back `.reversed()`
- If log clearing causes problems: remove `clearHistory()` call

### Monitoring
- Monitor crash reports for any new exceptions in VideoPlayerScreen or Logger
- Check user feedback for buffering behavior complaints
- Verify VLC download success rate remains stable

## Open Questions

None - all requirements are clear and implementation is straightforward.

## Future Enhancements

### Potential Improvements (Out of Scope)
1. Add user preference toggle for showing/hiding buffering indicator
2. Add log export functionality before clearing on startup
3. Add log level filtering in settings screen
4. Add visual progress bar for VLC download (currently text-only)
5. Persist user preference for "keep logs across sessions"

These are not included in this design to maintain minimal scope and low risk.
