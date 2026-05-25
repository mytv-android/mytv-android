# Video Player UI Improvements Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix four UI/UX issues: VLC loading indicator not showing, remove buffering overlay, fix log ordering, and clear logs on app startup.

**Architecture:** Surgical changes to existing components - move VLC state collection into proper Compose scope, modify loading message logic to exclude buffering, remove incorrect list reversal, and add log clearing on app initialization.

**Tech Stack:** Kotlin, Jetpack Compose, Android Application lifecycle

---

## File Structure

### Files to Modify

1. **tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt**
   - Move `vlcLoadState` collection inside `key(state.instance)` block
   - Modify `videoPlayerLoadingMessage()` to return `null` for buffering states

2. **tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsLogScreen.kt**
   - Remove `.reversed()` from `itemsIndexed()` call

3. **core/data/src/main/java/top/yogiczy/mytv/core/data/utils/Logger.kt**
   - Add `clearHistory()` function to companion object

4. **tv/src/main/java/top/yogiczy/mytv/tv/MyTVApplication.kt**
   - Call `Logger.clearHistory()` in `onCreate()`

---

## Task 1: Fix VLC Loading Indicator Scope

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt:78-215`

**Goal:** Move `vlcLoadState` collection inside `key(state.instance)` block so it properly reconnects when player instance changes.

- [ ] **Step 1: Read current VideoPlayerScreen implementation**

```bash
# Verify current structure
cat tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt | grep -A 5 -B 5 "vlcLoadState"
```

Expected: See `vlcLoadState` at line 201, outside the `key(state.instance)` block

- [ ] **Step 2: Move vlcLoadState collection inside key block**

Locate the `key(state.instance)` block starting at line 78. After the WebView early return check (around line 112), add the `vlcLoadState` collection. Then move the `VideoPlayerScreenCover` call inside the key block before the closing brace.

The structure should be:
```kotlin
@Composable
fun VideoPlayerScreen(
    modifier: Modifier = Modifier,
    state: VideoPlayerState = rememberVideoPlayerState(),
    showMetadataProvider: () -> Boolean = { false },
    forceTextureView: Boolean = false,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    closeTempChannelScreen: () -> Unit = { },
    onSelect: () -> Unit = { },
    onLongSelect: () -> Unit = { },
) {
    key(state.instance){
        if (state.instance is WebViewVideoPlayer) {
            val context = LocalContext.current
            val isX5Available = com.tencent.smtt.sdk.QbSdk.canLoadX5(context)
            if (Configs.webViewCore == Configs.WebViewCore.X5 && !isX5Available){
                Configs.webViewCore = Configs.WebViewCore.SYSTEM
                Toast.makeText(
                    context,
                    context.getString(R.string.ui_x5_core_preload_not_supported),
                    Toast.LENGTH_LONG
                ).show()
                preInitX5Core(context)
            }
            when (Configs.webViewCore) {
                Configs.WebViewCore.SYSTEM -> {
                    WebViewScreen(
                        lineProvider = lineProvider,
                        state = state,
                        showMetadataProvider = showMetadataProvider,
                        closeTempChannelScreen = closeTempChannelScreen,
                    )
                }
                Configs.WebViewCore.X5 -> {
                    WebViewScreen_X5(
                        lineProvider = lineProvider,
                        state = state,
                        showMetadataProvider = showMetadataProvider,
                        closeTempChannelScreen = closeTempChannelScreen,
                        onSelect = onSelect,
                        onLongSelect = onLongSelect,
                    )
                } 
            }
            return
        }

        val vlcLoadState by VLCNativeLoader.state.collectAsState()

        val context = LocalContext.current
        val useTextureView = forceTextureView || Configs.videoPlayerRenderMode == Configs.VideoPlayerRenderMode.TEXTURE_VIEW
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val displayModeModifier = when (state.displayMode) {
                VideoPlayerDisplayMode.ORIGINAL -> Modifier.aspectRatio(state.aspectRatio)
                VideoPlayerDisplayMode.FILL -> Modifier.fillMaxSize()
                VideoPlayerDisplayMode.CROP -> Modifier
                    .fillMaxWidth()
                    .aspectRatio(state.aspectRatio)

                VideoPlayerDisplayMode.FOUR_THREE -> Modifier.aspectRatio(4f / 3)
                VideoPlayerDisplayMode.SIXTEEN_NINE -> Modifier.aspectRatio(16f / 9)
                VideoPlayerDisplayMode.WIDE -> Modifier.aspectRatio(2.35f / 1)
            }
            if(useTextureView){
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(displayModeModifier),
                    factory = { TextureView(context) },
                    update = { state.setVideoView(it) },
                )
            }else{
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(displayModeModifier),
                    factory = {
                        SurfaceView(context).apply {
                            // setZOrderMediaOverlay(true)
                            holder.setFormat(PixelFormat.TRANSLUCENT)
                        }
                    },
                    update = { state.setVideoView(it) },
                )
            }
            if (state.instance is Media3VideoPlayer || state.instance is IjkVideoPlayer) {
                val useSystemDefault = settingsVM.uiVideoPlayerSubtitle.useSystemDefault
                val isApplyEmbeddedStyles = settingsVM.uiVideoPlayerSubtitle.isApplyEmbeddedStyles
                val textSize = settingsVM.uiVideoPlayerSubtitle.textSize
                val style = settingsVM.uiVideoPlayerSubtitle.style
                val bottomPadding = settingsVM.uiVideoPlayerSubtitle.bottomPaddingFraction
                AndroidView(
                    factory = {
                        SubtitleView(context).apply {
                            if (useSystemDefault) {
                                setUserDefaultStyle()
                                setUserDefaultTextSize()
                            } else {
                                setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, textSize)
                                setStyle(style)
                            }
                            if (isApplyEmbeddedStyles) {
                                setApplyEmbeddedStyles(true)
                                setApplyEmbeddedFontSizes(true)
                            }else {
                                setApplyEmbeddedStyles(false)
                                setApplyEmbeddedFontSizes(false)
                            }
                            setBottomPaddingFraction(bottomPadding)
                        }
                    },
                    update = { subtitleView ->
                        state.instance.onCues { cues ->
                            subtitleView.setCues(cues)
                        }
                    },
                )
            }else if (state.instance is VLCVideoPlayer) {
                AndroidView(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxSize(),
                    factory = { SurfaceView(context).apply {
                        setZOrderMediaOverlay(true)
                        holder.setFormat(PixelFormat.TRANSLUCENT)
                    } },
                    update = { state.setSubtitleView(it) },
                )
            }
        }

        VideoPlayerScreenCover(
            showMetadataProvider = showMetadataProvider,
            metadataProvider = state::metadata,
            errorProvider = state::error,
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

- [ ] **Step 3: Verify the change compiles**

Run static check to ensure no compilation errors:

```bash
# This will be done by the static-check skill after file modification
echo "Static check will verify compilation"
```

Expected: No compilation errors, `vlcLoadState` is now properly scoped

- [ ] **Step 4: Commit the VLC indicator fix**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt
git commit -m "fix: move vlcLoadState collection inside key(state.instance) block

Ensures VLC loading progress indicator properly reconnects when player
instance changes. Previously the state collection was outside the key
block, preventing recomposition when switching to VLC player.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>"
```

---

## Task 2: Remove Buffering Indicator

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt:276-289`

**Goal:** Modify `videoPlayerLoadingMessage()` to return `null` for buffering states, hiding the "正在缓冲…" overlay during playback.

- [ ] **Step 1: Locate videoPlayerLoadingMessage function**

```bash
# Find the function
grep -n "private fun videoPlayerLoadingMessage" tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt
```

Expected: Function found around line 276

- [ ] **Step 2: Modify function to remove buffering messages**

Replace the `videoPlayerLoadingMessage()` function with:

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

Key changes:
- Line with `VLCNativeLoader.State.Ready`: change from `if (isBuffering) "正在缓冲…" else null` to just `null`
- Line with `null ->`: change from `if (isBuffering) "正在缓冲…" else null` to just `null`

- [ ] **Step 3: Verify the change compiles**

Run static check:

```bash
echo "Static check will verify compilation"
```

Expected: No compilation errors, function signature unchanged

- [ ] **Step 4: Commit the buffering indicator removal**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt
git commit -m "feat: remove buffering indicator during video playback

Hide the '正在缓冲…' overlay during playback buffering. VLC setup
messages (download/extract/loading) are still shown for first-time
setup. Internal buffering state is preserved for player logic.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>"
```

---

## Task 3: Fix Log Screen Ordering

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsLogScreen.kt:48`

**Goal:** Remove `.reversed()` to show newest logs at the top (fixing current display bug).

- [ ] **Step 1: Locate the reversed() call**

```bash
# Find the line
grep -n "itemsIndexed(logItems.reversed())" tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsLogScreen.kt
```

Expected: Found at line 48

- [ ] **Step 2: Remove .reversed() from itemsIndexed call**

Change line 48 from:
```kotlin
itemsIndexed(logItems.reversed()) { index, log ->
```

To:
```kotlin
itemsIndexed(logItems) { index, log ->
```

The complete context (lines 43-64):
```kotlin
SettingsCategoryScreen(
    modifier = modifier,
    header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_log)}") },
    onBackPressed = onBackPressed,
) { firstItemFocusRequester ->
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
}
```

- [ ] **Step 3: Verify the change compiles**

Run static check:

```bash
echo "Static check will verify compilation"
```

Expected: No compilation errors

- [ ] **Step 4: Commit the log ordering fix**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsLogScreen.kt
git commit -m "fix: show newest logs at top in settings screen

Remove incorrect .reversed() call. Logger.history already returns logs
sorted newest-first (sortedByDescending), so reversing was showing old
logs at top. Now newest logs appear at top as intended.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>"
```

---

## Task 4: Add Logger.clearHistory() Function

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/Logger.kt:54-131`

**Goal:** Add `clearHistory()` function to Logger companion object to clear both in-memory logs and cross-process log files.

- [ ] **Step 1: Locate Logger companion object**

```bash
# Find companion object
grep -n "companion object" core/data/src/main/java/top/yogiczy/mytv/core/data/utils/Logger.kt
```

Expected: Found at line 54

- [ ] **Step 2: Add clearHistory function to companion object**

Add the following function after the `addHistoryItem()` function (after line 93), before the `appendToLogFile()` function:

```kotlin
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
```

The complete companion object structure should be:
```kotlin
companion object {
    fun create(tag: String) = Logger(tag)

    private val _history = ArrayDeque<HistoryItem>()
    private val historyLock = Any()

    private val logFile by lazy {
        File(
            File(Globals.cacheDir, "logger_cross_process"),
            "history_${android.os.Process.myPid()}.jsonl"
        ).also { it.parentFile?.mkdirs() }
    }

    val history: List<HistoryItem>
        get() = synchronized(historyLock) {
            val mine = _history.toList()
            val fromOther = readCrossProcessHistory()
            val seen = mutableSetOf<String>()
            val result = mutableListOf<HistoryItem>()
            for (item in (mine + fromOther).sortedByDescending { it.time }) {
                val key = "${item.time}|${item.tag}|${item.message}"
                if (seen.add(key)) result.add(item)
            }
            result
        }

    fun addHistoryItem(item: HistoryItem) {
        synchronized(historyLock) {
            _history.addLast(item)
            while (_history.size > Constants.LOG_HISTORY_MAX_SIZE) {
                _history.removeFirst()
            }
        }
        appendToLogFile(item)
    }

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

    private fun appendToLogFile(item: HistoryItem) {
        try {
            val line = Globals.json.encodeToString(HistoryItem.serializer(), item)
            logFile.appendText("$line\n")
            if (logFile.length() > 200_000) {
                val lines = logFile.readLines().takeLast(Constants.LOG_HISTORY_MAX_SIZE)
                logFile.writeText(lines.joinToString("\n", postfix = "\n"))
            }
        } catch (_: Exception) { }
    }

    private fun readCrossProcessHistory(): List<HistoryItem> {
        val items = mutableListOf<HistoryItem>()
        try {
            val dir = logFile.parentFile ?: return items
            val myPid = android.os.Process.myPid()
            for (file in dir.listFiles()?.filter { it.name.startsWith("history_") } ?: emptyList()) {
                val pidStr = file.name.removePrefix("history_").removeSuffix(".jsonl")
                if (pidStr.toIntOrNull() == myPid) continue
                try {
                    val lines = file.readLines()
                    val recent = if (lines.size > Constants.LOG_HISTORY_MAX_SIZE)
                        lines.takeLast(Constants.LOG_HISTORY_MAX_SIZE) else lines
                    for (line in recent) {
                        if (line.isBlank()) continue
                        try { items.add(Globals.json.decodeFromString(HistoryItem.serializer(), line)) }
                        catch (_: Exception) { }
                    }
                } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
        return items
    }
}
```

- [ ] **Step 3: Verify the change compiles**

Run static check:

```bash
echo "Static check will verify compilation"
```

Expected: No compilation errors, new function accessible from companion object

- [ ] **Step 4: Commit the clearHistory function**

```bash
git add core/data/src/main/java/top/yogiczy/mytv/core/data/utils/Logger.kt
git commit -m "feat: add Logger.clearHistory() for startup log clearing

Add clearHistory() function to clear both in-memory logs and cross-
process log files. Thread-safe with synchronized block. Silently
handles file deletion errors.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>"
```

---

## Task 5: Call Logger.clearHistory() on App Startup

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/MyTVApplication.kt:43-60`

**Goal:** Call `Logger.clearHistory()` in `MyTVApplication.onCreate()` to clear logs on each app launch.

- [ ] **Step 1: Locate onCreate method**

```bash
# Find onCreate
grep -n "override fun onCreate()" tv/src/main/java/top/yogiczy/mytv/tv/MyTVApplication.kt
```

Expected: Found at line 43

- [ ] **Step 2: Add Logger.clearHistory() call after AppData.init()**

Modify the `onCreate()` method to add the `Logger.clearHistory()` call after `AppData.init(applicationContext)`:

```kotlin
override fun onCreate() {
    super.onCreate()

    targetPackageName = generatePackageName()

    // 进程隔离后，:player 进程不需要 Sentry session/crash handler（避免与主进程二次崩溃 race）；
    // 也不重启 BootReceiver 之类的主进程注册。AppData/UnsafeTrustManager/Coil 仍要跑（播放器自己读 SP、HTTPS）。
    val isMain = ProcessUtil.isMainProcess(applicationContext)
    if (isMain) {
        initSentry()
        crashHandle()
    }
    // QuickJSLoader.init() 已下沉到 JSEngine.createContext() 的 by lazy，
    // 没有 JS 解析需求的频道源不再付出 native .so 加载开销。
    AppData.init(applicationContext)

    // Clear logs on app startup for fresh session
    top.yogiczy.mytv.core.data.utils.Logger.clearHistory()

    UnsafeTrustManager.enableUnsafeTrustManager()
}
```

- [ ] **Step 3: Verify the change compiles**

Run static check:

```bash
echo "Static check will verify compilation"
```

Expected: No compilation errors, Logger.clearHistory() is called on app startup

- [ ] **Step 4: Commit the startup log clearing**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/MyTVApplication.kt
git commit -m "feat: clear logs on app startup for fresh session

Call Logger.clearHistory() in MyTVApplication.onCreate() to start each
app session with empty logs. Clears both in-memory logs and cross-
process log files from previous sessions.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>"
```

---

## Task 6: Final Verification

**Goal:** Run static checks on all modified files and verify the implementation is complete.

- [ ] **Step 1: Run static check on all modified files**

```bash
# This will be handled by the static-check skill
echo "Running static checks on all modified files"
```

Expected: No compilation errors across all modified files

- [ ] **Step 2: Verify all commits are present**

```bash
git log --oneline -5
```

Expected output should show 5 commits:
1. feat: clear logs on app startup for fresh session
2. feat: add Logger.clearHistory() for startup log clearing
3. fix: show newest logs at top in settings screen
4. feat: remove buffering indicator during video playback
5. fix: move vlcLoadState collection inside key(state.instance) block

- [ ] **Step 3: Review git diff summary**

```bash
git diff HEAD~5 --stat
```

Expected: Shows changes to exactly 4 files:
- VideoPlayerScreen.kt (VLC state + buffering message changes)
- SettingsLogScreen.kt (removed .reversed())
- Logger.kt (added clearHistory())
- MyTVApplication.kt (call clearHistory())

- [ ] **Step 4: Create summary of changes**

All tasks completed:
1. ✅ VLC loading indicator fix - moved state collection into key block
2. ✅ Buffering indicator removal - modified videoPlayerLoadingMessage()
3. ✅ Log ordering fix - removed .reversed()
4. ✅ Log clearing on startup - added clearHistory() and called it

---

## Manual Testing Checklist

After implementation, perform these manual tests:

### VLC Loading Indicator Test
1. Uninstall app to clear VLC cache
2. Install app and select VLC player in settings
3. Play any channel
4. **Expected:** See "正在下载 VLC 组件 X%" with progress
5. **Expected:** See "正在解压 VLC 组件…"
6. **Expected:** See "正在加载 VLC 组件…"
7. **Expected:** Indicator disappears when playback starts

### Buffering Indicator Test
1. Play a channel with VLC player
2. Simulate poor network or use slow stream
3. **Expected:** No "正在缓冲…" message appears
4. **Expected:** Video still buffers (playback pauses/resumes)

### Log Ordering Test
1. Open app and perform actions (switch channels, change settings)
2. Navigate to Settings > Log
3. **Expected:** Newest log entries at top
4. **Expected:** Timestamps decrease as you scroll down

### Log Clearing Test
1. Open app and generate logs
2. Navigate to Settings > Log and note entries
3. Close app completely (kill process)
4. Reopen app
5. Navigate to Settings > Log
6. **Expected:** All previous logs cleared
7. **Expected:** Only new logs from current session visible

---

## Rollback Instructions

If any issue is discovered:

**VLC indicator still not showing:**
```bash
git revert <commit-hash-of-vlc-fix>
```

**Buffering removal causes issues:**
```bash
git revert <commit-hash-of-buffering-removal>
```

**Log ordering is wrong:**
```bash
git revert <commit-hash-of-log-ordering-fix>
```

**Log clearing causes problems:**
```bash
git revert <commit-hash-of-log-clearing-call>
git revert <commit-hash-of-clearHistory-function>
```

---

## Notes

- All changes are backward compatible
- No database migrations required
- No user data affected (logs are ephemeral)
- Changes are minimal and surgical to reduce risk
- Internal player buffering logic unchanged
- Thread safety maintained with existing synchronization
