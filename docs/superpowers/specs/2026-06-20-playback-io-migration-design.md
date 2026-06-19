# Playback IO Migration Design

## Goal

Move only clearly blocking playback preparation work off the main thread while keeping UI, player callbacks, and listener dispatch on the main dispatcher.

This design intentionally stays conservative. The reviewed playback event pipeline already uses a Compose `rememberCoroutineScope()`-backed main scope for `VideoPlayer.trigger*()` callbacks. Those callbacks update Compose/UI state and must not move to `Dispatchers.IO`.

## Scope

Implement one code change in `IjkVideoPlayer.kt`:

- Move the `model.bin` asset copy out of `setOption()` and into a private suspend helper that runs the copy under `withContext(Dispatchers.IO)`.
- Call that helper from the existing `prepare()` coroutine before `setOption()`.
- Keep all `IjkMediaPlayer.setOption(...)`, `setDataSource(...)`, and `prepareAsync()` calls in their current playback preparation flow.

Do not change:

- `VideoPlayer.trigger*()` listener dispatch.
- Compose state update threading.
- Media3, VLC, or WebView player callback threading.
- WebView extraction, which must remain on main.
- ASR and translation dispatcher choices, which are already split between IO/Default/Main.
- `getPlayableData()` dispatcher behavior. The network helper paths reviewed either already switch to IO internally or already use `withContext(Dispatchers.IO)`.

## Current Problem

`IjkVideoPlayer.setOption()` currently performs two kinds of work:

1. File I/O: copy `assets/model.bin` to `context.cacheDir/model.bin`.
2. Player configuration: call `IjkMediaPlayer.setOption(...)` for playback, codec, sync, and ASR options.

`prepare()` runs from the injected UI coroutine scope. That means the asset copy can block the main thread before IJK preparation starts. The player configuration calls should stay in the existing preparation sequence, but the file copy belongs on IO.

## Proposed Flow

Before:

```text
prepare() on main scope
  -> setOption()
      -> copy assets/model.bin to cacheDir/model.bin
      -> player.setOption(...)
  -> player.setDataSource(...)
  -> player.prepareAsync()
```

After:

```text
prepare() on main scope
  -> copyModelBinToCache() on Dispatchers.IO
  -> setOption()
      -> player.setOption(...)
  -> player.setDataSource(...)
  -> player.prepareAsync()
```

## Implementation Details

Add a private suspend helper in `IjkVideoPlayer.kt` near `setOption()`:

```kotlin
private suspend fun copyModelBinToCache() = withContext(Dispatchers.IO) {
    val modelFile = File(context.cacheDir, "model.bin")
    context.assets.open("model.bin").use { input ->
        modelFile.outputStream().use { output ->
            input.copyTo(output)
        }
    }
}
```

Then remove the copy block from `setOption()` and call `copyModelBinToCache()` in `prepare()` before `setOption()`.

The exact helper name can match surrounding style, but the responsibilities must stay separated:

- helper: file copy only, on IO
- `setOption()`: player options only, no file I/O

## Error Handling

Keep the existing copy-failure behavior. Today `setOption()` catches `IOException`, logs `复制av3a模型文件失败: ...`, skips the `av3a_model_path` option, and continues applying the remaining player options. After the migration, the IO helper should preserve that behavior: catch `IOException` around the asset copy, log the same message, return `null`, and let `setOption()` apply `av3a_model_path` only when the helper returned a file.

Do not introduce a new `triggerError(...)` path for model copy failure in this migration. That would change playback behavior beyond the IO move.

## Main-Thread Invariants

These must remain true after implementation:

- Listener callbacks from `VideoPlayer.trigger*()` are delivered through the main scope.
- Compose state and Android View updates remain on main.
- WebView creation and interaction remain on main.
- Player API calls that are already sequenced in `prepare()` are not moved wholesale to IO.
- Mutable listener lists are still mutated and iterated through the existing main-thread lifecycle/trigger path.

## Verification

Because this repository instructs agents not to compile locally, verification is static:

1. Re-read `IjkVideoPlayer.kt` after editing.
2. Confirm the asset copy is under `withContext(Dispatchers.IO)`.
3. Confirm `copyModelBinToCache()` is awaited before `setOption()`.
4. Confirm `setOption()` contains no asset/file copy code.
5. Confirm player option order and existing preparation sequence are preserved.
6. Confirm imports are valid and no unused imports or unresolved references were introduced.
7. Confirm no listener/UI dispatch was moved to IO.

## Non-Goals

- No broad playback event pipeline refactor.
- No new dispatcher abstraction.
- No conversion of listener lists to thread-safe collections.
- No changes to Media3, VLC, WebView, ASR, translation, or ViewModel state flows.
