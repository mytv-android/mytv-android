# Native Component Download & Verification Design

## Problem

VLC/IJK native .so components can fail to download or become corrupted (network interruption, SHA-256 mismatch, partial files, wrong ABI). Currently VLC downloads happen inline during video playback with minimal error handling. IJK .so files are bundled in the APK, increasing its size. There is no way for users to manually download, verify, or retry component downloads from settings.

## Solution

Create a unified `NativeLibraryManager` that manages download, verification, extraction, and loading for all native components (VLC, IJK). Add download UI in the settings player-core screen. Show a guidance card in the player when a component is not ready.

## Architecture

### NativeLibraryManager

A singleton object that unifies the download/verify/extract/load lifecycle for native components.

```kotlin
enum class NativeComponent(
    val displayName: String,
    val version: String,
    val targetDir: String,
    val soFiles: List<String>,
) {
    VLC("VLC播放组件", "3.7.0", "vlc_libs", listOf("libvlc.so", "libvlcjni.so")),
    IJK("IJK播放组件", "0.8.8", "ijk_libs", listOf("libijkplayer.so", "libijksdl.so", "libijkffmpeg.so"));
}

sealed class ComponentState {
    object NotDownloaded : ComponentState()
    data class Downloading(val progress: Float) : ComponentState()
    object Verifying : ComponentState()
    object Extracting : ComponentState()
    object Ready : ComponentState()
    data class Error(val message: String) : ComponentState()
}
```

**Key flows:**

1. **Check status** — verify files exist AND SHA-256 matches. Corrupted files are deleted so user can re-download.
2. **Download** — fetch tar.bz2 from Gitee, report progress via StateFlow.
3. **Verify** — SHA-256 check after download. Failed → delete temp file → Error state.
4. **Extract** — extract to `filesDir/{targetDir}/{abi}/`, only current ABI.
5. **Load** — System.load() each .so in dependency order.
6. **Re-validate existing files** — on each ensureLoaded() call, re-check SHA-256 of existing files. If mismatch, delete and re-download.

### State exposure

Each component has its own `MutableStateFlow<ComponentState>`, exposed as `StateFlow`. The settings screen and player screen both collect these flows.

### Download URLs

Both use Gitee Releases, following the existing VLC pattern:

- VLC: `https://gitee.com/mytv-android/mytv_lib/releases/download/vlc-libs-v3.7.0/vlc-libs-3.7.0-{abi}.tar.bz2`
- IJK: `https://gitee.com/mytv-android/mytv_lib/releases/download/ijk-libs-v0.8.8/ijk-libs-0.8.8-{abi}.tar.bz2`

IJK archives need to be built and uploaded to Gitee. The existing `extract_native_libs.py` script can be extended to handle IJK .so packaging.

## Settings UI

### Player Core Selection Screen (SettingsVideoPlayerCoreScreen)

Each player option (VLC, IJK, Media3) shows component status inline:

- **VLC option area:**
  - Not downloaded: "VLC组件：未下载" + [下载] button
  - Downloading: "VLC组件：下载中 45%" + progress indicator
  - Verifying/Extracting: "VLC组件：校验中..." or "VLC组件：解压中..."
  - Error: "VLC组件：校验失败" + [重新下载] button
  - Ready: "VLC组件：已就绪" with checkmark

- **IJK option area:** same pattern, IJK-specific labels

- **Media3 option:** no download needed, unchanged

Download buttons use `handleKeyEvents` (TV app convention, not onClick).

When user selects VLC/IJK as core and the component is not ready, show a brief warning that the component needs downloading first.

### No new navigation routes

The download functionality is embedded in the existing `SettingsVideoPlayerCoreScreen`. No new screens or routes needed.

## Player Error UI

### Component-not-ready card in VideoPlayerScreenCover

When VLC/IJK initialization fails because the component is not ready (files missing or corrupted), the player shows a centered guidance card instead of the generic error overlay:

```
┌──────────────────────────────────┐
│     ▶ VLC组件未就绪              │
│     请前往设置下载 VLC 组件       │
│     [前往设置下载]                │
└──────────────────────────────────┘
```

- Title: "{Component.displayName}未就绪"
- Description: "请前往设置下载{Component.displayName}"
- Button: "前往设置下载" → launches SettingsActivity navigated to player-core screen

**Implementation:**

1. Add a new error type `COMPONENT_NOT_READY(component: NativeComponent)` to `VideoPlayer` / `VideoPlayerState`
2. In `VLCVideoPlayer.initialize()` and `IjkVideoPlayer.initialize()`: call `NativeLibraryManager.ensureLoaded()` first; if it returns false, trigger `COMPONENT_NOT_READY` error
3. In `VideoPlayerScreenCover`: when error is `COMPONENT_NOT_READY`, render the guidance card instead of `VideoPlayerError`

## IJK .so Migration

### From APK-bundled to Gitee-downloaded

1. **Remove from APK**: Delete .so files from `ijkplayer-java/jniLibs/`. Add IJK .so filenames to `packaging.jniLibs.excludes` in `tv/build.gradle.kts`.
2. **Modify IjkMediaPlayer.java**: Replace `System.loadLibrary()` with `System.load(absolutePath)` using the `IjkLibLoader` interface. Pass a custom loader that loads from `filesDir/ijk_libs/{abi}/`.
3. **IjkVideoPlayer.kt**: Before creating `IjkMediaPlayer()`, call `NativeLibraryManager.ensureLoaded(IJK)`. If not ready, trigger `COMPONENT_NOT_READY` error.
4. **Build upload archives**: Extend `extract_native_libs.py` to package IJK .so files as `ijk-libs-{version}-{abi}.tar.bz2` with SHA-256 hashes, upload to Gitee Releases.

### Load order

IJK .so files must be loaded in order: `libijkffmpeg.so` → `libijksdl.so` → `libijkplayer.so` (matching current `loadLibrariesOnce` order).

### APK size impact

Removing IJK .so (especially `libijkffmpeg.so` ~10-20MB per ABI) reduces APK size significantly. Users download only on first use of IJK player.

## Verification Strategy

### On every ensureLoaded() call

1. Check if .so files exist in target directory
2. If files exist, check that the archive's SHA-256 matches the expected hash (archive is re-downloaded for verification if needed; alternatively, store the verified hash alongside extracted files)
3. If verification fails → delete all files in the component directory → fall back to download
4. If files don't exist → download, verify archive hash, extract, then verify extracted files exist

### On manual download from settings

Same flow as ensureLoaded, but user-initiated. Progress shown in settings UI.

### Failure handling

- Download fails → Error state, user can retry
- SHA-256 mismatch → delete downloaded archive, Error state, user can retry
- Extraction fails → delete extracted files, Error state, user can retry
- System.load fails → delete .so files, Error state, user can retry

Every failure path deletes the problematic files so the user always has a clean retry path.

## Error Codes

Add to `VideoPlayer`:
```kotlin
const val COMPONENT_NOT_READY = 10004  // new error code for PlaybackException
```

The `PlaybackException` for this case carries `errorCodeName = "COMPONENT_NOT_READY"` and `errorCode = 10004`. Additionally, `VideoPlayerState` stores the associated `NativeComponent` so the UI knows which component to reference in the guidance card.

## Files to Create/Modify

### New files
- `NativeLibraryManager.kt` — unified download/verify/extract/load manager
- `NativeComponent.kt` — component enum and state definitions

### Modified files
- `VLCNativeLoader.kt` — delegate to NativeLibraryManager (or remove, absorbed by manager)
- `VLCVideoPlayer.kt` — call NativeLibraryManager.ensureLoaded(VLC) before init
- `IjkVideoPlayer.kt` — call NativeLibraryManager.ensureLoaded(IJK) before init; use custom IjkLibLoader
- `IjkMediaPlayer.java` — support custom IjkLibLoader for System.load(absolutePath)
- `SettingsVideoPlayerCoreScreen.kt` — add download status and buttons per player option
- `VideoPlayerScreenCover` / `VideoPlayerScreen.kt` — add component-not-ready card
- `VideoPlayer.kt` / `VideoPlayerState.kt` — add COMPONENT_NOT_READY error type
- `tv/build.gradle.kts` — add IJK .so to jniLibs.excludes
- `ijkplayer-java/jniLibs/` — remove .so files (they'll be downloaded at runtime)
- `extract_native_libs.py` — extend to package IJK .so archives

## Testing

- Unit test: NativeLibraryManager state transitions (NotDownloaded → Downloading → Verifying → Ready)
- Unit test: SHA-256 verification failure → file deletion → Error state
- Unit test: ensureLoaded() on already-ready component → returns true immediately
- Manual test: Download VLC from settings, verify progress display
- Manual test: Download IJK from settings, verify progress display
- Manual test: Corrupt a .so file manually, verify detection + deletion + retry path
- Manual test: Switch to VLC player without component → see guidance card → go to settings → download → play
- Manual test: Network failure during download → Error state → retry