# Playback IO Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move IJK's `model.bin` asset copy off the main thread while preserving the existing IJK preparation behavior.

**Architecture:** Keep playback orchestration, player option application, listener dispatch, and UI state updates on the existing main-backed `coroutineScope`. Extract only the blocking asset copy from `setOption()` into a suspend helper that runs on `Dispatchers.IO` and returns the copied file when successful. Preserve current non-fatal copy failure behavior by logging and continuing without setting `av3a_model_path`.

**Tech Stack:** Android Kotlin, Kotlin Coroutines (`Dispatchers.IO`, `withContext`), IjkMediaPlayer, Jetpack Compose main scope via `rememberCoroutineScope()`.

## Global Constraints

- Do not compile the project locally.
- After code changes, perform a static error check by re-reading all modified files.
- Keep `VideoPlayer.trigger*()` listener dispatch on the main-backed scope.
- Do not move Compose state updates or Android View operations to IO.
- Do not change Media3, VLC, WebView, ASR, translation, or ViewModel behavior.
- Preserve IJK player option order and preparation sequence.
- Preserve existing `model.bin` copy failure behavior: log `复制av3a模型文件失败: ...`, skip `av3a_model_path`, and continue.
- After the self-check passes, stage the relevant files and create a descriptive git commit.

---

## File Structure

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`
  - Add a private suspend helper `copyModelBinToCache(): File?` near `setOption()`.
  - Remove file I/O from `setOption()`.
  - Change `setOption()` signature to accept the optional copied model file.
  - Await the IO helper in `prepare()` before calling `setOption()`.
  - Remove imports made unused by extracting the copy logic.

No new tests or production files are required. The repository instructions prohibit local compilation, so verification is static.

---

### Task 1: Move IJK model asset copy to IO

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt:32-38,89-104,293-326`

**Interfaces:**
- Consumes: existing `context: Context`, existing `logger`, existing `player: IjkMediaPlayer`, existing `prepare()` coroutine.
- Produces:
  - `private suspend fun copyModelBinToCache(): File?`
  - `private fun setOption(userAgent: String = "okhttp", proxy: String? = null, av3aModelFile: File? = null)`

- [ ] **Step 1: Inspect the current imports**

Open `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt` and confirm the import block currently includes these imports:

```kotlin
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
```

Expected:

- `Dispatchers` is already used elsewhere in this file and remains needed.
- `File` remains needed.
- `FileOutputStream`, `IOException`, and `InputStream` are used by the current inline copy block and may become unused after the helper is written.

- [ ] **Step 2: Add the IO helper near `setOption()`**

Immediately before the existing `private fun setOption(...)` declaration, add this helper:

```kotlin
private suspend fun copyModelBinToCache(): File? = withContext(Dispatchers.IO) {
    val file = File(context.cacheDir, "model.bin")
    try {
        context.assets.open("model.bin").use { inputStream ->
            file.outputStream().use { outputStream ->
                inputStream.copyTo(outputStream)
            }
        }
        file
    } catch (e: java.io.IOException) {
        e.printStackTrace()
        logger.e("复制av3a模型文件失败: ${e.message}")
        null
    }
}
```

Important details:

- Use `withContext(Dispatchers.IO)` inside the helper.
- Return `File?` so copy failure remains non-fatal.
- Catch `java.io.IOException` in the helper. This avoids needing to keep an `import java.io.IOException` if the final import list no longer needs it.
- Use `file.outputStream()` instead of `FileOutputStream(file)`.

- [ ] **Step 3: Change `setOption()` to accept the copied file**

Replace the existing `setOption` opening block:

```kotlin
private fun setOption(userAgent: String = "okhttp", proxy: String? = null) {
    // IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_DEBUG)
    val file = File(context.cacheDir, "model.bin")
    try {
        context.assets.open("model.bin").use { inputStream ->
            FileOutputStream(file).use { outputStream ->
                inputStream.copyTo(outputStream)
            }
        }
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "av3a_model_path", file.absolutePath)

    } catch (e: IOException) {
        e.printStackTrace()
        logger.e("复制av3a模型文件失败: ${e.message}")
    }
    player.apply {
```

with:

```kotlin
private fun setOption(
    userAgent: String = "okhttp",
    proxy: String? = null,
    av3aModelFile: File? = null,
) {
    // IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_DEBUG)
    av3aModelFile?.let { file ->
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "av3a_model_path", file.absolutePath)
    }
    player.apply {
```

Expected:

- `setOption()` no longer opens assets or writes files.
- `av3a_model_path` is set only when the helper returned a file.
- The rest of the `player.apply { ... }` body remains unchanged.

- [ ] **Step 4: Await the copy before setting player options**

In `prepare()`, replace:

```kotlin
setOption(userAgent, effectiveProxy)
playerInstance.prepareAsync()
```

with:

```kotlin
val av3aModelFile = copyModelBinToCache()
setOption(userAgent, effectiveProxy, av3aModelFile)
playerInstance.prepareAsync()
```

Expected:

- `copyModelBinToCache()` completes before `setOption()` uses the file path.
- `playerInstance.setDataSource(...)` remains before this block.
- `playerInstance.prepareAsync()` remains immediately after `setOption(...)`.

- [ ] **Step 5: Remove unused imports**

After Step 3, remove imports that are no longer used:

```kotlin
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
```

Keep these imports if they are still used elsewhere in the file:

```kotlin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
```

Expected:

- `Dispatchers` remains used by `copyModelBinToCache()` and existing IO coroutines.
- `withContext` remains used by `copyModelBinToCache()` and existing main switch-back code.
- `File` remains used by `createIjkLibLoader()` and the new helper.

- [ ] **Step 6: Static self-check by reading the modified file**

Re-read these sections of `IjkVideoPlayer.kt`:

- import block, lines near `1-40`
- helper and `setOption()`, lines near `85-115`
- `prepare()`, lines near `293-326`

Verify all of the following from the text:

- `copyModelBinToCache()` is declared `private suspend`.
- `copyModelBinToCache()` wraps the file copy in `withContext(Dispatchers.IO)`.
- `copyModelBinToCache()` catches `java.io.IOException`, logs `复制av3a模型文件失败: ${e.message}`, and returns `null` on failure.
- `setOption()` has parameter `av3aModelFile: File? = null`.
- `setOption()` contains no `context.assets.open`, no `copyTo`, and no `outputStream()` call.
- `setOption()` sets `av3a_model_path` only inside `av3aModelFile?.let { ... }`.
- `prepare()` calls `val av3aModelFile = copyModelBinToCache()` before `setOption(userAgent, effectiveProxy, av3aModelFile)`.
- `prepare()` still calls `playerInstance.prepareAsync()` after `setOption(...)`.
- No `VideoPlayer.trigger*()` methods or listener dispatch code were changed.
- No unused imports are visible from the modified file text.

Do not run a build or compile command.

- [ ] **Step 7: Review git diff**

Run:

```bash
git diff -- tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt
```

Expected diff characteristics:

- One new helper `copyModelBinToCache()`.
- `setOption()` no longer contains the asset copy try/catch.
- `prepare()` awaits the helper before applying options.
- No unrelated formatting or behavior changes.

- [ ] **Step 8: Commit the implementation**

Run:

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt
git commit -m "fix(playback): move IJK model copy to IO"
```

Expected:

- Commit succeeds.
- Only `IjkVideoPlayer.kt` is staged in this commit.

---

## Plan Self-Review

- Spec coverage: The single implementation task covers the approved scope: move only the IJK `model.bin` asset copy to IO, keep player option order, keep listener/UI dispatch on Main, and do static verification only.
- Placeholder scan: No placeholders remain. Every code step includes exact Kotlin snippets and exact file paths.
- Type consistency: `copyModelBinToCache(): File?` is consumed by `setOption(..., av3aModelFile: File?)`; both use `java.io.File`, matching existing imports.
