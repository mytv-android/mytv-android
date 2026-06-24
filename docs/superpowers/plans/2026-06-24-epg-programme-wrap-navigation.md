# EPG Programme Wrap Navigation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add current-day bidirectional remote focus wrapping for the EPG programme list while keeping the replay badge display setting local-only.

**Architecture:** Keep the navigation behaviour at the list layer because `EpgProgrammeItemList` owns item indices, `LazyListState`, and per-row `FocusRequester`s. Add nullable direction callbacks to `EpgProgrammeItem` so only boundary rows consume Up/Down; middle rows keep default focus movement. Leave cloud sync mapping unchanged so `Configs.uiShowReplayBadge` remains absent from export/import data.

**Tech Stack:** Kotlin, Jetpack Compose, `LazyColumn`, `FocusRequester`, `rememberCoroutineScope`, Kotlin coroutines, existing `Configs` and `CloudSync` code.

## Global Constraints

- Do not compile the project locally.
- Verification is static after code changes.
- This is a TV app: use `handleKeyEvents` for remote-key interaction, not `onClick` as the primary TV interaction.
- Do not create or switch branches; modify and commit only the current branch.
- Do not change playback, reservation, live-return, EPG parsing, date switching, programme ordering, or visual styling.
- Do not add `Configs.uiShowReplayBadge` to `Configs.Partial`, `Configs.toPartial()`, or `Configs.fromPartial()`.
- Focus wrapping must stay inside the current `epgProgrammeList`; it must not cross to another day.
- If Kotlin files are edited, run the repository `static-check` skill before marking implementation complete.

---

## File Structure

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt`
  - Responsibility: render one programme row and expose nullable boundary direction callbacks without changing select-key playback/reserve/live behaviour.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt`
  - Responsibility: decide first/last item boundary behaviour, scroll within the current `LazyColumn`, and request focus on the target row.
- Verify only: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
  - Responsibility: confirm `uiShowReplayBadge` remains local-only and absent from partial cloud sync mapping.
- Verify only: `tv/src/main/java/top/yogiczy/mytv/tv/sync/CloudSync.kt`
  - Responsibility: confirm cloud export/import still uses `Configs.toPartial()` / `Configs.fromPartial()` and no replay-badge-specific sync path is added.

## Task 1: Add current-day programme focus wrapping

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt:29-85`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt:8-106`
- Verify only: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt:1246-1510`
- Verify only: `tv/src/main/java/top/yogiczy/mytv/tv/sync/CloudSync.kt:45-107`

**Interfaces:**
- Consumes:
  - `Modifier.handleKeyEvents(onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null, onSelect: (() -> Unit)? = null)` from `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt`.
  - `FocusRequester.tryRequestFocus()` from `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/ModifierUtils.kt`.
  - `LazyListState.scrollToItem(index: Int)` from Compose foundation lazy lists.
- Produces:
  - `EpgProgrammeItem(onMoveUp: (() -> Unit)? = null, onMoveDown: (() -> Unit)? = null, isSelected: Boolean = false)`.
  - Local function inside `EpgProgrammeItemList`: `requestProgrammeFocus(targetIndex: Int): Unit`.

- [ ] **Step 1: Confirm the current static failure**

Use `Grep` on `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt` with this pattern:

```text
onMoveUp|onMoveDown|onUp =|onDown =
```

Expected before implementation: no matches for `onMoveUp`, `onMoveDown`, `onUp =`, or `onDown =` in `EpgProgrammeItem`.

Use `Grep` on `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt` with this pattern:

```text
requestProgrammeFocus|onMoveUp|onMoveDown|scrollToItem\(
```

Expected before implementation: no matches for `requestProgrammeFocus`, `onMoveUp`, `onMoveDown`, or `scrollToItem(` in `EpgProgrammeItemList`.

This confirms there is no boundary Up/Down handling yet, so first-item Up and last-item Down fall through to existing focus behaviour.

- [ ] **Step 2: Add nullable direction callbacks to `EpgProgrammeItem`**

In `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt`, replace the complete `EpgProgrammeItem` function with this version. Keep the rest of the file unchanged.

```kotlin
@Composable
fun EpgProgrammeItem(
    modifier: Modifier = Modifier,
    epgProgrammeProvider: () -> EpgProgramme = { EpgProgramme() },
    supportPlaybackProvider: () -> Boolean = { false },
    isPlaybackProvider: () -> Boolean = { false },
    hasReservedProvider: () -> Boolean = { false },
    onPlayback: () -> Unit = {},
    onReserve: () -> Unit = {},
    onLive: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    isSelected: Boolean = false,
) {
    val programme = epgProgrammeProvider()
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    var isFocused by remember { mutableStateOf(false) }

    DenseListItem(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(
                onUp = onMoveUp,
                onDown = onMoveDown,
                onSelect = {
                    val currentTime = System.currentTimeMillis()
                    when {
                        // 节目已结束，支持回放
                        programme.endAt < currentTime && supportPlaybackProvider() -> onPlayback()
                        // 节目正在播放，回到直播
                        programme.startAt <= currentTime && currentTime <= programme.endAt -> onLive()
                        // 节目未开始，预约
                        programme.startAt > currentTime -> onReserve()
                    }
                }
            ),
        selected = isSelected,
        headlineContent = {
            Text("${timeFormat.format(programme.startAt)}    ${programme.title}", maxLines = if (isFocused) Int.MAX_VALUE else 1)
        },
        trailingContent = {
            if (programme.isLive()) {
                Icon(Filled.PlayArrow, contentDescription = null)
            } else if (isPlaybackProvider()) {
                Text(stringResource(R.string.ui_channel_info_now_replay))
            } else if (programme.endAt < System.currentTimeMillis() && supportPlaybackProvider()) {
                Text(stringResource(R.string.ui_channel_info_replay))
            } else if (programme.startAt > System.currentTimeMillis()) {
                if (hasReservedProvider()) Text(stringResource(R.string.ui_channel_info_reserved))
                else Text(stringResource(R.string.ui_channel_info_reserve))
            }
        },
        supportingContent = {
            programme.description?.let {
                Text(it, maxLines = if (isFocused) Int.MAX_VALUE else 1)
            }
        },
        isFocused = isFocused,
    )
}
```

Reasoning checkpoint:

- `onMoveUp` and `onMoveDown` must be nullable.
- Do not default them to `{}` because an empty non-null callback would consume Up/Down on every row and break default focus movement for middle rows.
- The `onSelect` body is unchanged so playback, reserve, and live-return behaviour stays intact.

- [ ] **Step 3: Add list-layer wrapping to `EpgProgrammeItemList`**

In `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt`, add these imports with the existing Compose/coroutine imports:

```kotlin
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
```

Then replace the complete `EpgProgrammeItemList` function with this version. Keep the preview below it unchanged.

```kotlin
@Composable
fun EpgProgrammeItemList(
    modifier: Modifier = Modifier,
    epgProgrammeListProvider: () -> EpgProgrammeList = { EpgProgrammeList() },
    epgProgrammeReserveListProvider: () -> EpgProgrammeReserveList = { EpgProgrammeReserveList() },
    supportPlaybackProvider: () -> Boolean = { false },
    currentPlaybackProvider: () -> EpgProgramme? = { null },
    onPlayback: (EpgProgramme) -> Unit = {},
    onReserve: (EpgProgramme) -> Unit = {},
    onLive: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val epgProgrammeList = epgProgrammeListProvider()
    val currentPlayback = currentPlaybackProvider()

    val initialFocusIndex = remember(epgProgrammeList, currentPlayback) {
        val playbackIndex = if (currentPlayback != null) epgProgrammeList.indexOf(currentPlayback) else -1
        if (playbackIndex != -1) playbackIndex else max(0, epgProgrammeList.indexOfFirst { it.isLive() })
    }

    val itemFocusRequesterList = remember(epgProgrammeList.size) {
        List(epgProgrammeList.size) { FocusRequester() }
    }

    val listState = LazyListState(max(0, initialFocusIndex - 2))
    val scope = rememberCoroutineScope()

    fun requestProgrammeFocus(targetIndex: Int) {
        if (epgProgrammeList.size <= 1 || targetIndex !in epgProgrammeList.indices) return

        scope.launch {
            onUserAction()
            listState.scrollToItem(targetIndex)
            itemFocusRequesterList.getOrElse(targetIndex) { FocusRequester.Default }
                .tryRequestFocus()
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(hasFocus, initialFocusIndex) {
        if (hasFocus) {
            itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                .tryRequestFocus()
        }
    }

    LazyColumn(
        modifier = modifier
            .onFocusChanged { hasFocus = it.hasFocus }
            .ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer {
                    itemFocusRequesterList.getOrElse(initialFocusIndex) { FocusRequester.Default }
                },
            ),
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(
            epgProgrammeList,
            key = { index, programme -> programme.hashCode() * 31 + index},
        ) { index, programme ->
            EpgProgrammeItem(
                modifier = Modifier.focusRequester(
                    itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
                ),
                epgProgrammeProvider = { programme },
                supportPlaybackProvider = supportPlaybackProvider,
                isPlaybackProvider = { currentPlayback == programme },
                hasReservedProvider = { epgProgrammeReserveListProvider().firstOrNull { it.programme == programme.title } != null },
                onPlayback = { onPlayback(programme) },
                onReserve = { onReserve(programme) },
                onLive = onLive,
                onMoveUp = if (index == 0) {
                    { requestProgrammeFocus(epgProgrammeList.lastIndex) }
                } else null,
                onMoveDown = if (index == epgProgrammeList.lastIndex) {
                    { requestProgrammeFocus(0) }
                } else null,
                isSelected = index == initialFocusIndex,
            )
        }
    }
}
```

Reasoning checkpoint:

- The wrap target is always computed from the current `epgProgrammeList`.
- `requestProgrammeFocus()` no-ops for empty and single-item lists.
- `onMoveUp` is only non-null for the first item.
- `onMoveDown` is only non-null for the last item.
- Middle items pass `null` for both callbacks, so default focus search remains available.
- `scrollToItem()` and `tryRequestFocus()` run inside `scope.launch`, which is an event-side coroutine path.

- [ ] **Step 4: Verify the code shape statically**

Use `Read` on `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt` and confirm these exact facts:

```text
EpgProgrammeItem has onMoveUp: (() -> Unit)? = null
EpgProgrammeItem has onMoveDown: (() -> Unit)? = null
handleKeyEvents receives onUp = onMoveUp
handleKeyEvents receives onDown = onMoveDown
The existing onSelect when branches still call onPlayback(), onLive(), and onReserve() under the same conditions as before
```

Use `Read` on `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt` and confirm these exact facts:

```text
rememberCoroutineScope is imported
kotlinx.coroutines.launch is imported
requestProgrammeFocus(targetIndex: Int) returns when epgProgrammeList.size <= 1
requestProgrammeFocus(targetIndex: Int) returns when targetIndex !in epgProgrammeList.indices
requestProgrammeFocus calls onUserAction()
requestProgrammeFocus calls listState.scrollToItem(targetIndex)
requestProgrammeFocus calls tryRequestFocus() on itemFocusRequesterList target
First item passes onMoveUp = { requestProgrammeFocus(epgProgrammeList.lastIndex) }
Last item passes onMoveDown = { requestProgrammeFocus(0) }
No day selector, date list, EPG parser, playback URL, or reservation code was edited
```

Use `PowerShell` only for git status, not for reading file contents:

```powershell
git -C "C:\PythonProject\mytv-android" diff --name-only
```

Expected output after the implementation edit:

```text
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt
```

If `Configs.kt`, `CloudSync.kt`, EPG parser files, or day selector files appear in the diff, inspect the diff and revert those unrelated changes.

- [ ] **Step 5: Verify replay badge remains local-only**

Use `Read` on `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt` around the `toPartial()`, `fromPartial()`, and `Partial` definitions. Confirm these exact facts:

```text
Configs.uiShowReplayBadge still exists as a local SpState boolean
Configs.toPartial() does not assign uiShowReplayBadge
Configs.fromPartial(configs) does not read configs.uiShowReplayBadge
Configs.Partial has no uiShowReplayBadge property
```

Use `Read` on `tv/src/main/java/top/yogiczy/mytv/tv/sync/CloudSync.kt` and confirm these exact facts:

```text
CloudSync.getData() still calls Configs.toPartial()
CloudSyncData.apply() still calls Configs.fromPartial(that.configs)
CloudSync.kt has no direct reference to uiShowReplayBadge
```

Use `Grep` on `tv/src/main/java/top/yogiczy/mytv/tv/sync` with this pattern:

```text
uiShowReplayBadge|UI_SHOW_REPLAY_BADGE
```

Expected output: no matches.

- [ ] **Step 6: Run the repository static-check skill**

Invoke the `static-check` skill with this scope:

```text
Modified Kotlin files:
- tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt
- tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt

Check for missing imports, unused imports introduced by this change, unresolved references, callback wiring errors, composable context violations, and coroutine usage issues. Do not compile locally.
```

Expected result: static-check reports no introduced Kotlin errors. If it reports an introduced error, fix the named file and repeat this step.

- [ ] **Step 7: Commit the implementation**

Use `PowerShell` for git commands:

```powershell
git -C "C:\PythonProject\mytv-android" status --short
git -C "C:\PythonProject\mytv-android" add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt"
git -C "C:\PythonProject\mytv-android" commit -m "fix(epg): wrap programme focus within current day"
```

Expected commit result:

```text
[beta <hash>] fix(epg): wrap programme focus within current day
```

After commit, run:

```powershell
git -C "C:\PythonProject\mytv-android" status --short
```

Expected output: empty, unless unrelated user changes existed before implementation.

## Self-Review Checklist

- Spec coverage: Task 1 implements current-day first/last focus wrapping and verifies `uiShowReplayBadge` remains out of cloud sync.
- Placeholder scan: This plan contains no `TBD`, `TODO`, deferred implementation notes, or unspecified test instructions.
- Type consistency: `onMoveUp` and `onMoveDown` are nullable `(() -> Unit)?`; `requestProgrammeFocus(targetIndex: Int)` is a local function; the list passes callbacks only to boundary items.
