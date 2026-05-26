# Native Component Download & Verification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Create a unified NativeLibraryManager for VLC and IJK .so download/verification, add settings UI for manual download, and show a guidance card in the player when components are missing.

**Architecture:** Replace the per-component VLCNativeLoader pattern with a unified NativeLibraryManager singleton that handles download, SHA-256 verification, extraction, and System.load for all native components. IJK .so files move from APK-bundled to Gitee-downloaded. Settings screen gets download status/buttons. Player screen gets a component-not-ready guidance card.

**Tech Stack:** Kotlin, Jetpack Compose, Kotlin Coroutines (StateFlow, Mutex), Apache Commons Compress (tar.bz2), HttpURLConnection, System.load()

---

## File Structure

### New files
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt` — unified download/verify/extract/load manager + NativeComponent enum + ComponentState sealed class
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt` — guidance card composable shown when component is missing

### Modified files
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCNativeLoader.kt` — delegate to NativeLibraryManager, keep State class for backward compat
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt:73-85` — use NativeLibraryManager.ensureLoaded(VLC) + trigger COMPONENT_NOT_READY error
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt:407-413,48-50` — add ensureLoaded check before creating IjkMediaPlayer, use custom IjkLibLoader
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerCoreScreen.kt` — add download status and buttons per player option
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt:114,210,218-244,276-289` — use NativeLibraryManager state, add component-not-ready card
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerError.kt:73-114` — add COMPONENT_NOT_READY error code description
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt:952-958` — add COMPONENT_NOT_READY PlaybackException
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt:167-169,181-183` — store component info with error for UI
- `tv/build.gradle.kts:108-123` — add IJK .so to jniLibs.excludes
- `ijkplayer-java/jniLibs/` — remove .so files (downloaded at runtime instead)
- `extract_native_libs.py` — extend to package IJK .so archives

---

### Task 1: Create NativeLibraryManager

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt`

- [ ] **Step 1: Write NativeLibraryManager.kt**

This file contains:
1. `NativeComponent` enum — defines each downloadable component (VLC, IJK) with its display name, version, target directory, .so file list (in load order), SHA-256 hashes per ABI, and URL template
2. `ComponentState` sealed class — NotDownloaded, Downloading(progress), Verifying, Extracting, Ready, Error(message)
3. `NativeLibraryManager` object — the unified manager

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class NativeComponent(
    val displayName: String,
    val version: String,
    val dirName: String,
    val soFiles: List<String>,
    val sha256ByAbi: Map<String, String>,
    val urlPrefix: String,
) {
    VLC(
        displayName = "VLC播放组件",
        version = "3.7.0",
        dirName = "vlc_libs",
        soFiles = listOf("libvlc.so", "libvlcjni.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "a8d8928cd8c4908e0a9a2279ad0199ea5f7f820c0cb82841cc279997e61fc4fc",
            "armeabi-v7a" to "8d65439c439a3a3ede98f5a8bfd8fc5db55284bb4be8dabe0b7f21bf2b73956d",
            "x86" to "0995b12841eb0c8d5bff724dc5b685ded80d58d66dcd59ebf964a12e9a6e61c7",
            "x86_64" to "5865318db587041b7f48e065a4e861aa1e6d0c044981820565e77cd8374c46fc",
        ),
        urlPrefix = "vlc-libs",
    ),
    IJK(
        displayName = "IJK播放组件",
        version = "0.8.8",
        dirName = "ijk_libs",
        soFiles = listOf("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so"),
        sha256ByAbi = mapOf(
            // Placeholder hashes — will be updated after building IJK archives
            "arm64-v8a" to "PLACEHOLDER_ARM64",
            "armeabi-v7a" to "PLACEHOLDER_ARMV7",
            "x86" to "PLACEHOLDER_X86",
            "x86_64" to "PLACEHOLDER_X86_64",
        ),
        urlPrefix = "ijk-libs",
    );
}

sealed class ComponentState {
    data object NotDownloaded : ComponentState()
    data class Downloading(val progress: Float) : ComponentState()
    data object Verifying : ComponentState()
    data object Extracting : ComponentState()
    data object Ready : ComponentState()
    data class Error(val message: String) : ComponentState()
}

object NativeLibraryManager {
    private const val TAG = "NativeLibraryManager"

    private val states = mutableMapOf<NativeComponent, MutableStateFlow<ComponentState>>()
    private val loaded = mutableMapOf<NativeComponent, Boolean>()
    private val mutexes = mutableMapOf<NativeComponent, Mutex>()

    fun state(component: NativeComponent): StateFlow<ComponentState> =
        getOrCreateStateFlow(component).asStateFlow()

    fun isLoaded(component: NativeComponent): Boolean =
        loaded[component] == true

    fun currentState(component: NativeComponent): ComponentState =
        getOrCreateStateFlow(component).value

    private fun getOrCreateStateFlow(component: NativeComponent): MutableStateFlow<ComponentState> =
        states.getOrPut(component) { MutableStateFlow(ComponentState.NotDownloaded) }

    private fun getOrCreateMutex(component: NativeComponent): Mutex =
        mutexes.getOrPut(component) { Mutex() }

    private fun pickAbi(component: NativeComponent): String {
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            if (abi in component.sha256ByAbi) return abi
        }
        error("No supported ABI for ${component.name}: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    private fun urlFor(component: NativeComponent, abi: String): String =
        "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "${component.urlPrefix}-v${component.version}/${component.urlPrefix}-${component.version}-$abi.tar.bz2"

    private fun baseDir(component: NativeComponent): File =
        File(Globals.fileDir, component.dirName)

    suspend fun ensureLoaded(component: NativeComponent): Boolean =
        getOrCreateMutex(component).withLock {
            if (loaded[component] == true) return@withLock true
            val _state = getOrCreateStateFlow(component)

            try {
                val abi = pickAbi(component)
                val abiDir = File(baseDir(component), abi)

                // Check if .so files exist
                val allExist = component.soFiles.all { File(abiDir, it).exists() }
                if (!allExist) {
                    downloadAndExtract(component, abi, abiDir)
                }

                // Re-check after download/extract
                if (!component.soFiles.all { File(abiDir, it).exists() }) {
                    throw IllegalStateException("Libs missing after extract: $abiDir")
                }

                _state.value = ComponentState.Ready
                loaded[component] = true
                Log.i(TAG, "Loaded ${component.displayName} native libs from $abiDir")
                true
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to load ${component.displayName}: ${e.message}", e)
                _state.value = ComponentState.Error(e.message ?: "Unknown error")
                // Delete corrupted files so user can retry
                cleanComponentDir(component)
                false
            }
        }

    suspend fun download(component: NativeComponent): Boolean =
        getOrCreateMutex(component).withLock {
            val _state = getOrCreateStateFlow(component)
            try {
                val abi = pickAbi(component)
                val abiDir = File(baseDir(component), abi)
                // Always delete existing files before re-download
                if (abiDir.exists()) abiDir.deleteRecursively()
                downloadAndExtract(component, abi, abiDir)

                if (!component.soFiles.all { File(abiDir, it).exists() }) {
                    throw IllegalStateException("Libs missing after extract: $abiDir")
                }

                _state.value = ComponentState.Ready
                loaded[component] = true
                Log.i(TAG, "Downloaded ${component.displayName} native libs from Gitee")
                true
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to download ${component.displayName}: ${e.message}", e)
                _state.value = ComponentState.Error(e.message ?: "Unknown error")
                cleanComponentDir(component)
                false
            }
        }

    fun loadSoFiles(component: NativeComponent): Boolean {
        val _state = getOrCreateStateFlow(component)
        try {
            val abi = pickAbi(component)
            val abiDir = File(baseDir(component), abi)
            _state.value = ComponentState.Extracting // reuse Extracting state for "Loading"
            for (so in component.soFiles) {
                System.load(File(abiDir, so).absolutePath)
            }
            _state.value = ComponentState.Ready
            loaded[component] = true
            Log.i(TAG, "Loaded ${component.displayName} .so files from $abiDir")
            return true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load ${component.displayName} .so: ${e.message}", e)
            _state.value = ComponentState.Error(e.message ?: "Unknown error")
            cleanComponentDir(component)
            return false
        }
    }

    fun checkStatus(component: NativeComponent): ComponentState {
        val _state = getOrCreateStateFlow(component)
        if (loaded[component] == true) {
            _state.value = ComponentState.Ready
            return ComponentState.Ready
        }
        val abi = try { pickAbi(component) } catch (_: Exception) {
            _state.value = ComponentState.NotDownloaded
            return ComponentState.NotDownloaded
        }
        val abiDir = File(baseDir(component), abi)
        val allExist = component.soFiles.all { File(abiDir, it).exists() }
        val newState = if (allExist) ComponentState.Ready else ComponentState.NotDownloaded
        _state.value = newState
        return newState
    }

    private fun cleanComponentDir(component: NativeComponent) {
        try {
            val abi = pickAbi(component)
            val abiDir = File(baseDir(component), abi)
            if (abiDir.exists()) abiDir.deleteRecursively()
        } catch (_: Exception) {}
    }

    private suspend fun downloadAndExtract(component: NativeComponent, abi: String, abiDir: File) =
        withContext(Dispatchers.IO) {
            val _state = getOrCreateStateFlow(component)
            baseDir(component).mkdirs()
            val tmp = File(baseDir(component), "$abi.tar.bz2.tmp")
            try {
                _state.value = ComponentState.Downloading(0f)
                downloadFile(urlFor(component, abi), tmp) { p ->
                    _state.value = ComponentState.Downloading(p)
                }

                _state.value = ComponentState.Verifying
                val expected = component.sha256ByAbi[abi]
                    ?: throw IllegalStateException("No SHA256 entry for $abi")
                val actual = sha256(tmp)
                if (!actual.equals(expected, ignoreCase = true)) {
                    // Delete the bad archive so user can retry
                    tmp.delete()
                    throw IllegalStateException(
                        "SHA256 mismatch for $abi: expected=$expected actual=$actual"
                    )
                }

                _state.value = ComponentState.Extracting
                if (abiDir.exists()) abiDir.deleteRecursively()
                extractTarBz2(tmp, baseDir(component))
            } finally {
                tmp.delete()
            }
        }

    private fun downloadFile(urlStr: String, dest: File, onProgress: (Float) -> Unit) {
        var connection: HttpURLConnection? = null
        var redirectCount = 0
        var currentUrl = urlStr
        while (redirectCount < 5) {
            connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = false
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == 307
            ) {
                val location = connection.getHeaderField("Location") ?: break
                connection.disconnect()
                currentUrl = location
                redirectCount++
                continue
            }
            break
        }
        connection ?: throw Exception("Failed to establish connection")

        val totalSize = connection.contentLengthLong.coerceAtLeast(1L)
        connection.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(8192)
                var totalRead = 0L
                var n: Int
                while (input.read(buf).also { n = it } != -1) {
                    output.write(buf, 0, n)
                    totalRead += n
                    onProgress((totalRead.toFloat() / totalSize).coerceIn(0f, 1f))
                }
            }
        }
        connection.disconnect()
    }

    private fun extractTarBz2(archive: File, destDir: File) {
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                val outputFile = File(destDir, entry.name)
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { fos ->
                        val buf = ByteArray(8192)
                        var n: Int
                        while (tis.read(buf).also { n = it } != -1) {
                            fos.write(buf, 0, n)
                        }
                    }
                }
                entry = tis.nextTarEntry
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(1 shl 16)
            var n: Int
            while (fis.read(buf).also { n = it } != -1) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
```

- [ ] **Step 2: Self-check — verify no compilation errors**

Re-read the file and check:
- All imports resolve (kotlinx.coroutines.*, org.apache.commons.compress.*, top.yogiczy.mytv.core.data.utils.Globals, java.io.*, java.net.*, java.security.MessageDigest)
- NativeComponent enum: each entry has all required properties
- ComponentState sealed class: all subclasses defined
- NativeLibraryManager: all methods reference correct types
- No `PLACEHOLDER` hashes in non-IJK entries (IJK placeholders are expected until archives are built)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt
git commit -m "feat: add NativeLibraryManager for unified native component download/verification"
```

---

### Task 2: Refactor VLCNativeLoader to delegate to NativeLibraryManager

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCNativeLoader.kt`

- [ ] **Step 1: Rewrite VLCNativeLoader as a thin delegate**

Replace the entire VLCNativeLoader with a thin wrapper that delegates to NativeLibraryManager but keeps the same public API (especially `State` and `state` and `ensureLoaded` and `isLoaded`) so existing code in VLCVideoPlayer and VideoPlayerScreen continues to work.

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import kotlinx.coroutines.flow.StateFlow

object VLCNativeLoader {
    sealed class State {
        data object Idle : State()
        data class Downloading(val progress: Float) : State()
        data object Extracting : State()
        data object Loading : State()
        data object Ready : State()
        data class Error(val message: String) : State()
    }

    private val _stateFlow = kotlinx.coroutines.flow.MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _stateFlow

    fun isLoaded(): Boolean = NativeLibraryManager.isLoaded(NativeComponent.VLC)

    suspend fun ensureLoaded(): Boolean {
        // Bridge NativeLibraryManager state to VLCNativeLoader.State for backward compat
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            NativeLibraryManager.state(NativeComponent.VLC).collect { cs ->
                _stateFlow.value = when (cs) {
                    is ComponentState.NotDownloaded -> State.Idle
                    is ComponentState.Downloading -> State.Downloading(cs.progress)
                    is ComponentState.Verifying -> State.Extracting
                    is ComponentState.Extracting -> State.Extracting
                    is ComponentState.Ready -> State.Ready
                    is ComponentState.Error -> State.Error(cs.message)
                }
            }
        }
        val result = NativeLibraryManager.ensureLoaded(NativeComponent.VLC)
        if (result) {
            NativeLibraryManager.loadSoFiles(NativeComponent.VLC)
        }
        return result
    }
}
```

Wait — the state bridging with a coroutine launch is messy. A simpler approach: just map the state inline wherever it's consumed. Let me simplify:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

object VLCNativeLoader {
    sealed class State {
        data object Idle : State()
        data class Downloading(val progress: Float) : State()
        data object Extracting : State()
        data object Loading : State()
        data object Ready : State()
        data class Error(val message: String) : State()
    }

    val state: StateFlow<State> =
        kotlinx.coroutines.flow.MutableStateFlow<State>(State.Idle).also { flow ->
            // We'll update this in ensureLoaded; for now it's a bridge
        }

    fun isLoaded(): Boolean = NativeLibraryManager.isLoaded(NativeComponent.VLC)

    suspend fun ensureLoaded(): Boolean {
        val result = NativeLibraryManager.ensureLoaded(NativeComponent.VLC)
        if (result) {
            NativeLibraryManager.loadSoFiles(NativeComponent.VLC)
        }
        return result
    }
}
```

Actually, the cleanest approach is to make VLCNativeLoader.state directly map from NativeLibraryManager.state. But StateFlow.map returns Flow, not StateFlow. The simplest backward-compatible approach: keep VLCNativeLoader.State for the VideoPlayerScreen's `videoPlayerLoadingMessage`, but have it read from NativeLibraryManager directly. This will be handled in Task 5 when we modify VideoPlayerScreen.

For now, make VLCNativeLoader a minimal delegate:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

object VLCNativeLoader {
    fun isLoaded(): Boolean = NativeLibraryManager.isLoaded(NativeComponent.VLC)

    suspend fun ensureLoaded(): Boolean {
        val result = NativeLibraryManager.ensureLoaded(NativeComponent.VLC)
        if (result) {
            NativeLibraryManager.loadSoFiles(NativeComponent.VLC)
        }
        return result
    }
}
```

The `State` sealed class and `state` StateFlow will be removed from VLCNativeLoader. The VideoPlayerScreen will be updated in Task 5 to use NativeLibraryManager.state(NativeComponent.VLC) directly.

- [ ] **Step 2: Self-check**

- VLCNativeLoader.ensureLoaded() still returns Boolean
- VLCNativeLoader.isLoaded() still returns Boolean
- NativeComponent.VLC is referenced correctly
- No dangling references to VLCNativeLoader.State or VLCNativeLoader.state (will be removed in Task 5)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCNativeLoader.kt
git commit -m "refactor: VLCNativeLoader delegates to NativeLibraryManager"
```

---

### Task 3: Add COMPONENT_NOT_READY error to VideoPlayer

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt:952-958`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt:167-169,181-183`

- [ ] **Step 1: Add COMPONENT_NOT_READY to PlaybackException companion**

In `VideoPlayer.kt`, add to the `PlaybackException` companion object:

```kotlin
companion object {
    val UNSUPPORTED_TYPE = PlaybackException("ERROR_UNSUPPORTED_TYPE", 10002)
    val LOAD_TIMEOUT = PlaybackException("ERROR_LOAD_TIMEOUT", 10003)
    val COMPONENT_NOT_READY = PlaybackException("ERROR_COMPONENT_NOT_READY", 10004)
}
```

- [ ] **Step 2: Add componentNotReady field to VideoPlayerState**

In `VideoPlayerState.kt`, add a field to track which component is not ready:

After `var error by mutableStateOf<String?>(null)` (line 40), add:

```kotlin
var componentNotReady by mutableStateOf<NativeComponent?>(null)
```

Add import: `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent`

In `triggerError` (line 167-169), clear componentNotReady for non-component errors:

```kotlin
fun triggerError(error: String) {
    this.error = error
    this.componentNotReady = null
    onErrorListeners.forEach { it.invoke() }
}
```

Add a new method:

```kotlin
fun triggerComponentNotReady(component: NativeComponent) {
    this.error = "${VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCodeName}(${VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode})"
    this.componentNotReady = component
    onErrorListeners.forEach { it.invoke() }
}
```

In the `initialize()` method's `instance.onError` listener (line 181-183), also clear componentNotReady:

```kotlin
instance.onError { ex ->
    error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
        ?.apply {
            componentNotReady = null
            onErrorListeners.forEach { it.invoke() }
        }
}
```

- [ ] **Step 3: Self-check**

- `PlaybackException.COMPONENT_NOT_READY` is defined with errorCodeName="ERROR_COMPONENT_NOT_READY" and errorCode=10004
- `VideoPlayerState.componentNotReady` is a `MutableState<NativeComponent?>`
- `triggerComponentNotReady()` sets both `error` and `componentNotReady`
- `triggerError()` clears `componentNotReady`
- `instance.onError` listener clears `componentNotReady`

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt
git commit -m "feat: add COMPONENT_NOT_READY error type for missing native components"
```

---

### Task 4: Modify VLCVideoPlayer to use NativeLibraryManager and trigger COMPONENT_NOT_READY

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt:73-85`

- [ ] **Step 1: Update VLCVideoPlayer.initialize()**

Replace the current initialize() method (lines 73-85):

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

Add import: `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager` and `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent`

Remove the old `VLCNativeLoader.ensureLoaded()` call.

- [ ] **Step 2: Self-check**

- `NativeLibraryManager.ensureLoaded(NativeComponent.VLC)` is called before creating LibVLC
- If ensureLoaded fails, triggers `PlaybackException.COMPONENT_NOT_READY` (error code 10004)
- If loadSoFiles fails, triggers the existing error code 10099
- No reference to VLCNativeLoader in VLCVideoPlayer

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt
git commit -m "feat: VLCVideoPlayer uses NativeLibraryManager, triggers COMPONENT_NOT_READY"
```

---

### Task 5: Modify IjkVideoPlayer to use NativeLibraryManager and custom IjkLibLoader

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt:48-50,407-413`

- [ ] **Step 1: Add NativeLibraryManager check and custom IjkLibLoader to IjkVideoPlayer**

Add imports at the top:

```kotlin
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import tv.danmaku.ijk.media.player.IjkLibLoader
```

Add a custom IjkLibLoader that loads from the downloaded directory, after the class declaration and before `_player`:

```kotlin
private var ijkLibLoader: IjkLibLoader? = null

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

Add imports: `import android.os.Build` and `import top.yogiczy.mytv.core.data.utils.Globals`

Modify the `player` property (line 48-50) to use the custom loader:

```kotlin
private var _player: IjkMediaPlayer? = null
private val player: IjkMediaPlayer
    get() = _player ?: IjkMediaPlayer(ijkLibLoader ?: throw UnsatisfiedLinkError("IJK native libs not loaded")).also { _player = it }
```

Modify `initialize()` (lines 407-413) to check NativeLibraryManager first:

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

Add `private var initJob: Job? = null` field if not already present.

- [ ] **Step 2: Self-check**

- `NativeLibraryManager.ensureLoaded(NativeComponent.IJK)` is called before creating IjkMediaPlayer
- Custom IjkLibLoader loads .so files from `filesDir/ijk_libs/<abi>/` using `System.load(absolutePath)`
- If ensureLoaded fails, triggers `PlaybackException.COMPONENT_NOT_READY`
- IjkMediaPlayer is created with custom loader, not default `sLocalLibLoader`
- Load order is preserved: libijkffmpeg.so -> libijksdl.so -> libijkplayer.so (via NativeComponent.IJK.soFiles)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt
git commit -m "feat: IjkVideoPlayer uses NativeLibraryManager with custom IjkLibLoader"
```

---

### Task 6: Add component-not-ready guidance card to player screen

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt:218-244`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerError.kt:73-114`

- [ ] **Step 1: Create VideoPlayerComponentNotReady composable**

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent

@Composable
fun VideoPlayerComponentNotReady(
    modifier: Modifier = Modifier,
    component: NativeComponent,
    onGoToSettings: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .background(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
                shape = MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "${component.displayName}未就绪",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.error,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "请前往设置下载${component.displayName}",
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.8f),
        )

        Spacer(modifier = Modifier.height(12.dp))

        TextButton(onClick = onGoToSettings) {
            Text("前往设置下载")
        }
    }
}
```

- [ ] **Step 2: Add COMPONENT_NOT_READY to VideoPlayerError's getErrorCodeDesc**

In `VideoPlayerError.kt`, add to the `when` expression in `getErrorCodeDesc()`:

```kotlin
"ERROR_COMPONENT_NOT_READY" -> "播放组件未就绪，请前往设置下载。"
```

- [ ] **Step 3: Modify VideoPlayerScreenCover to show guidance card**

In `VideoPlayerScreen.kt`, modify `VideoPlayerScreenCover` to accept a `componentNotReadyProvider`:

```kotlin
@Composable
fun VideoPlayerScreenCover(
    modifier: Modifier = Modifier,
    showMetadataProvider: () -> Boolean = { false },
    metadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    errorProvider: () -> String? = { null },
    componentNotReadyProvider: () -> NativeComponent? = { null },
    onGoToSettings: () -> Unit = {},
    loadingMessageProvider: () -> String? = { null },
) {
    val childPadding = rememberChildPadding()

    Box(modifier = modifier.fillMaxSize()) {
        Visibility(showMetadataProvider) {
            VideoPlayerMetadata(
                modifier = Modifier.padding(start = childPadding.start, top = childPadding.top),
                metadataProvider = metadataProvider,
            )
        }

        VideoPlayerLoading(
            modifier = Modifier.align(Alignment.Center),
            messageProvider = loadingMessageProvider,
        )

        val componentNotReady = componentNotReadyProvider()
        if (componentNotReady != null) {
            VideoPlayerComponentNotReady(
                modifier = Modifier.align(Alignment.Center),
                component = componentNotReady,
                onGoToSettings = onGoToSettings,
            )
        } else {
            VideoPlayerError(
                modifier = Modifier.align(Alignment.Center),
                errorProvider = errorProvider,
            )
        }
    }
}
```

Add imports: `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.components.VideoPlayerComponentNotReady` and `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent`

Update the call site in `VideoPlayerScreen` (around line 202-213) to pass the new parameters:

```kotlin
VideoPlayerScreenCover(
    showMetadataProvider = showMetadataProvider,
    metadataProvider = state::metadata,
    errorProvider = state::error,
    componentNotReadyProvider = { state.componentNotReady },
    onGoToSettings = {
        val intent = top.yogiczy.mytv.tv.SettingsActivity.intent(context)
        context.startActivity(intent)
    },
    loadingMessageProvider = {
        if (state.error != null) null
        else videoPlayerLoadingMessage(
            isBuffering = state.isBuffering,
            componentState = when (state.instance) {
                is VLCVideoPlayer -> NativeLibraryManager.currentState(NativeComponent.VLC)
                is IjkVideoPlayer -> NativeLibraryManager.currentState(NativeComponent.IJK)
                else -> null
            },
        )
    },
)
```

- [ ] **Step 4: Update videoPlayerLoadingMessage to use ComponentState**

Replace the `videoPlayerLoadingMessage` function (lines 276-289):

```kotlin
private fun videoPlayerLoadingMessage(
    isBuffering: Boolean,
    componentState: ComponentState?,
): String? {
    return when (componentState) {
        is ComponentState.Downloading -> "正在下载组件 ${(componentState.progress * 100).toInt()}%"
        is ComponentState.Verifying -> "正在校验组件…"
        is ComponentState.Extracting -> "正在解压组件…"
        is ComponentState.NotDownloaded -> null
        ComponentState.Ready -> null
        is ComponentState.Error -> null
        null -> null
    }
}
```

Add import: `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager` and `import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState`

Remove the `vlcLoadState` collection at line 114 (`val vlcLoadState by VLCNativeLoader.state.collectAsState()`) — no longer needed.

- [ ] **Step 5: Self-check**

- `VideoPlayerComponentNotReady` composable renders title, description, and button
- `VideoPlayerScreenCover` shows the guidance card when `componentNotReadyProvider()` returns non-null, otherwise shows `VideoPlayerError`
- `videoPlayerLoadingMessage` uses `ComponentState` instead of `VLCNativeLoader.State`
- `SettingsActivity.intent(context)` is used for navigation
- No references to `VLCNativeLoader.state` or `VLCNativeLoader.State` remain

- [ ] **Step 6: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerError.kt
git commit -m "feat: add component-not-ready guidance card in player screen"
```

---

### Task 7: Add download UI to SettingsVideoPlayerCoreScreen

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerCoreScreen.kt`

- [ ] **Step 1: Add download status and buttons per player option**

The current screen uses a 2-column `LazyVerticalGrid` with `ListItem` for each core. We need to add a download status section below VLC and IJK items.

Replace the entire file content with the updated version that adds download state collection and UI:

Key changes:
1. Collect `NativeLibraryManager.state(NativeComponent.VLC)` and `NativeLibraryManager.state(NativeComponent.IJK)` as Compose state
2. For VLC and IJK items, add a `supportingContent` section showing download status
3. Add a download/re-download button using `handleKeyEvents`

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState
import kotlinx.coroutines.launch

@Composable
fun SettingsVideoPlayerCoreScreen(
    modifier: Modifier = Modifier,
    coreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.MEDIA3 },
    onCoreChanged: (Configs.VideoPlayerCore) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val coroutineScope = rememberCoroutineScope()

    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()

    // Check status on entry
    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
    }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_player_core)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.VideoPlayerCore.entries) { core ->
                val componentState = when (core) {
                    Configs.VideoPlayerCore.VLC -> vlcState
                    Configs.VideoPlayerCore.IJK -> ijkState
                    Configs.VideoPlayerCore.MEDIA3 -> ComponentState.Ready
                }
                val component = when (core) {
                    Configs.VideoPlayerCore.VLC -> NativeComponent.VLC
                    Configs.VideoPlayerCore.IJK -> NativeComponent.IJK
                    Configs.VideoPlayerCore.MEDIA3 -> null
                }

                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onCoreChanged(core) },
                    ),
                    headlineContent = { Text(core.label) },
                    supportingContent = {
                        Column {
                            Text(
                                when (core) {
                                    Configs.VideoPlayerCore.MEDIA3 -> stringResource(R.string.ui_video_player_core_media3_desc)
                                    Configs.VideoPlayerCore.IJK -> stringResource(R.string.ui_video_player_core_ijk_desc)
                                    Configs.VideoPlayerCore.VLC -> stringResource(R.string.ui_video_player_core_vlc_desc)
                                }
                            )
                            // Download status for VLC and IJK
                            if (component != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                ComponentDownloadStatus(
                                    componentState = componentState,
                                    onDownload = {
                                        coroutineScope.launch {
                                            NativeLibraryManager.download(component)
                                        }
                                    },
                                )
                            }
                        }
                    },
                    trailingContent = {
                        if (coreProvider() == core) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = false,
                )
            }
        }
    }
}

@Composable
private fun ComponentDownloadStatus(
    modifier: Modifier = Modifier,
    componentState: ComponentState,
    onDownload: () -> Unit,
) {
    Column(modifier = modifier) {
        when (componentState) {
            is ComponentState.NotDownloaded -> {
                Row {
                    Text("未下载", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        modifier = Modifier.handleKeyEvents(onSelect = { onDownload() }),
                        onClick = onDownload,
                    ) { Text("下载") }
                }
            }
            is ComponentState.Downloading -> {
                Text("下载中 ${(componentState.progress * 100).toInt()}%", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(
                    progress = { componentState.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
            is ComponentState.Verifying -> {
                Text("校验中…", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
            is ComponentState.Extracting -> {
                Text("解压中…", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
            is ComponentState.Ready -> {
                Row {
                    Text("已就绪", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    Icon(Filled.CheckCircle, contentDescription = null, modifier = Modifier.padding(start = 4.dp))
                }
            }
            is ComponentState.Error -> {
                Row {
                    Text("下载失败", style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(color = androidx.compose.material3.MaterialTheme.colorScheme.error))
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        modifier = Modifier.handleKeyEvents(onSelect = { onDownload() }),
                        onClick = onDownload,
                    ) { Text("重新下载") }
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerCoreScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerCoreScreen()
    }
}
```

- [ ] **Step 2: Self-check**

- `NativeLibraryManager.state(NativeComponent.VLC/IJK)` is collected as Compose state
- `NativeLibraryManager.checkStatus()` is called in LaunchedEffect on screen entry
- `ComponentDownloadStatus` renders correctly for each ComponentState variant
- Download/re-download buttons use `handleKeyEvents` (TV app convention)
- `NativeLibraryManager.download(component)` is called in a coroutine scope
- Media3 entry shows no download UI

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerCoreScreen.kt
git commit -m "feat: add download status and buttons to player core settings screen"
```

---

### Task 8: Remove IJK .so from APK and add to jniLibs.excludes

**Files:**
- Modify: `tv/build.gradle.kts:108-123`
- Delete: `ijkplayer-java/jniLibs/arm64-v8a/libijkffmpeg.so`
- Delete: `ijkplayer-java/jniLibs/arm64-v8a/libijksdl.so`
- Delete: `ijkplayer-java/jniLibs/arm64-v8a/libijkplayer.so`
- Delete: `ijkplayer-java/jniLibs/armeabi-v7a/libijkffmpeg.so`
- Delete: `ijkplayer-java/jniLibs/armeabi-v7a/libijksdl.so`
- Delete: `ijkplayer-java/jniLibs/armeabi-v7a/libijkplayer.so`
- Delete: `ijkplayer-java/jniLibs/x86/libijkffmpeg.so`
- Delete: `ijkplayer-java/jniLibs/x86/libijksdl.so`
- Delete: `ijkplayer-java/jniLibs/x86/libijkplayer.so`
- Delete: `ijkplayer-java/jniLibs/x86_64/libijkffmpeg.so`
- Delete: `ijkplayer-java/jniLibs/x86_64/libijksdl.so`
- Delete: `ijkplayer-java/jniLibs/x86_64/libijkplayer.so`

- [ ] **Step 1: Add IJK .so to jniLibs.excludes in tv/build.gradle.kts**

After the VLC excludes block (line 119-122), add:

```kotlin
// IJK 原生库改为运行时下载（见 NativeLibraryManager），不打入 APK
excludes += listOf(
    "**/libijkffmpeg.so",
    "**/libijksdl.so",
    "**/libijkplayer.so",
)
```

- [ ] **Step 2: Delete IJK .so files from jniLibs**

```bash
rm -rf ijkplayer-java/jniLibs/arm64-v8a/libijkffmpeg.so
rm -rf ijkplayer-java/jniLibs/arm64-v8a/libijksdl.so
rm -rf ijkplayer-java/jniLibs/arm64-v8a/libijkplayer.so
rm -rf ijkplayer-java/jniLibs/armeabi-v7a/libijkffmpeg.so
rm -rf ijkplayer-java/jniLibs/armeabi-v7a/libijksdl.so
rm -rf ijkplayer-java/jniLibs/armeabi-v7a/libijkplayer.so
rm -rf ijkplayer-java/jniLibs/x86/libijkffmpeg.so
rm -rf ijkplayer-java/jniLibs/x86/libijksdl.so
rm -rf ijkplayer-java/jniLibs/x86/libijkplayer.so
rm -rf ijkplayer-java/jniLibs/x86_64/libijkffmpeg.so
rm -rf ijkplayer-java/jniLibs/x86_64/libijksdl.so
rm -rf ijkplayer-java/jniLibs/x86_64/libijkplayer.so
```

- [ ] **Step 3: Commit**

```bash
git add tv/build.gradle.kts
git add -u ijkplayer-java/jniLibs/
git commit -m "feat: remove IJK .so from APK, download at runtime via NativeLibraryManager"
```

---

### Task 9: Extend extract_native_libs.py to package IJK archives

**Files:**
- Modify: `extract_native_libs.py`

- [ ] **Step 1: Add IJK packaging support to extract_native_libs.py**

Add a new function `extract_ijk()` and a `--ijk` CLI argument. The function should:
1. Read .so files from `ijkplayer-java/jniLibs/{abi}/` (before they're deleted in Task 8, or from a backup)
2. For each ABI, create a `ijk-libs-{version}-{abi}.tar.bz2` with the same structure as VLC archives
3. Compute SHA-256 hashes
4. Print the hashes as Kotlin map entries for pasting into NativeComponent.IJK.sha256ByAbi

Since the .so files are deleted in Task 8, this step should be done BEFORE Task 8, or the script should accept a source directory argument. In practice, the developer will run this script before deleting the jniLibs files, then update the SHA-256 hashes in NativeComponent.IJK.

Add to the argparse section:

```python
parser.add_argument("--ijk", default="0.8.8", help="IJK version (default: 0.8.8)")
```

Add the `extract_ijk` function:

```python
def extract_ijk(version: str, output_dir: str):
    """Package IJK .so files from ijkplayer-java/jniLibs/ into tar.bz2 archives."""
    jni_base = os.path.join(os.path.dirname(__file__), "ijkplayer-java", "jniLibs")
    if not os.path.isdir(jni_base):
        print(f"IJK jniLibs not found at {jni_base}, skipping")
        return

    abis = [d for d in os.listdir(jni_base) if os.path.isdir(os.path.join(jni_base, d))]
    hashes = {}

    for abi in sorted(abis):
        abi_dir = os.path.join(jni_base, abi)
        so_files = sorted(glob.glob(os.path.join(abi_dir, "*.so")))
        if not so_files:
            print(f"No .so files in {abi_dir}, skipping")
            continue

        archive_name = f"ijk-libs-{version}-{abi}.tar.bz2"
        archive_path = os.path.join(output_dir, archive_name)

        with tarfile.open(archive_path, "w:bz2") as tar:
            for so_path in so_files:
                so_name = os.path.basename(so_path)
                tar.add(so_path, arcname=f"{abi}/{so_name}")

        h = sha256_file(archive_path)
        hashes[abi] = h
        size_mb = os.path.getsize(archive_path) / (1024 * 1024)
        print(f"  {archive_name}: {size_mb:.1f} MB  SHA256={h}")

    if hashes:
        print(f"\nIJK SHA-256 hashes for NativeComponent.IJK:")
        for abi, h in sorted(hashes.items()):
            print(f'    "{abi}" to "{h}",')
```

- [ ] **Step 2: Self-check**

- `extract_ijk` reads from `ijkplayer-java/jniLibs/{abi}/`
- Archives are named `ijk-libs-{version}-{abi}.tar.bz2`
- SHA-256 hashes are printed in Kotlin map format
- The `--ijk` flag is added to argparse

- [ ] **Step 3: Commit**

```bash
git add extract_native_libs.py
git commit -m "feat: extend extract_native_libs.py to package IJK .so archives"
```

---

### Task 10: Static error check across all modified files

**Files:**
- All files modified in Tasks 1-8

- [ ] **Step 1: Re-read all modified files and verify**

Check each file for:
- No compilation errors (missing imports, type mismatches, unresolved references)
- No `@Composable` context violations
- All new parameters/callbacks are properly wired between caller and callee
- No unused imports or variables introduced by the changes
- IJK SHA-256 placeholder hashes are clearly marked (will be updated after running extract_native_libs.py)

- [ ] **Step 2: Fix any issues found**

- [ ] **Step 3: Final commit if fixes were needed**

```bash
git add -A
git commit -m "fix: resolve static errors from native component download refactor"
```
