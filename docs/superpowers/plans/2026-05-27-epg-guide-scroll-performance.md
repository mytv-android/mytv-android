# EPG Guide Scroll Performance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reduce `EPGGuideScreen` entry jank and single-step up/down focus lag by removing focus-triggered forced list scrolling and delaying preview playback preparation until focus settles.

**Architecture:** Keep the existing EPG screen and component boundaries. `EpgGuideCombinedGrid` remains responsible for rendering and focus events, but it stops forcing a `LazyColumn` scroll on every focused row. `EpgGuideScreen` separates immediate focused channel state from delayed preview playback state, so hero text updates immediately while `player.prepare()` runs only after browsing pauses.

**Tech Stack:** Kotlin, Jetpack Compose, Compose `LazyColumn`, `LaunchedEffect`, `remember`, coroutine `delay`, existing TV `VideoPlayerScreen`/`VideoPlayerState`.

---

## File Structure

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt`
  - Remove the `focusedChannelIndex` state and `LaunchedEffect` that calls `listState.scrollToItem()` on every focus change.
  - Keep the `LazyColumn` state for normal list behavior.
  - Add `contentType = { _, _ -> "channel" }` to the channel rows.
  - Keep `updateTopBarVisibility?.invoke()` in the focus callback.

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt`
  - Add delayed preview state separate from `focusedChannel`.
  - Move line selection to use the delayed preview channel.
  - Add `delay(600L)` before preparing preview playback.
  - Keep hero text/details driven by immediate focus state.
  - Make `VideoPlayerScreen` use the delayed `previewLine`, avoiding `line!!` tied to immediate focus.

- No new production files.
- No local Gradle compilation, per `CLAUDE.md`.

---

### Task 1: Remove focus-triggered forced scroll from EPG rows

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:31-34`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:91-128`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:196-215`

- [ ] **Step 1: Remove unused focus-index imports**

In `EpgGuideCombinedGrid.kt`, change this import block:

```kotlin
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
```

to:

```kotlin
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
```

This removes `mutableIntStateOf`, which will no longer be used after deleting `focusedChannelIndex`.

- [ ] **Step 2: Delete focusedChannelIndex state and forced scroll effect**

In `EpgGuideCombinedGrid`, replace this block:

```kotlin
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()
    var focusedChannelIndex by remember { mutableIntStateOf(-1) }

    val channelGroupList = channelGroupListProvider()
```

with:

```kotlin
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()

    val channelGroupList = channelGroupListProvider()
```

Then delete this whole effect:

```kotlin
    LaunchedEffect(focusedChannelIndex) {
        if (focusedChannelIndex >= 0) listState.scrollToItem(focusedChannelIndex + 1)
    }
```

- [ ] **Step 3: Add LazyColumn content type and stop assigning focus index**

In the `itemsIndexed` call, replace:

```kotlin
                    itemsIndexed(
                        items = channelList,
                        key = { index, channel -> channel.hash * 31 + index },
                    ) { index, channel ->
```

with:

```kotlin
                    itemsIndexed(
                        items = channelList,
                        key = { index, channel -> channel.hash * 31 + index },
                        contentType = { _, _ -> "channel" },
                    ) { _, channel ->
```

Then replace this focus callback:

```kotlin
                            modifier = Modifier
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused || focusState.hasFocus) {
                                        focusedChannelIndex = index
                                        updateTopBarVisibility?.invoke()
                                    }
                                },
```

with:

```kotlin
                            modifier = Modifier
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused || focusState.hasFocus) {
                                        updateTopBarVisibility?.invoke()
                                    }
                                },
```

- [ ] **Step 4: Static self-check for Task 1**

Run read-only checks by re-reading the modified sections:

```powershell
# Use Read tool, not shell file readers:
# - EpgGuideCombinedGrid.kt lines 1-40
# - EpgGuideCombinedGrid.kt lines 90-130
# - EpgGuideCombinedGrid.kt lines 176-232
```

Expected:
- `mutableIntStateOf` import is gone.
- `focusedChannelIndex` no longer exists.
- No `listState.scrollToItem(focusedChannelIndex + 1)` remains.
- `listState` is still passed to `LazyColumn`.
- `itemsIndexed` has `contentType = { _, _ -> "channel" }`.
- The item lambda uses `{ _, channel ->` and no unused `index` variable.

- [ ] **Step 5: Commit Task 1**

```powershell
git status --short
git diff -- tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt"
git commit -m @'
fix: reduce EPG focus scroll work

Stop forcing the EPG LazyColumn to scroll on every focused row and add a stable content type for channel row reuse.

Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>
'@
```

Expected:
- Commit succeeds.
- Only `EpgGuideCombinedGrid.kt` is staged for this commit.

---

### Task 2: Delay EPG preview playback preparation

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt:29-36`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt:92-194`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt:251-275`

- [ ] **Step 1: Add coroutine delay import**

In `EpgGuideScreen.kt`, add this import near the other non-AndroidX imports:

```kotlin
import kotlinx.coroutines.delay
```

The imports around the end of the current import list should include:

```kotlin
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
```

- [ ] **Step 2: Add delayed preview channel state**

In `EpgGuideScreen`, replace:

```kotlin
    var focusedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }
    var showProgramDetail by remember { mutableStateOf(false) }
```

with:

```kotlin
    var focusedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }
    var previewChannel by remember { mutableStateOf<Channel?>(null) }
    var showProgramDetail by remember { mutableStateOf(false) }
```

- [ ] **Step 3: Derive previewLine from delayed previewChannel**

Replace the current immediate line derivation:

```kotlin
    val line = remember(focusedChannel) {
        focusedChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableUrlList.contains(line.url)
        } ?: focusedChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
        } ?: focusedChannel?.lineList?.firstOrNull()
    }
    val isWebViewLine = remember(line) {
        line?.hybridType == ChannelLine.HybridType.WebView
    }
```

with:

```kotlin
    val previewLine = remember(previewChannel) {
        previewChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableUrlList.contains(line.url)
        } ?: previewChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
        } ?: previewChannel?.lineList?.firstOrNull()
    }
    val isWebViewLine = remember(previewLine) {
        previewLine?.hybridType == ChannelLine.HybridType.WebView
    }
```

- [ ] **Step 4: Delay preview channel changes and prepare previewLine**

Replace:

```kotlin
    LaunchedEffect(line) {
        if (line != null) {
            player.prepare(line)
        }
    }
```

with:

```kotlin
    LaunchedEffect(focusedChannel) {
        delay(600L)
        previewChannel = focusedChannel
    }

    LaunchedEffect(previewLine) {
        if (previewLine != null) {
            player.prepare(previewLine)
        }
    }
```

Expected behavior:
- Moving focus repeatedly cancels the previous `LaunchedEffect(focusedChannel)` before it reaches `previewChannel = focusedChannel`.
- `player.prepare()` runs only when `previewLine` changes after the delay.

- [ ] **Step 5: Use previewLine in preview content**

In `HeroSection(previewContent = { ... })`, replace:

```kotlin
                            if (focusedChannel == null || line == null) {
```

with:

```kotlin
                            if (focusedChannel == null || previewLine == null) {
```

Then replace:

```kotlin
                                VideoPlayerScreen(
                                    state = player,
                                    forceTextureView = false,
                                    lineProvider = { line!! },
                                )
```

with:

```kotlin
                                VideoPlayerScreen(
                                    state = player,
                                    forceTextureView = false,
                                    lineProvider = { previewLine },
                                )
```

This keeps the placeholder visible until the delayed preview line exists and removes the immediate-focus `line!!` path.

- [ ] **Step 6: Static self-check for Task 2**

Run read-only checks by re-reading the modified sections:

```powershell
# Use Read tool, not shell file readers:
# - EpgGuideScreen.kt lines 1-80
# - EpgGuideScreen.kt lines 88-200
# - EpgGuideScreen.kt lines 251-276
```

Expected:
- `kotlinx.coroutines.delay` is imported exactly once.
- `previewChannel` exists and is remembered separately from `focusedChannel`.
- There is no `val line = remember(focusedChannel)` in `EpgGuideScreen`.
- `previewLine` is remembered from `previewChannel`.
- `isWebViewLine` depends on `previewLine`.
- `LaunchedEffect(focusedChannel)` only delays and assigns `previewChannel`.
- `LaunchedEffect(previewLine)` calls `player.prepare(previewLine)` only when non-null.
- `VideoPlayerScreen` uses `lineProvider = { previewLine }`.
- No `line!!` remains in `EpgGuideScreen`.

- [ ] **Step 7: Commit Task 2**

```powershell
git status --short
git diff -- tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt"
git commit -m @'
fix: delay EPG preview preparation

Keep EPG focus feedback immediate while postponing preview player preparation until focus settles.

Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>
'@
```

Expected:
- Commit succeeds.
- Only `EpgGuideScreen.kt` is staged for this commit.

---

### Task 3: Final static verification for EPG performance changes

**Files:**
- Review: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt`
- Review: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt`

- [ ] **Step 1: Search for removed hot-path patterns**

Run these read-only searches:

```powershell
# Use Grep tool, not shell grep:
# pattern: "focusedChannelIndex|scrollToItem\(focusedChannelIndex|line!!|val line = remember\(focusedChannel\)"
# path: D:\PythonProject\mytv\tv\src\main\java\top\yogiczy\mytv\tv\ui\screen\epgguide
# glob: **/*.kt
```

Expected:
- No matches for `focusedChannelIndex`.
- No matches for `scrollToItem(focusedChannelIndex`.
- No matches for `line!!`.
- No matches for `val line = remember(focusedChannel)`.

- [ ] **Step 2: Search for required replacement patterns**

Run these read-only searches:

```powershell
# Use Grep tool, not shell grep:
# pattern: "previewChannel|previewLine|contentType = \{ _, _ -> \"channel\" \}|delay\(600L\)"
# path: D:\PythonProject\mytv\tv\src\main\java\top\yogiczy\mytv\tv\ui\screen\epgguide
# glob: **/*.kt
```

Expected:
- `previewChannel`, `previewLine`, and `delay(600L)` are in `EpgGuideScreen.kt`.
- `contentType = { _, _ -> "channel" }` is in `EpgGuideCombinedGrid.kt`.

- [ ] **Step 3: Review final git diff**

```powershell
git status --short
git log --oneline -3
```

Expected:
- Working tree is clean after Task 1 and Task 2 commits.
- Recent commits include:
  - `fix: delay EPG preview preparation`
  - `fix: reduce EPG focus scroll work`
  - `docs: add EPG guide scroll performance design`

- [ ] **Step 4: Manual runtime verification checklist for user/device build**

Do not run Gradle locally in this agent session. For a device build, verify:

```text
1. Open EPG with medium-size data.
   Expected: page entry is smoother than before.
2. Press Down once.
   Expected: focused row changes and hero text updates without a visible pause.
3. Press Up once.
   Expected: focused row changes and hero text updates without a visible pause.
4. Rapidly press or hold Down.
   Expected: hero text follows focus; preview does not prepare every intermediate row.
5. Stop on one row for about 600ms or longer.
   Expected: preview loads for the settled row.
6. Select a programme.
   Expected: programme detail dialog still opens.
7. Select channel/play action.
   Expected: selected channel action still uses the currently focused channel.
```

- [ ] **Step 5: No final commit required if working tree is clean**

If `git status --short` is clean, do not create an empty commit.

---

## Self-Review

- Spec coverage: Task 1 implements cheap focus movement and LazyColumn content type. Task 2 implements delayed preview preparation while preserving immediate hero text updates. Task 3 covers static verification and manual runtime checks from the spec.
- Placeholder scan: no `TBD`, `TODO`, `implement later`, or vague test instructions remain.
- Type consistency: `previewChannel` is `Channel?`, `previewLine` is `ChannelLine?`, `VideoPlayerScreen` receives `lineProvider = { previewLine }`, and `player.prepare(previewLine)` is guarded by `previewLine != null` so Kotlin smart-casts the argument.
