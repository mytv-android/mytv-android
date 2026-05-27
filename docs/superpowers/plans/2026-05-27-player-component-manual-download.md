# Player Component Manual Download Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make VLC/IJK component downloads manual-only from settings, prevent playback from auto-downloading missing components, and improve the TV-facing component management UI.

**Architecture:** Keep `NativeLibraryManager.download()` as the explicit settings download path and narrow `NativeLibraryManager.ensureLoaded()` to checking and loading already-present files. The settings screen owns component download/delete actions and clearer component state presentation; playback keeps using the existing not-ready flow when the selected native component is missing.

**Tech Stack:** Android TV app, Kotlin, Jetpack Compose Material3, Kotlin coroutines, StateFlow, existing `handleKeyEvents` TV remote handling.

---

## File Structure

- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt`
  - Separate manual download from playback readiness checks by removing auto-download from `ensureLoaded()`.
  - Keep `download()` responsible for downloading and extracting from settings.
  - Preserve state updates for missing, ready, and error states.

- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt`
  - Improve component rows with clearer status text, descriptions, progress, and actions.
  - Improve delete dialog copy and destructive-action styling while retaining `handleKeyEvents`.

- Inspect only if needed: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt`
  - Existing initialization already calls `NativeLibraryManager.ensureLoaded(NativeComponent.VLC)` and triggers `PlaybackException.COMPONENT_NOT_READY` on failure.

- Inspect only if needed: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`
  - Existing initialization already calls `NativeLibraryManager.ensureLoaded(NativeComponent.IJK)` and triggers `PlaybackException.COMPONENT_NOT_READY` on failure.

- Inspect only if needed: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt`
  - Existing `VideoPlayerComponentNotReady` path should remain the playback UI for missing components.

## Project Verification Constraint

Project instructions say not to compile locally. Each task therefore uses static file review and targeted code inspection instead of Gradle test execution. Do not run local compile/test commands during implementation.

---

### Task 1: Make playback readiness check manual-download-only

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt:116-147`

- [ ] **Step 1: Record the current failing behavior**

Current code auto-downloads missing component files during playback readiness:

```kotlin
val allFilesExist = component.soFiles.all { File(abiDir, it).exists() }

if (!allFilesExist) {
    downloadAndExtract(component, abi, abiDir)
}
```

This violates the approved behavior because `VLCVideoPlayer.initialize()` and `IjkVideoPlayer.initialize()` call `ensureLoaded(...)` from playback.

Expected after this task: `ensureLoaded(...)` returns `false` for missing files and sets `ComponentState.NotDownloaded`; it does not call `downloadAndExtract(...)`.

- [ ] **Step 2: Replace `ensureLoaded` with check-and-load-only behavior**

In `NativeLibraryManager.kt`, replace the full `ensureLoaded` function with:

```kotlin
    suspend fun ensureLoaded(component: NativeComponent): Boolean =
        mutex(component).withLock {
            if (isLoaded(component)) return@withLock true

            val abi = try {
                pickAbi(component)
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to resolve ABI for ${component.displayName}: ${e.message}", e)
                setState(component, ComponentState.Error(e.message ?: "No supported ABI"))
                return@withLock false
            }

            val abiDir = File(baseDir(component), abi)
            val allFilesExist = component.soFiles.all { File(abiDir, it).exists() }
            if (!allFilesExist) {
                setState(component, ComponentState.NotDownloaded)
                Log.w(TAG, "${component.displayName} libs missing: $abiDir")
                return@withLock false
            }

            try {
                loadSoFiles(component)
                loadedFlags[component] = true
                setState(component, ComponentState.Ready)
                Log.i(TAG, "Loaded ${component.displayName} from $abiDir")
                true
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to load ${component.displayName}: ${e.message}", e)
                setState(component, ComponentState.Error(e.message ?: "Unknown error"))
                false
            }
        }
```

- [ ] **Step 3: Static review the readiness behavior**

Check `NativeLibraryManager.kt` manually and verify:

```kotlin
ensureLoaded(component)
```

contains no call to:

```kotlin
downloadAndExtract(component, abi, abiDir)
```

Expected: only `download(component)` calls `downloadAndExtract(...)` for manual settings downloads.

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/NativeLibraryManager.kt
git commit -m "fix: prevent playback from auto-downloading player components"
```

---

### Task 2: Improve component management row presentation

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt:3-235`

- [ ] **Step 1: Update imports for clearer layout and button styling**

In `SettingsVideoPlayerComponentScreen.kt`, adjust imports so the file includes these additional imports:

```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
```

Remove imports that become unused after the component row rewrite. Keep existing imports that are still used:

```kotlin
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
```

- [ ] **Step 2: Replace `ComponentItem` with clearer state-specific UI**

Replace the existing `private fun ComponentItem(...)` body with this implementation:

```kotlin
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ComponentItem(
    component: NativeComponent,
    componentState: ComponentState,
    modifier: Modifier = Modifier,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    ListItem(
        modifier = modifier,
        headlineContent = { Text("${component.displayName}组件") },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "用于${component.displayName}播放内核，需要手动下载后使用。",
                    style = MaterialTheme.typography.bodySmall,
                )
                ComponentStateContent(
                    componentState = componentState,
                    onDownload = onDownload,
                    onDelete = onDelete,
                )
            }
        },
        selected = false,
    )
}
```

- [ ] **Step 3: Add a focused `ComponentStateContent` composable**

Add this function below `ComponentItem` in the same file:

```kotlin
@Composable
private fun ComponentStateContent(
    componentState: ComponentState,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    when (componentState) {
        is ComponentState.NotDownloaded -> {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("未下载", style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = onDownload,
                    modifier = Modifier.handleKeyEvents(onSelect = onDownload),
                ) { Text("下载") }
            }
        }

        is ComponentState.Downloading -> {
            Text(
                "下载中 ${(componentState.progress * 100).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
            )
            LinearProgressIndicator(
                progress = { componentState.progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is ComponentState.Verifying -> {
            Text("校验中…", style = MaterialTheme.typography.bodySmall)
        }

        is ComponentState.Extracting -> {
            Text("解压中…", style = MaterialTheme.typography.bodySmall)
        }

        is ComponentState.Ready -> {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row {
                    Text("已安装", style = MaterialTheme.typography.bodySmall)
                    Icon(
                        Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                OutlinedButton(
                    onClick = onDownload,
                    modifier = Modifier.handleKeyEvents(onSelect = onDownload),
                ) { Text("重新下载") }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.handleKeyEvents(onSelect = onDelete),
                ) { Text("删除") }
            }
        }

        is ComponentState.Error -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "下载失败：${componentState.message}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.error,
                    ),
                )
                Button(
                    onClick = onDownload,
                    modifier = Modifier.handleKeyEvents(onSelect = onDownload),
                ) { Text("重新下载") }
            }
        }
    }
}
```

- [ ] **Step 4: Static review the component row**

Open `SettingsVideoPlayerComponentScreen.kt` and verify:

```kotlin
ComponentItem(
    component = NativeComponent.VLC,
    componentState = vlcState,
```

and:

```kotlin
ComponentItem(
    component = NativeComponent.IJK,
    componentState = ijkState,
```

still pass `onDownload` and `onDelete` correctly.

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt
git commit -m "feat: clarify player component management states"
```

---

### Task 3: Improve delete confirmation dialog copy and destructive styling

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt:58-115`

- [ ] **Step 1: Replace the delete confirmation dialog**

In `SettingsVideoPlayerComponentScreen.kt`, replace the existing `pendingDeleteComponent?.let { component -> ... }` block with:

```kotlin
    pendingDeleteComponent?.let { component ->
        AlertDialog(
            onDismissRequest = { pendingDeleteComponent = null },
            title = {
                Text(
                    text = "删除${component.displayName}组件？",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("删除后播放界面不会自动重新下载。")
                    Text("如需继续使用，请回到设置页手动下载。")
                    Text("如果当前进程已加载该组件，可能需要重启应用后完全生效。")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch {
                            NativeLibraryManager.delete(component)
                        }
                        pendingDeleteComponent = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        coroutineScope.launch {
                            NativeLibraryManager.delete(component)
                        }
                        pendingDeleteComponent = null
                    }),
                ) { Text("删除") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { pendingDeleteComponent = null },
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        pendingDeleteComponent = null
                    }),
                ) { Text("取消") }
            },
        )
    }
```

- [ ] **Step 2: Remove now-unused delete-dialog variables and imports**

After replacing the dialog, remove this old logic if still present:

```kotlin
val currentCore = Configs.videoPlayerCore
val isCurrentCore = when (component) {
    NativeComponent.VLC -> currentCore == Configs.VideoPlayerCore.VLC
    NativeComponent.IJK -> currentCore == Configs.VideoPlayerCore.IJK
}
```

If `Configs` is no longer referenced in the file, remove:

```kotlin
import top.yogiczy.mytv.tv.ui.utils.Configs
```

If `Surface` is no longer referenced in the file, remove:

```kotlin
import androidx.compose.material3.Surface
```

- [ ] **Step 3: Static review dialog behavior**

Verify both button paths still clear the pending component:

```kotlin
pendingDeleteComponent = null
```

Verify the delete button still calls:

```kotlin
NativeLibraryManager.delete(component)
```

Verify the dialog text includes:

```text
删除后播放界面不会自动重新下载。
如需继续使用，请回到设置页手动下载。
如果当前进程已加载该组件，可能需要重启应用后完全生效。
```

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerComponentScreen.kt
git commit -m "feat: improve player component delete dialog"
```

---

### Task 4: Verify playback uses existing not-ready path without download

**Files:**
- Inspect: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt:74-87`
- Inspect: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt:447-464`
- Inspect: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt:252-256`
- Inspect: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt`

- [ ] **Step 1: Confirm VLC failure path remains unchanged**

Verify `VLCVideoPlayer.initialize()` still contains:

```kotlin
if (!NativeLibraryManager.ensureLoaded(NativeComponent.VLC)) {
    triggerError(PlaybackException.COMPONENT_NOT_READY)
    return@launch
}
```

Do not add download behavior here.

- [ ] **Step 2: Confirm IJK failure path remains unchanged**

Verify `IjkVideoPlayer.initialize()` still contains:

```kotlin
if (!NativeLibraryManager.ensureLoaded(NativeComponent.IJK)) {
    triggerError(PlaybackException.COMPONENT_NOT_READY)
    return@launch
}
```

Do not add download behavior here.

- [ ] **Step 3: Confirm playback UI remains prompt-only**

Verify `VideoPlayerScreen.kt` still renders:

```kotlin
VideoPlayerComponentNotReady(
    modifier = Modifier.align(Alignment.Center),
    component = componentNotReady,
)
```

Verify `VideoPlayerComponentNotReady.kt` does not call `NativeLibraryManager.download(...)`.

- [ ] **Step 4: Commit only if code changed**

If no playback files changed, do not create a commit for this task. If a small correction was needed, commit only those files:

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt
git commit -m "fix: keep missing player component playback prompt-only"
```

---

### Task 5: Final static review and implementation commit hygiene

**Files:**
- Review: all files modified by Tasks 1-4

- [ ] **Step 1: Static compile-error review**

Review modified Kotlin files and verify:

```text
No missing imports.
No unused imports introduced by the changes.
No unresolved Compose symbols such as Button, OutlinedButton, ButtonDefaults, or Arrangement.
No @Composable calls from non-composable callbacks.
No callback parameter mismatch between ComponentItem and its callers.
```

- [ ] **Step 2: Behavior review**

Review code and verify these statements are true:

```text
NativeLibraryManager.ensureLoaded() does not call downloadAndExtract().
NativeLibraryManager.download() still calls downloadAndExtract().
Deleting a component sets ComponentState.NotDownloaded.
Playback initialization only reports COMPONENT_NOT_READY when ensureLoaded() returns false.
The playback not-ready UI prompts the user to go to settings and does not download.
```

- [ ] **Step 3: Manual behavior checklist for the final report**

Because project instructions prohibit local compilation, report these as static/manual verification items:

```text
Delete VLC/IJK in settings -> state should become 未下载.
Restart app after deletion -> playback should not auto-download the component.
Try playing with missing VLC/IJK -> playback should show the missing-component prompt.
Manually download from settings -> component should become usable again.
Delete confirmation explains no auto-download and restart limitation.
```

- [ ] **Step 4: Final git status**

```bash
git status --short
```

Expected: only intentional files changed or untracked directories already known before implementation, such as `.claude/worktrees/` and `.superpowers/brainstorm/...`.

---

## Self-Review

### Spec coverage

- Manual-only settings downloads: covered by Task 1 and Task 2.
- Playback no longer auto-downloads missing components: covered by Task 1 and Task 4.
- Delete keeps selected core but makes the component unavailable: covered by Task 1 and Task 3.
- UI clarity for component states and actions: covered by Task 2.
- Delete dialog hierarchy and restart limitation copy: covered by Task 3.
- Static verification without local compilation: covered by Task 5.

### Red-flag scan

No red-flag planning phrases are intentionally included in this plan.

### Type consistency

The plan uses existing names from the codebase:

- `NativeLibraryManager.ensureLoaded(component: NativeComponent): Boolean`
- `NativeLibraryManager.download(component: NativeComponent): Boolean`
- `NativeLibraryManager.delete(component: NativeComponent)`
- `ComponentState.NotDownloaded`, `ComponentState.Downloading`, `ComponentState.Verifying`, `ComponentState.Extracting`, `ComponentState.Ready`, `ComponentState.Error`
- `NativeComponent.VLC`, `NativeComponent.IJK`
- `handleKeyEvents(onSelect = ...)`
