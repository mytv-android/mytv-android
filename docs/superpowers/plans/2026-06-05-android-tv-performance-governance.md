# Android TV Performance Governance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reduce memory pressure and rendering latency across the Android TV app by fixing WebView/resource lifetime, Compose list/key/recomposition hotspots, large EPG/IPTV cache materialization, network client churn, and lookup/index hot paths.

**Architecture:** Implement as one comprehensive performance pass, but split execution by independent subsystems so each task can be reviewed and committed separately. Keep behavior unchanged: no visual redesign, no navigation/DI migration, no benchmark module, and no local compilation. Use Sonnet subagents for task execution and review, with final integration/static checking in the main session.

**Tech Stack:** Kotlin, Android ViewModel, Jetpack Compose, AndroidView/WebView/X5 WebView, OkHttp, Kotlin Serialization, coroutines, existing `FileCacheRepository`, existing `LruMutableCache`.

---

## File Structure / Ownership Map

### Compose rendering domain

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt`
  - Replace index-dependent channel grid key and add `contentType`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt`
  - Replace index-dependent channel key while preserving existing `contentType`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsEpgSourceScreen.kt`
  - Replace index-dependent EPG source key and add `contentType`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt`
  - Convert `handleKeyEvents` map creation from `mapOf(...).apply { ... }` in recomposition to `remember` + `buildMap` with correct `put(...)` calls for API 25+ system navigation keys.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt`
  - Use non-observable layout coordinate storage and gate channel preview first-frame loading to focused/current items.

### Lifecycle / memory domain

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen.kt`
  - Add explicit WebView cleanup and avoid reload on recomposition.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen_X5.kt`
  - Apply equivalent X5 WebView cleanup.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/WebViewVideoPlayer.kt`
  - Clear JS callback references on release.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
  - Store application context and clear static singleton on `onCleared()`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt`
  - Unregister remote SP listener and clear static singleton on `onCleared()`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateViewModel.kt`
  - Clear static singleton on `onCleared()`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DnsUtils.kt`
  - Add bounded cleanup for DNS cache.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`
  - Replace unbounded regex cache with existing `LruMutableCache`.

### Network / IO / cache domain

- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/network/OkHttpExtensions.kt`
  - Add shared `OkHttpClient` with dynamic DNS lookup and streamed local `ResponseBody` helpers.
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/FileCacheRepository.kt`
  - Replace `InputStream.available()` cache-empty check with cache file length check and close refresh streams after copy.
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/fetcher/XmlGzEpgFetcher.kt`
  - Buffer GZIP stream and close `ResponseBody` when the returned stream closes.
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt`
  - Remove `ByteArrayOutputStream` / `ByteArrayInputStream` JSON staging; write EPG JSON to temp file and return its stream.
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/IptvRepository.kt`
  - Move cache JSON read/write to stream APIs while preserving JS transform string path.

### Lookup / state domain

- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/entities/epg/EpgList.kt`
  - Build per-list lookup index for EPG matching.
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/ChannelAlias.kt`
  - Build lowercase alias/suffix lookup indexes on refresh.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt`
  - Guard manual refresh writes so unchanged values do not trigger snapshot writes.
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/parser/StalkerPortalJsonParser.kt`
  - Hoist regex and use mutable map for group mapping.
- Defer unless a low-risk path is obvious: `tv/src/main/java/top/yogiczy/mytv/tv/utlis/HttpServer.kt`
  - Avoid broad async rewrites if AndroidAsync response thread ownership is unclear. Only replace unmanaged `CoroutineScope(Dispatchers.IO).launch` with an owned scope if it does not change response timing.

---

## Task 1: Fix Compose Lazy keys and content types

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsEpgSourceScreen.kt`

- [ ] **Step 1: Inspect current key call sites**

Use PowerShell, not Gradle:

```powershell
$files = @(
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsEpgSourceScreen.kt"
)
foreach ($f in $files) {
  "--- $f"
  Select-String -Path $f -Pattern "itemsIndexed|key =|contentType" -Context 2,2
}
```

Expected: show `channel.hash * 31 + index` in Search/EPG grid and `epgSource.hashCode() * 31 + index` in Settings EPG source list.

- [ ] **Step 2: Update SearchResult channel key**

In `SearchResult.kt`, replace the `itemsIndexed` call using `channel.hash * 31 + index` with:

```kotlin
itemsIndexed(
    items = channelList,
    key = { _, channel -> channel.hash },
    contentType = { _, _ -> "channel" },
) { index, channel ->
```

Keep the item body unchanged.

- [ ] **Step 3: Update EpgGuideCombinedGrid channel key**

In `EpgGuideCombinedGrid.kt`, keep the existing `contentType = { _, _ -> "channel" }` and change only the key:

```kotlin
itemsIndexed(
    items = channelList,
    key = { _, channel -> channel.hash },
    contentType = { _, _ -> "channel" },
) { index, channel ->
```

- [ ] **Step 4: Update SettingsEpgSourceScreen EPG source key**

In `SettingsEpgSourceScreen.kt`, replace the index-dependent key with a stable item key and add content type:

```kotlin
itemsIndexed(
    epgSourceList,
    key = { _, epgSource -> epgSource.hashCode() },
    contentType = { _, _ -> "epg_source" },
) { index, epgSource ->
```

- [ ] **Step 5: Static check the modified snippets**

Run:

```powershell
$files = @(
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsEpgSourceScreen.kt"
)
foreach ($f in $files) {
  "--- $f"
  Select-String -Path $f -Pattern "hash \* 31 \+ index|contentType =|key =" -Context 1,1
}
```

Expected: no remaining `hash * 31 + index` in these three files; each changed lazy list has stable key and appropriate `contentType`.

- [ ] **Step 6: Commit Task 1**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsEpgSourceScreen.kt
git commit -m "fix: stabilize lazy list keys"
```

Commit message body must include:

```text
Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>
```

---

## Task 2: Reduce `handleKeyEvents` map allocation

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt:304-465`

- [ ] **Step 1: Preserve existing key behavior before editing**

Use PowerShell to inspect the function:

```powershell
$path = "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt"
$lines = Get-Content -Path $path
for ($i = 303; $i -lt 465; $i++) { "{0}`t{1}" -f ($i + 1), $lines[$i] }
```

Expected: the convenience overload builds three `mapOf(...)` values inside `composed {}`.

- [ ] **Step 2: Add map builder helpers below the first map-based `handleKeyEvents` overload and above the convenience overload**

Insert these helpers in `ModifierUtils.kt` before `fun Modifier.handleKeyEvents(onLeft: ...`:

```kotlin
private fun buildDirectionalKeyTapMap(
    onLeft: (() -> Unit)?,
    onRight: (() -> Unit)?,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    onSelect: (() -> Unit)?,
    onLongLeft: (() -> Unit)?,
    onLongRight: (() -> Unit)?,
    onLongUp: (() -> Unit)?,
    onLongDown: (() -> Unit)?,
    onLongSelect: (() -> Unit)?,
    onSettings: (() -> Unit)?,
    onNumber: ((Int) -> Unit)?,
): Map<Int, (() -> Unit)?> = buildMap {
    put(KeyEvent.KEYCODE_DPAD_LEFT, onLeft)
    put(KeyEvent.KEYCODE_DPAD_RIGHT, onRight)
    put(KeyEvent.KEYCODE_DPAD_UP, onUp)
    put(KeyEvent.KEYCODE_CHANNEL_UP, onUp)
    put(KeyEvent.KEYCODE_DPAD_DOWN, onDown)
    put(KeyEvent.KEYCODE_CHANNEL_DOWN, onDown)
    put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, onUp)
    put(KeyEvent.KEYCODE_PAGE_UP, onUp)
    put(KeyEvent.KEYCODE_PLUS, onUp)
    put(KeyEvent.KEYCODE_NUMPAD_ADD, onUp)
    put(KeyEvent.KEYCODE_MEDIA_NEXT, onDown)
    put(KeyEvent.KEYCODE_PAGE_DOWN, onDown)
    put(KeyEvent.KEYCODE_MINUS, onDown)
    put(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, onDown)
    put(KeyEvent.KEYCODE_DPAD_CENTER, onSelect)
    put(KeyEvent.KEYCODE_ENTER, onSelect)
    put(KeyEvent.KEYCODE_NUMPAD_ENTER, onSelect)
    put(KeyEvent.KEYCODE_MENU, onSettings)
    put(KeyEvent.KEYCODE_SETTINGS, onSettings)
    put(KeyEvent.KEYCODE_HELP, onSettings)
    put(KeyEvent.KEYCODE_H, onSettings)
    put(KeyEvent.KEYCODE_L, onLongSelect)
    put(KeyEvent.KEYCODE_W, onLongUp)
    put(KeyEvent.KEYCODE_S, onLongDown)
    put(KeyEvent.KEYCODE_A, onLongLeft)
    put(KeyEvent.KEYCODE_D, onLongRight)
    put(KeyEvent.KEYCODE_0, onNumber?.let { { it(0) } })
    put(KeyEvent.KEYCODE_1, onNumber?.let { { it(1) } })
    put(KeyEvent.KEYCODE_2, onNumber?.let { { it(2) } })
    put(KeyEvent.KEYCODE_3, onNumber?.let { { it(3) } })
    put(KeyEvent.KEYCODE_4, onNumber?.let { { it(4) } })
    put(KeyEvent.KEYCODE_5, onNumber?.let { { it(5) } })
    put(KeyEvent.KEYCODE_6, onNumber?.let { { it(6) } })
    put(KeyEvent.KEYCODE_7, onNumber?.let { { it(7) } })
    put(KeyEvent.KEYCODE_8, onNumber?.let { { it(8) } })
    put(KeyEvent.KEYCODE_9, onNumber?.let { { it(9) } })
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT, onLeft)
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT, onRight)
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP, onUp)
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN, onDown)
    }
}

private fun buildDirectionalKeyLongTapMap(
    onLongLeft: (() -> Unit)?,
    onLongRight: (() -> Unit)?,
    onLongUp: (() -> Unit)?,
    onLongDown: (() -> Unit)?,
    onLongSelect: (() -> Unit)?,
): Map<Int, (() -> Unit)?> = buildMap {
    put(KeyEvent.KEYCODE_DPAD_LEFT, onLongLeft)
    put(KeyEvent.KEYCODE_DPAD_RIGHT, onLongRight)
    put(KeyEvent.KEYCODE_DPAD_UP, onLongUp)
    put(KeyEvent.KEYCODE_CHANNEL_UP, onLongUp)
    put(KeyEvent.KEYCODE_DPAD_DOWN, onLongDown)
    put(KeyEvent.KEYCODE_CHANNEL_DOWN, onLongDown)
    put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, onLongUp)
    put(KeyEvent.KEYCODE_PAGE_UP, onLongUp)
    put(KeyEvent.KEYCODE_PLUS, onLongUp)
    put(KeyEvent.KEYCODE_NUMPAD_ADD, onLongUp)
    put(KeyEvent.KEYCODE_MEDIA_NEXT, onLongDown)
    put(KeyEvent.KEYCODE_PAGE_DOWN, onLongDown)
    put(KeyEvent.KEYCODE_MINUS, onLongDown)
    put(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, onLongDown)
    put(KeyEvent.KEYCODE_ENTER, onLongSelect)
    put(KeyEvent.KEYCODE_NUMPAD_ENTER, onLongSelect)
    put(KeyEvent.KEYCODE_DPAD_CENTER, onLongSelect)
}

private fun buildDirectionalKeyContinuousLongTapMap(
    onContinuousLongLeft: (() -> Unit)?,
    onContinuousLongRight: (() -> Unit)?,
    onContinuousLongUp: (() -> Unit)?,
    onContinuousLongDown: (() -> Unit)?,
    onContinuousLongSelect: (() -> Unit)?,
): Map<Int, (() -> Unit)?> = buildMap {
    put(KeyEvent.KEYCODE_DPAD_LEFT, onContinuousLongLeft)
    put(KeyEvent.KEYCODE_DPAD_RIGHT, onContinuousLongRight)
    put(KeyEvent.KEYCODE_DPAD_UP, onContinuousLongUp)
    put(KeyEvent.KEYCODE_CHANNEL_UP, onContinuousLongUp)
    put(KeyEvent.KEYCODE_DPAD_DOWN, onContinuousLongDown)
    put(KeyEvent.KEYCODE_CHANNEL_DOWN, onContinuousLongDown)
    put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, onContinuousLongUp)
    put(KeyEvent.KEYCODE_PAGE_UP, onContinuousLongUp)
    put(KeyEvent.KEYCODE_PLUS, onContinuousLongUp)
    put(KeyEvent.KEYCODE_NUMPAD_ADD, onContinuousLongUp)
    put(KeyEvent.KEYCODE_MEDIA_NEXT, onContinuousLongDown)
    put(KeyEvent.KEYCODE_PAGE_DOWN, onContinuousLongDown)
    put(KeyEvent.KEYCODE_MINUS, onContinuousLongDown)
    put(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, onContinuousLongDown)
    put(KeyEvent.KEYCODE_ENTER, onContinuousLongSelect)
    put(KeyEvent.KEYCODE_NUMPAD_ENTER, onContinuousLongSelect)
    put(KeyEvent.KEYCODE_DPAD_CENTER, onContinuousLongSelect)
}
```

Important: use `put(...)`, not `KeyEvent.KEYCODE_... to ...` inside `apply`; the current API 25+ block is a no-op because `to` creates pairs but does not insert them.

- [ ] **Step 3: Replace inline maps with remembered helper results**

Inside the existing `composed {}` body, before `Modifier.handleKeyEvents(...)`, add:

```kotlin
val onKeyTap = remember(
    onLeft, onRight, onUp, onDown, onSelect, onLongLeft, onLongRight,
    onLongUp, onLongDown, onLongSelect, onSettings, onNumber,
) {
    buildDirectionalKeyTapMap(
        onLeft = onLeft,
        onRight = onRight,
        onUp = onUp,
        onDown = onDown,
        onSelect = onSelect,
        onLongLeft = onLongLeft,
        onLongRight = onLongRight,
        onLongUp = onLongUp,
        onLongDown = onLongDown,
        onLongSelect = onLongSelect,
        onSettings = onSettings,
        onNumber = onNumber,
    )
}
val onKeyLongTap = remember(onLongLeft, onLongRight, onLongUp, onLongDown, onLongSelect) {
    buildDirectionalKeyLongTapMap(onLongLeft, onLongRight, onLongUp, onLongDown, onLongSelect)
}
val onKeyContinuousLongTap = remember(
    onContinuousLongLeft,
    onContinuousLongRight,
    onContinuousLongUp,
    onContinuousLongDown,
    onContinuousLongSelect,
) {
    buildDirectionalKeyContinuousLongTapMap(
        onContinuousLongLeft,
        onContinuousLongRight,
        onContinuousLongUp,
        onContinuousLongDown,
        onContinuousLongSelect,
    )
}
```

Then replace the current `onKeyTap = mapOf(...), onKeyLongTap = mapOf(...), onKeyContinuousLongTap = mapOf(...)` arguments with:

```kotlin
onKeyTap = onKeyTap,
onKeyLongTap = onKeyLongTap,
onKeyContinuousLongTap = onKeyContinuousLongTap,
```

- [ ] **Step 4: Static check for no stale no-op system nav block**

Run:

```powershell
$path = "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt"
Select-String -Path $path -Pattern "KEYCODE_SYSTEM_NAVIGATION|buildDirectionalKey|onKeyTap = mapOf|onKeyLongTap = mapOf|onKeyContinuousLongTap = mapOf" -Context 1,1
```

Expected: `KEYCODE_SYSTEM_NAVIGATION_*` appears inside `put(...)` statements in `buildDirectionalKeyTapMap`; no inline `onKeyTap = mapOf` remains in the convenience overload.

- [ ] **Step 5: Commit Task 2**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt
git commit -m "fix: reduce TV key event modifier allocations"
```

Add commit footer:

```text
Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>
```

---

## Task 3: Reduce per-item channel preview work and layout-state recomposition

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt`

- [ ] **Step 1: Replace observable `LayoutCoordinates` state with non-observable holder**

In `ChannelsChannelItem.kt`, add this private holder near the top-level composables:

```kotlin
private class ValueRef<T>(var value: T? = null)
```

Replace:

```kotlin
var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
```

with:

```kotlin
val coords = remember { ValueRef<LayoutCoordinates>() }
```

Replace:

```kotlin
.onGloballyPositioned { coords = it }
```

with:

```kotlin
.onGloballyPositioned { coords.value = it }
```

Replace:

```kotlin
val c = coords
```

with:

```kotlin
val c = coords.value
```

- [ ] **Step 2: Gate channel preview loading to focused items**

In `ChannelsChannelItem`, update the image call from:

```kotlin
ChannelsChannelItemImage(
    modifier = Modifier.aspectRatio(16 / 9f),
    channelProvider = channelProvider,
)
```

to:

```kotlin
ChannelsChannelItemImage(
    modifier = Modifier.aspectRatio(16 / 9f),
    channelProvider = channelProvider,
    isShowPreviewProvider = { isFocused || isCurrentPlaying },
)
```

In `ChannelsChannelImmersiveItem`, update the `ChannelsChannelItemImage` call to pass:

```kotlin
isShowPreviewProvider = { isFocused },
```

Keep logo loading unchanged; it already waits for `LocalListScrolling` to become false.

- [ ] **Step 3: Fix preview effect key so setting/focus changes can start or stop loading**

In `ChannelsChannelItemImage`, replace:

```kotlin
LaunchedEffect(channel) {
```

with:

```kotlin
LaunchedEffect(channel, showChannelPreview) {
```

Keep the body logic:

```kotlin
preview = null
if (showChannelPreview) {
    val line = channel.lineList.firstOrNull { line ->
        Configs.iptvChannelLinePlayableUrlList.contains(line.url) && line.hybridType == ChannelLine.HybridType.None
    } ?: channel.lineList.firstOrNull { line ->
        Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost()) && line.hybridType == ChannelLine.HybridType.None
    } ?: channel.lineList.first()
    preview = withContext(Dispatchers.IO) {
        M3u8AnalysisUtil.getFirstFrame(line)
    }
}
```

- [ ] **Step 4: Static check Task 3**

Run:

```powershell
$path = "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt"
Select-String -Path $path -Pattern "ValueRef|onGloballyPositioned|coords.value|isShowPreviewProvider|LaunchedEffect\(channel, showChannelPreview\)" -Context 1,1
```

Expected: non-observable `ValueRef` is used for coordinates, preview provider is passed by the two channel item containers, and preview effect key includes `showChannelPreview`.

- [ ] **Step 5: Commit Task 3**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt
git commit -m "fix: reduce channel item preview and layout churn"
```

Add commit footer.

---

## Task 4: Add explicit WebView cleanup and JS callback release

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen_X5.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/WebViewVideoPlayer.kt`

- [ ] **Step 1: Add safe cleanup helper for system WebView**

In `WebViewScreen.kt`, add imports if missing:

```kotlin
import androidx.compose.runtime.DisposableEffect
import android.os.Build
```

Add this helper near `onLog` or below `WebViewScreen`:

```kotlin
private fun WebView.releaseForCompose() {
    runCatching { stopLoading() }
    runCatching { loadUrl("about:blank") }
    runCatching { clearHistory() }
    runCatching { (parent as? ViewGroup)?.removeView(this) }
    runCatching { destroy() }
}
```

Keep visible `MyWebView(it)` using the AndroidView context because `CookieManager.setAcceptThirdPartyCookies(this, true)` is tied to the visible WebView; do not switch visible WebViews to `applicationContext` unless verified separately.

- [ ] **Step 2: Track and destroy WebViewScreen WebView**

In `WebViewScreen`, before `AndroidView`, add:

```kotlin
var webViewRef by remember { mutableStateOf<MyWebView?>(null) }
```

Inside `factory = { ... }`, change:

```kotlin
MyWebView(it).apply {
```

to:

```kotlin
MyWebView(it).apply {
    webViewRef = this
```

After the `AndroidView(...)` call, add:

```kotlin
DisposableEffect(Unit) {
    onDispose {
        webViewPlayer.setSystemWebView(null)
        webViewRef?.releaseForCompose()
        webViewRef = null
    }
}
```

If `setSystemWebView(null)` does not currently accept nullable, change its parameter in `WebViewVideoPlayer.kt` to nullable and handle null safely.

- [ ] **Step 3: Avoid reloading WebView on unrelated recompositions**

Replace the `AndroidView` update:

```kotlin
update = { it.loadUrl(url) },
```

with:

```kotlin
update = { webView ->
    if (webView.url != url) webView.loadUrl(url)
},
```

This preserves URL changes but avoids reloads triggered by placeholder/focus recomposition.

- [ ] **Step 4: Gate WebView debugging to debug builds**

Replace:

```kotlin
WebView.setWebContentsDebuggingEnabled(true)
```

with:

```kotlin
if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
```

Add `import top.yogiczy.mytv.tv.BuildConfig` if needed.

- [ ] **Step 5: Apply equivalent cleanup to X5 WebView**

In `WebViewScreen_X5.kt`, add equivalent `DisposableEffect`, `webViewRef`, `releaseForCompose` helper for `MyWebView_X5`, and guarded `update` URL loading. X5 WebView APIs differ; use the methods available on `MyWebView_X5`:

```kotlin
private fun MyWebView_X5.releaseForCompose() {
    runCatching { stopLoading() }
    runCatching { loadUrl("about:blank") }
    runCatching { clearHistory() }
    runCatching { (parent as? ViewGroup)?.removeView(this) }
    runCatching { destroy() }
}
```

If a method is not available on X5, remove only that method call and keep the rest.

- [ ] **Step 6: Clear JS interface callbacks on WebViewVideoPlayer release**

In `WebViewVideoPlayer.kt`, update `release()` to clear callback references:

```kotlin
override fun release() {
    super.release()
    evaluateJs = null
    jsInterface.onCloseTempChannelScreen = null
    jsInterface.onUpdatePlaceholderVisible = null
    jsInterface.onLogCallback = null
}
```

If any of those properties are non-nullable, change them to nullable with safe call sites in the JS interface methods.

- [ ] **Step 7: Static check WebView cleanup**

Run:

```powershell
$files = @(
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen_X5.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/WebViewVideoPlayer.kt"
)
foreach ($f in $files) {
  "--- $f"
  Select-String -Path $f -Pattern "DisposableEffect|releaseForCompose|destroy\(|about:blank|setWebContentsDebuggingEnabled|onCloseTempChannelScreen = null|onUpdatePlaceholderVisible = null|onLogCallback = null" -Context 1,1
}
```

Expected: both WebView screens destroy their WebView on dispose and `WebViewVideoPlayer.release()` clears JS callbacks.

- [ ] **Step 8: Commit Task 4**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen_X5.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/WebViewVideoPlayer.kt
git commit -m "fix: release webview resources on dispose"
```

Add commit footer.

---

## Task 5: Clear static ViewModel instances and listener references

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateViewModel.kt`

- [ ] **Step 1: MainViewModel stores application context**

In `MainViewModel.kt`, replace:

```kotlin
it.context = LocalContext.current
```

with:

```kotlin
it.context = LocalContext.current.applicationContext
```

- [ ] **Step 2: MainViewModel clears static reference in `onCleared()`**

Add inside `class MainViewModel : ViewModel()` before the companion object:

```kotlin
override fun onCleared() {
    context = null
    if (instance === this) instance = null
    super.onCleared()
}
```

- [ ] **Step 3: SettingsViewModel unregisters remote listener and clears static reference**

Add inside `class SettingsViewModel : ViewModel()` before the companion object:

```kotlin
override fun onCleared() {
    SP.setOnRemoteChangeListener(null)
    if (instance === this) instance = null
    super.onCleared()
}
```

- [ ] **Step 4: UpdateViewModel clears static reference**

Add inside `class UpdateViewModel : ViewModel()` before its companion object:

```kotlin
override fun onCleared() {
    if (instance === this) instance = null
    super.onCleared()
}
```

- [ ] **Step 5: Static check ViewModel cleanup**

Run:

```powershell
$files = @(
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateViewModel.kt"
)
foreach ($f in $files) {
  "--- $f"
  Select-String -Path $f -Pattern "onCleared|applicationContext|setOnRemoteChangeListener\(null\)|instance === this" -Context 1,1
}
```

Expected: each static singleton ViewModel has `onCleared()`, MainViewModel uses application context, and SettingsViewModel unregisters the remote SP listener.

- [ ] **Step 6: Commit Task 5**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateViewModel.kt
git commit -m "fix: clear static viewmodel references"
```

Add commit footer.

---

## Task 6: Bound long-lived caches

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DnsUtils.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`

- [ ] **Step 1: Add DnsUtils cache cap**

In `DnsUtils.kt`, add:

```kotlin
private const val MAX_CACHE_SIZE = 200
```

Add a cleanup helper inside `object DnsUtils`:

```kotlin
private fun evictExpiredAndOverflowEntries(now: Long = System.currentTimeMillis()) {
    cache.entries.removeAll { it.value.expireTimeMs <= now }
    if (cache.size <= MAX_CACHE_SIZE) return
    cache.keys.take(cache.size - MAX_CACHE_SIZE).forEach { key ->
        cache.remove(key)
    }
}
```

Call it at the beginning of the public resolve/lookup function that inserts into `cache`:

```kotlin
evictExpiredAndOverflowEntries(now)
```

Use the same `now` value already used for TTL decisions if present.

- [ ] **Step 2: Replace Media3 regex cache with LruMutableCache**

In `Media3VideoPlayer.kt`, add import:

```kotlin
import top.yogiczy.mytv.core.data.utils.LruMutableCache
```

Replace:

```kotlin
private val regexCache = ConcurrentHashMap<String, Regex>()
```

with:

```kotlin
private val regexCache = LruMutableCache<String, Regex>(64)
```

Keep existing `regexCache.getOrPut(pattern) { Regex(pattern) }` call unchanged if `LruMutableCache` exposes `getOrPut`.

- [ ] **Step 3: Static check cache bounds**

Run:

```powershell
Select-String -Path "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DnsUtils.kt" -Pattern "MAX_CACHE_SIZE|evictExpiredAndOverflowEntries|cache.remove" -Context 1,1
Select-String -Path "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt" -Pattern "LruMutableCache|regexCache|getOrPut" -Context 1,1
```

Expected: DNS cache has an explicit max size and Media3 regex cache uses `LruMutableCache<String, Regex>(64)`.

- [ ] **Step 4: Commit Task 6**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DnsUtils.kt \
        tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt
git commit -m "fix: bound long-lived runtime caches"
```

Add commit footer.

---

## Task 7: Reuse OkHttpClient and reduce local URI full-buffer reads

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/network/OkHttpExtensions.kt`

- [ ] **Step 1: Add shared client and dynamic DNS helper**

Add imports if missing:

```kotlin
import okhttp3.Dns
import okhttp3.JavaNetCookieJar
import java.net.InetAddress
import java.net.CookieManager
```

Add file-level shared client before `Call.await()`:

```kotlin
private val sharedOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .cookieJar(JavaNetCookieJar(CookieManager()))
        .sslSocketFactory(
            TrustAllSSLSocketFactory.sslSocketFactory,
            TrustAllSSLSocketFactory.trustManager,
        )
        .hostnameVerifier { _, _ -> true }
        .followRedirects(true)
        .dns(DynamicDns)
        .build()
}

private object DynamicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val customDns = top.yogiczy.mytv.core.data.utils.SP.getString("VIDEO_PLAYER_DNS", "")
        if (!customDns.isNullOrBlank()) {
            try {
                val resolver = org.xbill.DNS.SimpleResolver(customDns)
                resolver.setTimeout(3)
                val lookup = org.xbill.DNS.Lookup(hostname, org.xbill.DNS.Type.A)
                lookup.setResolver(resolver)
                val records = lookup.run()
                if (lookup.result == org.xbill.DNS.Lookup.SUCCESSFUL && records != null) {
                    val addresses = records.filterIsInstance<org.xbill.DNS.ARecord>().map { it.address }
                    if (addresses.isNotEmpty()) return addresses
                }
            } catch (ex: Exception) {
                top.yogiczy.mytv.core.data.utils.Logger.create("OkHttpExtensions")
                    .e("DNS resolve exception", ex)
            }
        }
        return Dns.SYSTEM.lookup(hostname)
    }
}
```

- [ ] **Step 2: Use shared client in `String.request`**

Replace the per-request `OkHttpClient.Builder()` block with:

```kotlin
val request = Request.Builder()
    .url(url)
    .let(effectiveBuilder)
    .build()

val response = sharedOkHttpClient.newCall(request).await()
```

Keep the Basic auth URL rewrite and success check unchanged.

- [ ] **Step 3: Add streaming ResponseBody helper**

Add helper inside `OkHttpExtensions.kt`:

```kotlin
private fun streamingResponseBody(
    contentType: okhttp3.MediaType?,
    contentLength: Long = -1L,
    openStream: () -> java.io.InputStream,
): ResponseBody = object : ResponseBody() {
    override fun contentType() = contentType
    override fun contentLength() = contentLength
    override fun byteStream() = openStream()
}
```

- [ ] **Step 4: Replace `readBytes()` in local URI handlers**

For `requestFile`, use:

```kotlin
val file = java.io.File(path)
val body = streamingResponseBody(
    contentType = URLConnection.guessContentTypeFromName(path)?.toMediaTypeOrNull(),
    contentLength = file.length(),
) { file.inputStream() }
body.use { action(it) }
```

For `requestContent`, use:

```kotlin
val mediaType = context.contentResolver.getType(uri)?.toMediaTypeOrNull()
    ?: URLConnection.guessContentTypeFromName(uri.lastPathSegment)?.toMediaTypeOrNull()
val length = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
val body = streamingResponseBody(mediaType, length) {
    context.contentResolver.openInputStream(uri) ?: throw IOException("Unable to open content uri: $uri")
}
body.use { action(it) }
```

For `requestAsset`, keep `readBytes()` if compressed assets make length/FD ownership risky, or use a streaming body with unknown length:

```kotlin
val body = streamingResponseBody(
    contentType = URLConnection.guessContentTypeFromName(url)?.toMediaTypeOrNull(),
    contentLength = -1L,
) { context.assets.open(url) }
body.use { action(it) }
```

- [ ] **Step 5: Static check OkHttpExtensions**

Run:

```powershell
$path = "core/data/src/main/java/top/yogiczy/mytv/core/data/network/OkHttpExtensions.kt"
Select-String -Path $path -Pattern "sharedOkHttpClient|DynamicDns|OkHttpClient.Builder|readBytes\(|streamingResponseBody|body.use" -Context 1,1
```

Expected: exactly one shared `OkHttpClient.Builder`; no `readBytes()` in `requestFile` or `requestContent`; local response bodies are closed with `use`.

- [ ] **Step 6: Commit Task 7**

```bash
git add core/data/src/main/java/top/yogiczy/mytv/core/data/network/OkHttpExtensions.kt
git commit -m "fix: reuse network client and stream local responses"
```

Add commit footer.

---

## Task 8: Fix FileCacheRepository stream handling and GZIP ownership

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/FileCacheRepository.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/fetcher/XmlGzEpgFetcher.kt`

- [ ] **Step 1: Close refresh streams after cache copy**

In `FileCacheRepository.setCacheInputStream`, replace:

```kotlin
tempFile.outputStream().use { data.copyTo(it) }
```

with:

```kotlin
data.use { input ->
    tempFile.outputStream().use { output -> input.copyTo(output) }
}
```

- [ ] **Step 2: Replace `available()` cache-empty check**

Replace:

```kotlin
if (data == null || data.available() == 0) {
```

with:

```kotlin
if (data == null || getCacheFile().length() == 0L) {
```

- [ ] **Step 3: Wrap GZIP stream and close ResponseBody**

In `XmlGzEpgFetcher.kt`, add:

```kotlin
import java.io.BufferedInputStream
import java.io.FilterInputStream
```

Replace:

```kotlin
GZIPInputStream(body.byteStream())
```

with:

```kotlin
object : FilterInputStream(GZIPInputStream(BufferedInputStream(body.byteStream(), 8192))) {
    override fun close() {
        try {
            super.close()
        } finally {
            body.close()
        }
    }
}
```

- [ ] **Step 4: Static check stream handling**

Run:

```powershell
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/FileCacheRepository.kt" -Pattern "data.use|getCacheFile\(\).length\(\)|available\(\)" -Context 1,1
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/fetcher/XmlGzEpgFetcher.kt" -Pattern "BufferedInputStream|FilterInputStream|body.close|GZIPInputStream" -Context 1,1
```

Expected: no `data.available()` cache-empty check remains; GZIP stream closes the `ResponseBody`.

- [ ] **Step 5: Commit Task 8**

```bash
git add core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/FileCacheRepository.kt \
        core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/fetcher/XmlGzEpgFetcher.kt
git commit -m "fix: close cache streams and gzip responses"
```

Add commit footer.

---

## Task 9: Stream EPG/IPTV cache JSON instead of staging full strings/byte arrays

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/IptvRepository.kt`

- [ ] **Step 1: Replace EPG `ByteArrayOutputStream` staging with temp file stream**

In `EpgRepository.kt`, remove imports:

```kotlin
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
```

Add import:

```kotlin
import java.io.File
```

Replace `refreshAsStream()` body after the empty check with:

```kotlin
val tempFile = File.createTempFile("epg", ".json", Globals.cacheDir)
try {
    tempFile.outputStream().use { output ->
        Globals.json.encodeToStream(epgList, output)
    }
    return tempFile.inputStream()
} finally {
    tempFile.deleteOnExit()
}
```

Important: `FileCacheRepository.setCacheInputStream()` will close the returned stream after copying. Because `deleteOnExit()` is weak on Android, Task 9 may instead introduce a local close-wrapper if needed:

```kotlin
return object : java.io.FilterInputStream(tempFile.inputStream()) {
    override fun close() {
        try {
            super.close()
        } finally {
            tempFile.delete()
        }
    }
}
```

Use the close-wrapper version if implementing this task.

- [ ] **Step 2: Convert IPTV refresh to return InputStream**

In `IptvRepository.kt`, add imports:

```kotlin
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
```

Change:

```kotlin
private suspend fun refresh(
    transform: suspend ((List<IptvParser.ChannelItem>) -> List<IptvParser.ChannelItem>) = { it -> it },
): String {
```

to:

```kotlin
@OptIn(ExperimentalSerializationApi::class)
private suspend fun refreshAsStream(
    transform: suspend ((List<IptvParser.ChannelItem>) -> List<IptvParser.ChannelItem>) = { it -> it },
): InputStream {
```

Inside `measureTimedValue`, replace:

```kotlin
Globals.json.encodeToString(withContext(Dispatchers.Default) {
    runCatching { transform(processedList) }
        .getOrDefault(processedList)
        .toChannelGroupList()
})
```

with:

```kotlin
val groupList = withContext(Dispatchers.Default) {
    runCatching { transform(processedList) }
        .getOrDefault(processedList)
        .toChannelGroupList()
}
val tempFile = File.createTempFile("iptv", ".json", Globals.cacheDir)
try {
    tempFile.outputStream().use { output -> Globals.json.encodeToStream(groupList, output) }
    object : FilterInputStream(tempFile.inputStream()) {
        override fun close() {
            try {
                super.close()
            } finally {
                tempFile.delete()
            }
        }
    }
} catch (ex: Exception) {
    tempFile.delete()
    throw ex
}
```

- [ ] **Step 3: Decode IPTV cache from stream**

Replace `getChannelGroupList()` cache call:

```kotlin
val json = getOrRefresh({ lastModified, _ -> isExpired(lastModified, cacheTime) }) {
    refresh { transform(it) }
}

return Globals.json.decodeFromString<ChannelGroupList>(json).also { groupList ->
```

with:

```kotlin
val stream = getOrRefreshInputStream(
    { lastModified, _ -> isExpired(lastModified, cacheTime) },
) {
    refreshAsStream { transform(it) }
}

return stream.use { Globals.json.decodeFromStream<ChannelGroupList>(it) }.also { groupList ->
```

Keep `transform()` JS path unchanged because it must pass JSON through JS as a string.

- [ ] **Step 4: Static check EPG/IPTV stream conversion**

Run:

```powershell
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt" -Pattern "ByteArrayOutputStream|ByteArrayInputStream|File.createTempFile|FilterInputStream|encodeToStream" -Context 1,1
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/IptvRepository.kt" -Pattern "refreshAsStream|getOrRefreshInputStream|decodeFromStream|encodeToStream|encodeToString" -Context 1,1
```

Expected: EPG no longer imports/uses `ByteArrayOutputStream` or `ByteArrayInputStream`; IPTV cache path uses stream APIs while JS transform still uses `encodeToString`.

- [ ] **Step 5: Commit Task 9**

```bash
git add core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt \
        core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/IptvRepository.kt
git commit -m "fix: stream epg and iptv cache serialization"
```

Add commit footer.

---

## Task 10: Add EPG and channel alias lookup indexes

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/entities/epg/EpgList.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/utils/ChannelAlias.kt`

- [ ] **Step 1: Add EPG lookup index to `EpgList`**

In `EpgList.kt`, add an ignored lazy index property inside the data class body:

```kotlin
@kotlinx.serialization.Transient
private val matchIndex: Map<String, Epg> by lazy(LazyThreadSafetyMode.PUBLICATION) {
    buildMap {
        value.forEach { epg ->
            if (epg.id.isNotBlank()) put(epg.id.lowercase(), epg)
            epg.channelList.forEach { channelName ->
                if (channelName.isNotBlank()) putIfAbsent(channelName.lowercase(), epg)
            }
        }
    }
}
```

Because `EpgList` currently has only a primary constructor and companion object, this means changing it to:

```kotlin
data class EpgList(
    val value: List<Epg> = emptyList(),
) : List<Epg> by value {
    @kotlinx.serialization.Transient
    private val matchIndex: Map<String, Epg> by lazy(LazyThreadSafetyMode.PUBLICATION) { ... }

    fun matchIndexed(channel: Channel): Epg? { ... }

    companion object { ... }
}
```

- [ ] **Step 2: Use index in `match` with original fallback semantics**

Add method:

```kotlin
private fun matchIndexed(channel: Channel): Epg? {
    val keys = listOf(
        channel.epgID,
        channel.epgName,
        channel.standardName,
        channel.name,
    )
    keys.forEach { key ->
        if (key.isNotBlank()) {
            matchIndex[key.lowercase()]?.let { return it }
        }
    }
    return null
}
```

Then replace the `firstOrNull` block in companion `match()` with:

```kotlin
val indexed = matchIndexed(channel)
indexed ?: firstOrNull { epg ->
    epg.id.equals(epgID, ignoreCase = true) ||
        epg.channelList.any {
            it.equals(epgName, ignoreCase = true) ||
                it.equals(standardName, ignoreCase = true) ||
                it.equals(displayName, ignoreCase = true)
        }
} ?: Epg()
```

Keep `matchCache` for repeated calls.

- [ ] **Step 3: Add ChannelAlias lookup caches**

In `ChannelAlias.kt`, add fields:

```kotlin
private var aliasLookupMap = emptyMap<String, String>()
private var normalizedSuffixes = emptyList<String>()
```

Add helper:

```kotlin
private fun rebuildLookups() {
    normalizedSuffixes = _aliasMap.getOrElse("__suffix") { emptyList() } +
        defaultAlias.getOrElse("__suffix") { emptyList() }
    aliasLookupMap = buildMap {
        fun addAliases(map: Map<String, List<String>>) {
            map.forEach { (name, aliases) ->
                if (name == "__suffix") return@forEach
                put(name.lowercase(), name)
                aliases.forEach { alias -> put(alias.lowercase(), name) }
            }
        }
        addAliases(defaultAlias)
        addAliases(_aliasMap)
    }
}
```

In `refresh()`, after `_aliasMap = ...`, add:

```kotlin
rebuildLookups()
```

Update `getNormalizedSuffixes()`:

```kotlin
private fun getNormalizedSuffixes(): List<String> = normalizedSuffixes
```

Update `findAliasName()`:

```kotlin
private fun findAliasName(name: String): String? = aliasLookupMap[name.lowercase()]
```

- [ ] **Step 4: Ensure default alias lookup initializes before first refresh**

Because `refresh()` may not run before `standardChannelName()`, add lazy initialization inside `standardChannelName` before using suffixes:

```kotlin
if (aliasLookupMap.isEmpty() && normalizedSuffixes.isEmpty()) rebuildLookups()
```

Place it inside the `nameCache.getOrPut(name) { ... }` block before `val normalizedSuffixes = getNormalizedSuffixes()`.

- [ ] **Step 5: Static check indexes**

Run:

```powershell
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/entities/epg/EpgList.kt" -Pattern "matchIndex|matchIndexed|Transient|firstOrNull|matchCache" -Context 1,1
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/utils/ChannelAlias.kt" -Pattern "aliasLookupMap|normalizedSuffixes|rebuildLookups|findAliasName|getNormalizedSuffixes" -Context 1,1
```

Expected: EPG match uses index before fallback; ChannelAlias uses lookup maps rather than scanning entries.

- [ ] **Step 6: Commit Task 10**

```bash
git add core/data/src/main/java/top/yogiczy/mytv/core/data/entities/epg/EpgList.kt \
        core/data/src/main/java/top/yogiczy/mytv/core/data/utils/ChannelAlias.kt
git commit -m "fix: index epg and channel alias lookups"
```

Add commit footer.

---

## Task 11: Reduce Settings refresh writes and Stalker parser allocations

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt`
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/parser/StalkerPortalJsonParser.kt`

- [ ] **Step 1: Add guarded state write helper in SettingsViewModel**

In `SettingsViewModel.kt`, add private helper near `refresh()`:

```kotlin
private inline fun <T> updateIfChanged(current: T, next: T, update: (T) -> Unit) {
    if (current != next) update(next)
}
```

- [ ] **Step 2: Replace unconditional manual refresh assignments**

In `refresh()`, keep:

```kotlin
SpStateRegistry.refreshAll()
```

Replace manual assignments with guarded writes:

```kotlin
updateIfChanged(_iptvSourceList, Configs.iptvSourceList) { _iptvSourceList = it }
updateIfChanged(_iptvChannelFavoriteList, Configs.iptvChannelFavoriteList) { _iptvChannelFavoriteList = it }
updateIfChanged(_iptvChannelHistoryList, Configs.iptvChannelHistoryList) { _iptvChannelHistoryList = it }
updateIfChanged(_iptvChannelLastPlay, Configs.iptvChannelLastPlay) { _iptvChannelLastPlay = it }
updateIfChanged(_iptvChannelLastPlayLineIdx, Configs.iptvChannelLastPlayLineIdx) { _iptvChannelLastPlayLineIdx = it }
updateIfChanged(_iptvChannelLinePlayableHostList, Configs.iptvChannelLinePlayableHostList) { _iptvChannelLinePlayableHostList = it }
updateIfChanged(_iptvChannelLinePlayableUrlList, Configs.iptvChannelLinePlayableUrlList) { _iptvChannelLinePlayableUrlList = it }
updateIfChanged(_epgSourceCurrent, Configs.epgSourceCurrent) { _epgSourceCurrent = it }
updateIfChanged(_epgSourceList, Configs.epgSourceList) { _epgSourceList = it }
updateIfChanged(_epgChannelReserveList, Configs.epgChannelReserveList) { _epgChannelReserveList = it }
updateIfChanged(_uiVideoPlayerSubtitle, Configs.uiVideoPlayerSubtitle) { _uiVideoPlayerSubtitle = it }
updateIfChanged(_videoPlayerVolumeBalanceLevel, Configs.videoPlayerVolumeBalanceLevel) { _videoPlayerVolumeBalanceLevel = it }
updateIfChanged(_videoPlayerDecoderConfigRegexList, Configs.videoPlayerDecoderConfigRegexList) { _videoPlayerDecoderConfigRegexList = it }
updateIfChanged(_videoPlayerDecoderConfigDeviceList, Configs.videoPlayerDecoderConfigDeviceList) { _videoPlayerDecoderConfigDeviceList = it }
updateIfChanged(_videoPlayerProxyRuleList, Configs.videoPlayerProxyRuleList) { _videoPlayerProxyRuleList = it }
updateIfChanged(_themeAppCurrent, Configs.themeAppCurrent) { _themeAppCurrent = it }
updateIfChanged(_themeColor, Configs.themeColor) { _themeColor = it }
updateIfChanged(_iptvChannelHistoryEnable, Configs.iptvChannelHistoryEnable) { _iptvChannelHistoryEnable = it }
```

- [ ] **Step 3: Hoist StalkerPortal regex and use mutable group map**

In `StalkerPortalJsonParser.kt`, add top-level or companion property:

```kotlin
private val FFMPEG_COMMAND_REGEX = Regex("""(?i)^ffmpeg\s*(.*)""")
```

Replace the in-loop regex creation:

```kotlin
Regex("""(?i)^ffmpeg\s*(.*)""").replace(url, "$1")
```

with:

```kotlin
FFMPEG_COMMAND_REGEX.replace(url, "$1")
```

Replace immutable map accumulation:

```kotlin
var groupMapping = mapOf<String, String>()
...
groupMapping = groupMapping + mapOf(id to name)
```

with:

```kotlin
val groupMapping = mutableMapOf<String, String>()
...
groupMapping[id] = name
```

Keep the final read usage as `groupMapping[groupId]`.

- [ ] **Step 4: Static check Task 11**

Run:

```powershell
Select-String -Path "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt" -Pattern "updateIfChanged|fun refresh\(|_iptvSourceList = Configs" -Context 1,1
Select-String -Path "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/parser/StalkerPortalJsonParser.kt" -Pattern "FFMPEG_COMMAND_REGEX|Regex\(|mutableMapOf|groupMapping = groupMapping" -Context 1,1
```

Expected: Settings refresh uses guarded writes; Stalker parser has one regex property and no immutable `groupMapping = groupMapping + ...` loop.

- [ ] **Step 5: Commit Task 11**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt \
        core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/parser/StalkerPortalJsonParser.kt
git commit -m "fix: reduce settings and parser allocation churn"
```

Add commit footer.

---

## Task 12: Final static verification and review

**Files:**
- Review every file modified by Tasks 1-11.

- [ ] **Step 1: List final diff**

```bash
git status --short
git log --oneline -12
```

Expected: only intentional uncommitted files remain. If all task commits were made, working tree should show only pre-existing untracked `.claude/worktrees/` and user-modified spec if still present.

- [ ] **Step 2: Re-read modified Kotlin files for static errors**

Use PowerShell snippets, not Gradle. For each modified file, inspect imports and nearby edited sections:

```powershell
$files = @(
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsEpgSourceScreen.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/webview/WebViewScreen_X5.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/WebViewVideoPlayer.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsViewModel.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateViewModel.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DnsUtils.kt",
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/network/OkHttpExtensions.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/FileCacheRepository.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/fetcher/XmlGzEpgFetcher.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/IptvRepository.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/entities/epg/EpgList.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/utils/ChannelAlias.kt",
  "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/iptv/parser/StalkerPortalJsonParser.kt"
)
foreach ($f in $files) {
  if (Test-Path $f) {
    "--- $f"
    Select-String -Path $f -Pattern "TODO|ByteArrayOutputStream|ByteArrayInputStream|available\(\) == 0|hash \* 31 \+ index|runBlocking|GlobalScope|setWebContentsDebuggingEnabled\(true\)" -Context 1,1
  }
}
```

Expected: no new TODOs/placeholders, no removed performance anti-patterns in targeted files, and any remaining `runBlocking` is intentionally deferred.

- [ ] **Step 3: Run independent Sonnet code review**

Dispatch a Sonnet code-review agent with this exact scope:

```text
Review the current diff/commits for Android TV performance refactor correctness. Do not suggest broad refactors. Focus only on high-confidence issues: Kotlin compile errors by inspection, missing imports, nullable API mismatches, Compose effect key problems, WebView destroy ordering, ResponseBody/InputStream ownership, duplicate Lazy keys, and behavior changes. Do not run Gradle or compile. Return only findings that should block completion.
```

Expected: either no blocking findings or a short list of concrete fixes.

- [ ] **Step 4: Fix any blocking review findings**

For each blocking finding, edit only the affected file, re-run the relevant PowerShell static check from that task, and commit:

```bash
git add <affected-files>
git commit -m "fix: address performance review findings"
```

Add commit footer.

- [ ] **Step 5: Final report**

Report:

- Tasks completed.
- Commits created.
- Static checks performed.
- Items intentionally deferred, especially broad `HttpServer` async rewrite if not implemented due to response-thread ownership risk.
- Manual verification suggestions: navigate WebView channels repeatedly, scroll channel grid/search/EPG, refresh large EPG/IPTV source, open settings after remote config changes, observe memory/logcat for WebView/stream errors.

---

## Plan Self-Review

### Spec coverage

- WebView lifecycle release: Task 4.
- Activity Context/static ViewModel retention: Task 5.
- Lazy key/contentType: Task 1.
- `handleKeyEvents` allocation: Task 2.
- per-item preview/layout recomposition: Task 3.
- network client reuse/local URI buffering: Task 7.
- FileCache/GZIP ownership: Task 8.
- EPG/IPTV stream serialization: Task 9.
- EPG/ChannelAlias lookup indexes: Task 10.
- Settings refresh/Stalker parser allocation: Task 11.
- Static verification and Sonnet review: Task 12.
- HttpServer blocking callbacks: explicitly deferred unless a low-risk path is obvious, because AndroidAsync response ownership must not be guessed.

### Placeholder scan

No `TBD`, `TODO`, or unspecified “add appropriate handling” steps are required for implementation. Each task names files, snippets, checks, and commit boundaries.

### Type/signature consistency

Plan snippets use existing project types: `Channel.hash`, `EpgSource.hashCode()`, `MutableInteractionSource`, `WebView`, `ViewGroup`, `ResponseBody`, `FileCacheRepository.getOrRefreshInputStream`, `Globals.json.encodeToStream/decodeFromStream`, `LruMutableCache`, `SP.setOnRemoteChangeListener(null)`, and `ViewModel.onCleared()`.
