# IJK Component Crash Fix & Component Management Panel — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix IJK/VLC player crashes when native components are missing or loaded, and add a dedicated settings panel for downloading/deleting native player components.

**Architecture:** Add an `initialized` guard flag to `IjkVideoPlayer` and `VLCVideoPlayer` to prevent accessing the native player before async initialization completes. Add a `delete()` method to `NativeLibraryManager`. Wire the `COMPONENT_NOT_READY` error to show the guidance card. Create a new settings sub-screen for component management.

**Tech Stack:** Kotlin, Jetpack Compose, Kotlin Coroutines

---

### Task 1: Fix `VideoPlayerState.onError` to preserve `componentNotReady`

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt:192-196`

**Problem:** `VideoPlayerState.initialize()` registers an `onError` listener that always sets `componentNotReady = null`, which clears the guidance card state even for `COMPONENT_NOT_READY` errors.

- [ ] **Step 1: Edit the `onError` listener in `VideoPlayerState.initialize()`**

In `VideoPlayerState.kt`, change lines 192-196 from:

```kotlin
instance.onError { ex ->
    error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
        ?.apply { onErrorListeners.forEach { it.invoke() } }
    componentNotReady = null
}
```

to:

```kotlin
instance.onError { ex ->
    if (ex?.errorCode == VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode) {
        triggerComponentNotReady(NativeComponent.IJK)
    } else {
        error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
            ?.apply { onErrorListeners.forEach { it.invoke() } }
        componentNotReady = null
    }
}
```

Wait — the `onError` callback receives a `PlaybackException` which doesn't carry the `NativeComponent`. For IJK it's always `NativeComponent.IJK`, for VLC it's always `NativeComponent.VLC`. But `VideoPlayerState` doesn't know which player type it wraps. Better approach: **don't clear `componentNotReady` here at all**. Instead, only clear it in `triggerError(String)` and `triggerInit()`. The `triggerComponentNotReady(component)` method already sets `componentNotReady` correctly. The `onError` listener should preserve it when the error is `COMPONENT_NOT_READY`.

Actually, the cleanest fix: the `onError` listener should check if this is a `COMPONENT_NOT_READY` error and skip clearing `componentNotReady`:

```kotlin
instance.onError { ex ->
    error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
        ?.apply { onErrorListeners.forEach { it.invoke() } }
    if (ex?.errorCode != VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode) {
        componentNotReady = null
    }
}
```

This ensures the guidance card stays visible for `COMPONENT_NOT_READY` errors.

- [ ] **Step 2: Self-check**

Re-read the modified section and verify:
- `componentNotReady` is only cleared when `ex` is not `COMPONENT_NOT_READY`
- No import changes needed (all types already imported)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt
git commit -m "fix: preserve componentNotReady state for COMPONENT_NOT_READY errors"
```

---

### Task 2: Add `initialized` guard to `IjkVideoPlayer`

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`

**Problem:** Methods like `play()`, `prepare()`, `stop()` access the `player` property, which throws `UnsatisfiedLinkError` when `ijkLibLoader` is null (before `initialize()` completes). Also, `loadSoFiles()` is called redundantly.

- [ ] **Step 1: Add `initialized` field**

After line 53 (`private var initJob: Job? = null`), add:

```kotlin
private var initialized = false
```

- [ ] **Step 2: Fix `createIjkLibLoader()` — don't call `System.load()`**

Change lines 55-66 from:

```kotlin
private fun createIjkLibLoader(): IjkLibLoader {
    val abi = Build.SUPPORTED_ABIS.firstOrNull { it in NativeComponent.IJK.sha256ByAbi }
        ?: throw UnsatisfiedLinkError("No supported ABI for IJK")
    val abiDir = File(File(Globals.fileDir, NativeComponent.IJK.dirName), abi)
    return IjkLibLoader { libName ->
        val soFile = File(abiDir, "lib${libName}.so")
        if (!soFile.exists()) {
            throw UnsatisfiedLinkError("IJK native lib not found: $soFile")
        }
        System.load(soFile.absolutePath)
    }
}
```

to:

```kotlin
private fun createIjkLibLoader(): IjkLibLoader {
    val abi = Build.SUPPORTED_ABIS.firstOrNull { it in NativeComponent.IJK.sha256ByAbi }
        ?: throw UnsatisfiedLinkError("No supported ABI for IJK")
    val abiDir = File(File(Globals.fileDir, NativeComponent.IJK.dirName), abi)
    return IjkLibLoader { libName ->
        val soFile = File(abiDir, "lib${libName}.so")
        if (!soFile.exists()) {
            throw UnsatisfiedLinkError("IJK native lib not found: $soFile")
        }
        // .so already loaded by NativeLibraryManager.ensureLoaded() — just verify existence
    }
}
```

- [ ] **Step 3: Fix `player` property to be safe**

Change lines 68-70 from:

```kotlin
private var _player: IjkMediaPlayer? = null
private val player: IjkMediaPlayer
    get() = _player ?: IjkMediaPlayer(ijkLibLoader ?: throw UnsatisfiedLinkError("IJK native libs not loaded")).also { _player = it }
```

to:

```kotlin
private var _player: IjkMediaPlayer? = null
private val player: IjkMediaPlayer
    get() = _player ?: run {
        val loader = ijkLibLoader
        if (loader == null || !initialized) {
            logger.w("Player accessed before initialization completed")
            throw IllegalStateException("IJK player not initialized")
        }
        IjkMediaPlayer(loader).also { _player = it }
    }
```

- [ ] **Step 4: Fix `initialize()` — remove duplicate `loadSoFiles()`, set `initialized` flag**

Change lines 427-447 from:

```kotlin
override fun initialize() {
    super.initialize()
    if (initJob?.isActive == true) return
    initJob = coroutineScope.launch(Dispatchers.IO) {
        if (!NativeLibraryManager.ensureLoaded(NativeComponent.IJK)) {
            triggerError(PlaybackException.COMPONENT_NOT_READY)
            return@launch
        }
        if (!NativeLibraryManager.loadSoFiles(NativeComponent.IJK)) {
            triggerError(PlaybackException("IJK native libs load failed", 10099))
            return@launch
        }
        ijkLibLoader = createIjkLibLoader()
        withContext(Dispatchers.Main) {
            player.setOnPreparedListener(this@IjkVideoPlayer)
            player.setOnVideoSizeChangedListener(this@IjkVideoPlayer)
            player.setOnErrorListener(this@IjkVideoPlayer)
            player.setOnCompletionListener(this@IjkVideoPlayer)
        }
    }
}
```

to:

```kotlin
override fun initialize() {
    super.initialize()
    if (initJob?.isActive == true) return
    initJob = coroutineScope.launch(Dispatchers.IO) {
        if (!NativeLibraryManager.ensureLoaded(NativeComponent.IJK)) {
            triggerError(PlaybackException.COMPONENT_NOT_READY)
            return@launch
        }
        ijkLibLoader = createIjkLibLoader()
        initialized = true
        withContext(Dispatchers.Main) {
            player.setOnPreparedListener(this@IjkVideoPlayer)
            player.setOnVideoSizeChangedListener(this@IjkVideoPlayer)
            player.setOnErrorListener(this@IjkVideoPlayer)
            player.setOnCompletionListener(this@IjkVideoPlayer)
        }
    }
}
```

Key changes:
- Removed `loadSoFiles()` call (already done by `ensureLoaded()`)
- Set `initialized = true` after `createIjkLibLoader()` succeeds

- [ ] **Step 5: Guard all methods that access `player`**

Wrap the body of each method with an `if (!initialized) return` guard. Methods to guard:

**`prepare()` (line 243):** Add guard at the very start, before `super.prepare(line)`:

```kotlin
override fun prepare(line: ChannelLine) {
    if (!initialized) return
    super.prepare(line)
    ...
```

**`play()` (line 290):**

```kotlin
override fun play() {
    if (!initialized) return
    player.start()
}
```

**`pause()` (line 294):**

```kotlin
override fun pause() {
    if (!initialized) return
    player.pause()
}
```

**`seekTo()` (line 298):**

```kotlin
override fun seekTo(position: Long) {
    if (!initialized) return
    player.seekTo(position)
}
```

**`setSpeed()` (line 309):**

```kotlin
override fun setSpeed(speed: Float) {
    if (!initialized) return
    player.setSpeed(speed)
}
```

**`getSpeed()` (line 313):**

```kotlin
override fun getSpeed(): Float {
    if (!initialized) return 1f
    return player.getSpeed()
}
```

**`stop()` (line 317):**

```kotlin
override fun stop() {
    if (!initialized) {
        updateJob?.cancel()
        return
    }
    player.stop()
    updateJob?.cancel()
    super.stop()
}
```

**`selectVideoTrack()` (line 323):**

```kotlin
override fun selectVideoTrack(track: Metadata.Video?) {
    if (!initialized) return
    ...
```

**`selectAudioTrack()` (line 341):**

```kotlin
override fun selectAudioTrack(track: Metadata.Audio?) {
    if (!initialized) return
    ...
```

**`selectSubtitleTrack()` (line 360):**

```kotlin
override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
    if (!initialized) return
    ...
```

**`setVideoTextureView()` (line 399):** This sets up a listener. The listener callback accesses `player` so it needs to be guarded inside the callback, not in the setter. Change the `onSurfaceTextureAvailable` callback:

```kotlin
override fun onSurfaceTextureAvailable(
    surfaceTexture: SurfaceTexture,
    width: Int,
    height: Int
) {
    cacheSurfaceTexture = Surface(surfaceTexture)
    if (initialized) {
        player.setSurface(cacheSurfaceTexture)
    }
}
```

**`setupAsrPipelineIfNeeded()` (line 182):** Add guard before accessing `player`:

```kotlin
private fun setupAsrPipelineIfNeeded() {
    asrTapCollectJob?.cancel()
    ...
    _player?.setOnNativeAudioFrameListener(null)

    if (!initialized || !Configs.videoPlayerRealTimeASR) return
    ...
```

- [ ] **Step 6: Self-check**

Re-read the modified file and verify:
- `initialized` is only set to `true` in `initialize()` after successful loading
- Every method that accesses `player` has a guard
- `createIjkLibLoader()` no longer calls `System.load()`
- `loadSoFiles()` is no longer called redundantly
- `release()` still works correctly (it uses `_player` not `player`, so no guard needed)
- No compilation errors

- [ ] **Step 7: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt
git commit -m "fix: add initialized guard to IjkVideoPlayer, remove duplicate loadSoFiles"
```

---

### Task 3: Add `initialized` guard to `VLCVideoPlayer`

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt`

**Problem:** `VLCVideoPlayer` has the same vulnerability — `play()`, `prepare()` etc. can be called before `initialize()` completes.

Note: VLC is somewhat safer because `prepare()` already does `initJob?.join()` and checks `mediaPlayer == null`. But `play()` and other methods could still be called before init completes. The `initialized` guard provides defense-in-depth.

- [ ] **Step 1: Add `initialized` field**

After line 71 (`private var initJob: Job? = null`), add:

```kotlin
private var initialized = false
```

- [ ] **Step 2: Fix `initialize()` — remove duplicate `loadSoFiles()`, set `initialized` flag**

Change lines 73-89 from:

```kotlin
override fun initialize() {
    super.initialize()
    if (initJob?.isActive == true) return
    initJob = coroutineScope.launch(Dispatchers.IO) {
        if (!NativeLibraryManager.ensureLoaded(NativeComponent.VLC)) {
            triggerError(PlaybackException.COMPONENT_NOT_READY)
            return@launch
        }
        if (!NativeLibraryManager.loadSoFiles(NativeComponent.VLC)) {
            triggerError(PlaybackException("VLC native libs load failed", 10099))
            return@launch
        }
        withContext(Dispatchers.Main) {
            createLibVLC()
        }
    }
}
```

to:

```kotlin
override fun initialize() {
    super.initialize()
    if (initJob?.isActive == true) return
    initJob = coroutineScope.launch(Dispatchers.IO) {
        if (!NativeLibraryManager.ensureLoaded(NativeComponent.VLC)) {
            triggerError(PlaybackException.COMPONENT_NOT_READY)
            return@launch
        }
        withContext(Dispatchers.Main) {
            createLibVLC()
        }
        initialized = true
    }
}
```

- [ ] **Step 3: Guard `play()` and `setPlay()`**

Change `play()` (line 538):

```kotlin
override fun play() {
    if (!initialized) return
    setPlay()
}
```

Change `pause()` (line 542):

```kotlin
override fun pause() {
    if (!initialized) return
    val player = mediaPlayer
    ...
```

Change `stop()` (line 552):

```kotlin
override fun stop() {
    if (!initialized) return
    val player = mediaPlayer
    ...
```

Change `seekTo()` (line 562):

```kotlin
override fun seekTo(position: Long) {
    if (!initialized) return
    mediaPlayer?.let {
    ...
```

Change `setVolume()` (line 569):

```kotlin
override fun setVolume(volume: Float) {
    if (!initialized) return
    mediaPlayer?.let {
    ...
```

Change `getVolume()` (line 576):

```kotlin
override fun getVolume(): Float {
    if (!initialized) return 0f
    mediaPlayer?.let {
    ...
```

Change `setSpeed()` (line 584):

```kotlin
override fun setSpeed(speed: Float) {
    if (!initialized) return
    mediaPlayer?.let {
    ...
```

Change `getSpeed()` (line 591):

```kotlin
override fun getSpeed(): Float {
    if (!initialized) return 1f
    mediaPlayer?.let {
    ...
```

Guard `selectVideoTrack()`, `selectAudioTrack()`, `selectSubtitleTrack()` similarly with `if (!initialized) return`.

- [ ] **Step 4: Self-check**

Re-read the modified file and verify:
- `initialized` is only set to `true` after successful loading + `createLibVLC()`
- All methods that access `mediaPlayer` have guards
- `release()` still works (uses `val player = mediaPlayer` directly, no guard needed)
- `prepare()` already has `initJob?.join()` and null check, but guard doesn't hurt

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt
git commit -m "fix: add initialized guard to VLCVideoPlayer, remove duplicate loadSoFiles"
```

---

### Task 4: Add `delete()` method to `NativeLibraryManager`

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt`

- [ ] **Step 1: Add `delete()` method**

After the `download()` method (after line 167), add:

```kotlin
fun delete(component: NativeComponent) {
    val abi = try {
        pickAbi(component)
    } catch (_: Exception) {
        return
    }
    cleanComponentDir(component, abi)
    loadedFlags[component] = false
    setState(component, ComponentState.NotDownloaded)
    Log.i(TAG, "Deleted ${component.displayName}")
}
```

- [ ] **Step 2: Self-check**

Verify:
- `delete()` is not `suspend` (no download, just file deletion and state reset)
- `loadedFlags` is reset so next `ensureLoaded()` will re-download
- State is set to `NotDownloaded` so UI updates
- `pickAbi()` failure is handled gracefully

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt
git commit -m "feat: add delete() method to NativeLibraryManager for component removal"
```

---

### Task 5: Create `SettingsVideoPlayerComponentScreen`

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt`

This is a new settings sub-screen showing VLC and IJK components with download/delete buttons.

- [ ] **Step 1: Create the screen**

Create the file at `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsVideoPlayerComponentScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val coroutineScope = rememberCoroutineScope()

    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()

    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
    }

    var showDeleteDialog by remember { mutableStateOf<NativeComponent?>(null) }

    if (showDeleteDialog != null) {
        val component = showDeleteDialog!!
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text("确认删除") },
            text = {
                val currentCore = Configs.videoPlayerCore
                val isCurrentCore = (component == NativeComponent.VLC && currentCore == Configs.VideoPlayerCore.VLC) ||
                        (component == NativeComponent.IJK && currentCore == Configs.VideoPlayerCore.IJK)
                if (isCurrentCore) {
                    Text("${component.displayName}正在使用中，删除后播放视频将出现错误。确定要删除吗？")
                } else {
                    Text("确定要删除${component.displayName}吗？删除后可重新下载。")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        NativeLibraryManager.delete(component)
                        showDeleteDialog = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = null }) { Text("取消") }
            },
        )
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / 播放器组件管理") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            ComponentItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                component = NativeComponent.VLC,
                componentState = vlcState,
                description = stringResource(R.string.ui_video_player_core_vlc_desc),
                onDownload = {
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) {
                            NativeLibraryManager.download(NativeComponent.VLC)
                        }
                    }
                },
                onDelete = { showDeleteDialog = NativeComponent.VLC },
            )
        }

        item {
            ComponentItem(
                component = NativeComponent.IJK,
                componentState = ijkState,
                description = stringResource(R.string.ui_video_player_core_ijk_desc),
                onDownload = {
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) {
                            NativeLibraryManager.download(NativeComponent.IJK)
                        }
                    }
                },
                onDelete = { showDeleteDialog = NativeComponent.IJK },
            )
        }
    }
}

@Composable
private fun ComponentItem(
    modifier: Modifier = Modifier,
    component: NativeComponent,
    componentState: ComponentState,
    description: String,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    ListItem(
        modifier = modifier,
        headlineContent = { Text(component.displayName) },
        supportingContent = {
            Column {
                Text(description)
                Spacer(modifier = Modifier.height(4.dp))
                when (componentState) {
                    is ComponentState.NotDownloaded -> {
                        Row {
                            Text("未下载", style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                modifier = Modifier.handleKeyEvents(onSelect = { onDownload() }),
                                onClick = onDownload,
                            ) { Text("下载") }
                        }
                    }
                    is ComponentState.Downloading -> {
                        Text("下载中 ${(componentState.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(
                            progress = { componentState.progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                    is ComponentState.Verifying -> {
                        Text("校验中…", style = MaterialTheme.typography.bodySmall)
                    }
                    is ComponentState.Extracting -> {
                        Text("解压中…", style = MaterialTheme.typography.bodySmall)
                    }
                    is ComponentState.Ready -> {
                        Row {
                            Text("已就绪", style = MaterialTheme.typography.bodySmall)
                            Icon(Filled.CheckCircle, contentDescription = null, modifier = Modifier.padding(start = 4.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                modifier = Modifier.handleKeyEvents(onSelect = { onDelete() }),
                                onClick = onDelete,
                            ) { Text("删除") }
                        }
                    }
                    is ComponentState.Error -> {
                        Row {
                            Text("下载失败", style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.error))
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                modifier = Modifier.handleKeyEvents(onSelect = { onDownload() }),
                                onClick = onDownload,
                            ) { Text("重新下载") }
                        }
                    }
                }
            }
        },
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerComponentScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerComponentScreen()
    }
}
```

- [ ] **Step 2: Self-check**

Verify:
- All imports are correct
- `SettingsCategoryScreen` usage matches the pattern from other subcategory screens
- `handleKeyEvents` is used for TV remote support on buttons
- `focusRequester(firstItemFocusRequester)` is on the first item
- Delete confirmation dialog checks current player core
- `NativeLibraryManager.delete()` is called on IO dispatcher (it's not suspend, but defensive)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt
git commit -m "feat: create SettingsVideoPlayerComponentScreen for component management"
```

---

### Task 6: Wire navigation — add `VIDEO_PLAYER_COMPONENT` subcategory and route

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt` (add enum entry)
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsVideoPlayerScreen.kt` (add list item + callback)
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt` (add route + import)

- [ ] **Step 1: Add `VIDEO_PLAYER_COMPONENT` to `SettingsSubCategories` enum**

In `SettingsCategoriesScreen.kt`, add to the `SettingsSubCategories` enum (after `VIDEO_PLAYER_CORE`):

```kotlin
VIDEO_PLAYER_COMPONENT,
```

- [ ] **Step 2: Add list item in `SettingsVideoPlayerScreen`**

In `SettingsVideoPlayerScreen.kt`:

Add a new callback parameter to the composable signature:

```kotlin
toVideoPlayerComponentScreen: () -> Unit = {},
```

Add it after the `toVideoPlayerCoreScreen` parameter.

Add a new item after the "播放器内核" (player core) item (after the item at line 76):

```kotlin
item {
    SettingsListItem(
        headlineContent = "播放器组件管理",
        supportingContent = "下载或删除VLC/IJK播放器组件",
        onSelect = toVideoPlayerComponentScreen,
        link = true,
    )
}
```

- [ ] **Step 3: Add import and route in `SettingsScreen.kt`**

Add import at the top:

```kotlin
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerComponentScreen
```

In the `SettingsVideoPlayerScreen` composable block (around line 204), add the new callback:

```kotlin
toVideoPlayerComponentScreen = {
    navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_COMPONENT.name)
},
```

Add a new composable route (after the `VIDEO_PLAYER_CORE` route, around line 567):

```kotlin
composable(SettingsSubCategories.VIDEO_PLAYER_COMPONENT.name) {
    SettingsVideoPlayerComponentScreen(
        onBackPressed = { navController.navigateUp() },
    )
}
```

- [ ] **Step 4: Self-check**

Verify:
- `SettingsSubCategories.VIDEO_PLAYER_COMPONENT` is in the enum
- `SettingsVideoPlayerScreen` has the new list item with `link = true`
- `SettingsScreen.kt` has the import, callback wiring, and route composable
- Navigation follows the exact pattern used by other subcategories

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsVideoPlayerScreen.kt
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt
git commit -m "feat: wire navigation for player component management screen"
```

---

### Task 7: Final static check and commit

- [ ] **Step 1: Re-read all modified files and verify no compilation errors**

Check each file:
1. `VideoPlayerState.kt` — no unresolved references
2. `IjkVideoPlayer.kt` — `initialized` field used consistently, no missing imports
3. `VLCVideoPlayer.kt` — same checks
4. `NativeLibraryManager.kt` — `delete()` method signature correct
5. `SettingsVideoPlayerComponentScreen.kt` — all imports exist, `SettingsCategoryScreen` usage correct
6. `SettingsCategoriesScreen.kt` — enum entry added
7. `SettingsVideoPlayerScreen.kt` — callback added, list item added
8. `SettingsScreen.kt` — import added, callback wired, route added

- [ ] **Step 2: Verify `@Composable` context violations**

Ensure no non-composable context calls to composable functions. The new screen follows the same pattern as existing subcategory screens.

- [ ] **Step 3: Final commit if any fixups needed**

```bash
git add -A
git commit -m "fix: static check fixups"
```
