# Classic Channel Group Focus Ownership Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix ClassicChannelScreen group browsing so moving between groups updates the right-side channel preview without moving focus from the group list into the first/current channel.

**Architecture:** Keep `ClassicChannelScreen` as the cross-pane coordinator and make channel-list focus requests depend on explicit focus ownership intent. `ClassicChannelItemList` will expose a semantic focus gate and track whether its own list already has focus; `ClassicChannelScreen` will allow only the initial panel-open focus request, then disable channel-list focus stealing once group browsing starts or the initial request is consumed.

**Tech Stack:** Kotlin, Jetpack Compose, Android TV focus APIs (`FocusRequester`, `onFocusChanged`, `LaunchedEffect`).

## Global Constraints

- Do not compile the project locally; verification is static and code-path based.
- Touch only `ClassicChannelScreen.kt` and `ClassicChannelItemList.kt` unless implementation evidence proves another file is required.
- Preserve initial classic panel behavior: opening the panel should still focus the current channel.
- Preserve preview behavior: focusing a group should still update the right-side channel list and previewed channel.
- The fix must not depend on `Configs.uiFocusOptimize` being enabled or disabled.
- No new dependencies, no broad refactors, no unrelated formatting cleanup.

---

## File Structure

- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`
  - Owns channel-list local focus state.
  - Produces the new semantic focus gate parameters:
    - `shouldRequestInitialChannelFocusProvider: () -> Boolean`
    - `onInitialChannelFocusRequestConsumed: () -> Unit`
  - Ensures initial channel item calls `tryRequestFocus()` only when both the item is the resolved initial channel and the focus gate allows it.

- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt`
  - Owns cross-pane focus intent.
  - Starts with one pending channel-list initial focus opportunity for panel open.
  - Consumes that opportunity after the first channel focus request attempt.
  - Cancels that opportunity when the group list receives focus, so group browsing updates preview only.

---

### Task 1: Add a Focus Gate to ClassicChannelItemList

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt:71-267`

**Interfaces:**
- Consumes: existing `initialFocusedProvider: () -> Boolean` in private `ClassicChannelItem`.
- Produces:
  - public `ClassicChannelItemList` parameter `shouldRequestInitialChannelFocusProvider: () -> Boolean = { true }`
  - public `ClassicChannelItemList` parameter `onInitialChannelFocusRequestConsumed: () -> Unit = {}`
  - private `ClassicChannelItem` parameter `shouldRequestInitialFocusProvider: () -> Boolean = { true }`
  - private `ClassicChannelItem` parameter `onInitialFocusRequested: () -> Unit = {}`

- [ ] **Step 1: Add the public focus gate parameters**

In `ClassicChannelItemList.kt`, change the `ClassicChannelItemList` signature from:

```kotlin
fun ClassicChannelItemList(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraExtraLarge,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    channelListProvider: () -> ChannelList = { ChannelList() },
    initialChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    onChannelFocused: (Channel) -> Unit = { },
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    inFavoriteModeProvider: () -> Boolean = { false },
    onUserAction: () -> Unit = {},
) {
```

To:

```kotlin
fun ClassicChannelItemList(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraExtraLarge,
    channelGroupProvider: () -> ChannelGroup = { ChannelGroup() },
    channelListProvider: () -> ChannelList = { ChannelList() },
    initialChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    onChannelFocused: (Channel) -> Unit = { },
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    inFavoriteModeProvider: () -> Boolean = { false },
    shouldRequestInitialChannelFocusProvider: () -> Boolean = { true },
    onInitialChannelFocusRequestConsumed: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
```

- [ ] **Step 2: Track whether the channel list already owns focus**

After the existing requester declarations:

```kotlin
val coroutineScope = rememberCoroutineScope()
val firstFocusRequester = remember(itemFocusRequesterList) { itemFocusRequesterList.firstOrNull() ?: FocusRequester.Default }
val lastFocusRequester = remember(itemFocusRequesterList) { itemFocusRequesterList.lastOrNull() ?: FocusRequester.Default }
```

Add:

```kotlin
var hasFocus by remember { mutableStateOf(false) }
```

Then change the `LazyColumn` modifier chain from:

```kotlin
modifier = modifier
    .fillMaxHeight()
    .width(280.dp)
    .ifElse(
        Configs.uiFocusOptimize,
        Modifier.saveFocusRestorer {
            val index = channelList.indexOf(focusedChannel).takeIf { it >= 0 } ?: 0
            itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
        },
    ),
```

To:

```kotlin
modifier = modifier
    .fillMaxHeight()
    .width(280.dp)
    .onFocusChanged { hasFocus = it.hasFocus }
    .ifElse(
        Configs.uiFocusOptimize,
        Modifier.saveFocusRestorer {
            val index = channelList.indexOf(focusedChannel).takeIf { it >= 0 } ?: 0
            itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
        },
    ),
```

`onFocusChanged` is already imported in this file, so no import change is needed.

- [ ] **Step 3: Wire the focus gate into each ClassicChannelItem**

In the `ClassicChannelItem(` call inside `itemsIndexed`, after:

```kotlin
initialFocusedProvider = { initialFocused },
```

Add:

```kotlin
shouldRequestInitialFocusProvider = {
    hasFocus || shouldRequestInitialChannelFocusProvider()
},
onInitialFocusRequested = onInitialChannelFocusRequestConsumed,
```

The full tail of the call should become:

```kotlin
recentEpgProgrammeProvider = recentEpgProgrammeProvider,
showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
focusRequesterProvider = { itemFocusRequesterList[index] },
initialFocusedProvider = { initialFocused },
shouldRequestInitialFocusProvider = {
    hasFocus || shouldRequestInitialChannelFocusProvider()
},
onInitialFocusRequested = onInitialChannelFocusRequestConsumed,
isSelectedProvider = { channel == resolvedInitialChannel },
```

- [ ] **Step 4: Add private ClassicChannelItem focus gate parameters**

Change the private `ClassicChannelItem` signature from:

```kotlin
private fun ClassicChannelItem(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraExtraLarge,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    onChannelFocused: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    focusRequesterProvider: () -> FocusRequester = { FocusRequester() },
    initialFocusedProvider: () -> Boolean = { false },
    isSelectedProvider: () -> Boolean = { false },
) {
```

To:

```kotlin
private fun ClassicChannelItem(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraExtraLarge,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    onChannelFocused: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    focusRequesterProvider: () -> FocusRequester = { FocusRequester() },
    initialFocusedProvider: () -> Boolean = { false },
    shouldRequestInitialFocusProvider: () -> Boolean = { true },
    onInitialFocusRequested: () -> Unit = {},
    isSelectedProvider: () -> Boolean = { false },
) {
```

- [ ] **Step 5: Gate the actual focus request**

Change the existing `LaunchedEffect(Unit)` block from:

```kotlin
LaunchedEffect(Unit) {
    if (initialFocusedProvider()) {
        focusRequester.tryRequestFocus()
    }
}
```

To:

```kotlin
LaunchedEffect(Unit) {
    if (initialFocusedProvider() && shouldRequestInitialFocusProvider()) {
        focusRequester.tryRequestFocus()
        onInitialFocusRequested()
    }
}
```

This preserves the default behavior for existing call sites because `shouldRequestInitialFocusProvider` defaults to `true`.

- [ ] **Step 6: Static self-check for Task 1**

Read `ClassicChannelItemList.kt` and verify all of the following:

- `ClassicChannelItemList` has the two new public parameters exactly once.
- `ClassicChannelItem` has the two new private parameters exactly once.
- `LazyColumn` has `.onFocusChanged { hasFocus = it.hasFocus }` before `saveFocusRestorer`.
- `ClassicChannelItem` calls `tryRequestFocus()` only inside `if (initialFocusedProvider() && shouldRequestInitialFocusProvider())`.
- The default `shouldRequestInitialChannelFocusProvider = { true }` means previews and existing call sites remain source-compatible.
- No new imports are needed and no existing import becomes unused from this task.

Do not run Gradle or compile locally.

- [ ] **Step 7: Commit Task 1**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt
git commit -m "fix(focus): gate classic channel initial focus requests"
```

---

### Task 2: Wire Focus Ownership in ClassicChannelScreen

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt:165-385`

**Interfaces:**
- Consumes from Task 1:
  - `ClassicChannelItemList(shouldRequestInitialChannelFocusProvider: () -> Boolean, onInitialChannelFocusRequestConsumed: () -> Unit)`
- Produces:
  - screen-local `channelListInitialFocusPending: Boolean` state.
  - group browsing cancels pending channel focus requests before preview state changes.

- [ ] **Step 1: Add screen-level focus intent state**

In `ClassicChannelScreen.kt`, after the existing `focusedChannel` state block:

```kotlin
var focusedChannel by remember { mutableStateOf(
    if (initCurrentGroupIdx >= 0)
        currentChannelProvider()
    else
        focusedChannelGroup.channelList.firstOrNull() ?: Channel()
) }
```

Add:

```kotlin
var channelListInitialFocusPending by remember { mutableStateOf(true) }
```

The result should be:

```kotlin
var focusedChannel by remember { mutableStateOf(
    if (initCurrentGroupIdx >= 0)
        currentChannelProvider()
    else
        focusedChannelGroup.channelList.firstOrNull() ?: Channel()
) }
var channelListInitialFocusPending by remember { mutableStateOf(true) }
var epgListVisible by remember { mutableStateOf(false) }
```

- [ ] **Step 2: Cancel channel-list initial focus when group browsing begins**

In the `ClassicChannelGroupItemList` call, change the `onChannelGroupFocused` callback from:

```kotlin
onChannelGroupFocused = { group ->
    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_REGEX)) {
        pendingGroup = group
        showPasswordDialog = true
    } else {
        focusedChannelGroup = group
        focusFirstAvailableChannel(group)
        if (previewIptvSource == currentIptvSourceProvider()) {
            onChannelFavoriteListVisibleChange(group == ClassicPanelScreenFavoriteChannelGroup)
        }
    }
},
```

To:

```kotlin
onChannelGroupFocused = { group ->
    channelListInitialFocusPending = false
    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_REGEX)) {
        pendingGroup = group
        showPasswordDialog = true
    } else {
        focusedChannelGroup = group
        focusFirstAvailableChannel(group)
        if (previewIptvSource == currentIptvSourceProvider()) {
            onChannelFavoriteListVisibleChange(group == ClassicPanelScreenFavoriteChannelGroup)
        }
    }
},
```

This is the key focus-ownership rule: group focus still updates the preview, but it cannot authorize the channel list to steal focus.

- [ ] **Step 3: Pass the focus gate to ClassicChannelItemList**

In the `ClassicChannelItemList` call, after:

```kotlin
inFavoriteModeProvider = { 
    previewIptvSource == currentIptvSourceProvider() && 
    focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup 
},
```

Add:

```kotlin
shouldRequestInitialChannelFocusProvider = { channelListInitialFocusPending },
onInitialChannelFocusRequestConsumed = { channelListInitialFocusPending = false },
```

The tail of the call should become:

```kotlin
onChannelFavoriteToggle = onChannelFavoriteToggle,
onChannelFocused = { channel -> focusedChannel = channel },
showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
onUserAction = { screenAutoCloseState.active() },
inFavoriteModeProvider = { 
    previewIptvSource == currentIptvSourceProvider() && 
    focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup 
},
shouldRequestInitialChannelFocusProvider = { channelListInitialFocusPending },
onInitialChannelFocusRequestConsumed = { channelListInitialFocusPending = false },
```

- [ ] **Step 4: Static self-check for Task 2**

Read `ClassicChannelScreen.kt` and verify all of the following:

- `channelListInitialFocusPending` is initialized with `remember { mutableStateOf(true) }`.
- `onChannelGroupFocused` sets `channelListInitialFocusPending = false` before it changes `focusedChannelGroup` or calls `focusFirstAvailableChannel(group)`.
- `ClassicChannelItemList` receives both new parameters.
- No imports are added.
- No unrelated state, playback, EPG matching, IPTV source loading, or layout code changed.

Do not run Gradle or compile locally.

- [ ] **Step 5: Static behavior trace**

Trace these scenarios directly against the modified code:

1. **Panel open**
   - `channelListInitialFocusPending` starts as `true`.
   - The resolved initial channel item sees `initialFocusedProvider() == true`.
   - `shouldRequestInitialFocusProvider()` is true because `channelListInitialFocusPending` is true.
   - The channel item calls `tryRequestFocus()` and then `onInitialChannelFocusRequestConsumed()`, setting `channelListInitialFocusPending = false`.

2. **Group list Up/Down browsing**
   - Group item focus calls `onChannelGroupFocused`.
   - `channelListInitialFocusPending` is already false or is set false immediately.
   - `focusedChannelGroup` and `focusedChannel` still update for preview.
   - `ClassicChannelItemList` recomposes with the new list, but `hasFocus == false` and `shouldRequestInitialChannelFocusProvider() == false`, so channel items do not call `tryRequestFocus()`.

3. **Channel list already has focus and content refreshes**
   - `ClassicChannelItemList` has `hasFocus == true` from `.onFocusChanged`.
   - The item gate allows `tryRequestFocus()` through `hasFocus || shouldRequestInitialChannelFocusProvider()`.
   - Legitimate channel-list focus restoration still works while the channel list owns focus.

4. **Focus optimization off**
   - `Configs.uiFocusOptimize` only controls `saveFocusRestorer`.
   - The explicit `tryRequestFocus()` remains gated by `shouldRequestInitialFocusProvider()` regardless of `Configs.uiFocusOptimize`.

- [ ] **Step 6: Commit Task 2**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt
git commit -m "fix(focus): keep classic group browsing focus in group list"
```

---

### Task 3: Final Static Verification and Integration Commit Check

**Files:**
- Review: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt`
- Review: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`

**Interfaces:**
- Consumes the committed code from Tasks 1 and 2.
- Produces a final report; no code change is expected unless the static review finds an error.

- [ ] **Step 1: Re-read both modified files**

Use file reads, not Gradle, and verify:

- No missing commas in the `ClassicChannelItemList` call or signature.
- No duplicate parameter names.
- All new parameters have defaults.
- The private `ClassicChannelItem` call passes all required parameters.
- `onFocusChanged` import remains used in `ClassicChannelItemList.kt`.
- `mutableStateOf`, `remember`, and `setValue` remain used in both files.

- [ ] **Step 2: Search for all ClassicChannelItemList call sites**

Search for `ClassicChannelItemList(` across the repository. Expected call sites:

- Definition in `ClassicChannelItemList.kt`.
- Main call in `ClassicChannelScreen.kt`.
- Preview calls in `ClassicChannelItemList.kt`.

Because both new parameters have defaults, preview calls should remain valid without changes.

- [ ] **Step 3: Search for focus request paths**

Search for `tryRequestFocus()` inside `ClassicChannelItemList.kt`. Confirm:

- `scrollToFirst()` and `scrollToLast()` still request focus as direct user-navigation actions.
- The initial item `LaunchedEffect(Unit)` has the new combined gate.
- No other new unconditional focus request was introduced.

- [ ] **Step 4: Check git status**

```bash
git status --short
```

Expected after Tasks 1 and 2 commits:

```text

```

If static review required a small correction, commit only the corrected files with:

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt
git commit -m "fix(focus): correct classic channel focus gate wiring"
```

- [ ] **Step 5: Final response checklist**

Report these facts to the user:

- The root cause was confirmed in code.
- The fix separates preview updates from focus ownership.
- Group Up/Down preview no longer authorizes channel-list `requestFocus()`.
- Initial panel current-channel focus is preserved.
- No local compile was run because repository instructions prohibit it.
- Static verification was completed, or list the exact static issue if one remains.

---

## Plan Self-Review

- Spec coverage: Tasks 1 and 2 implement the explicit focus-intent gate, channel-list focus tracking, initial panel focus preservation, group browsing preview preservation, and independence from `Configs.uiFocusOptimize`. Task 3 covers the static verification plan required by the spec.
- Placeholder scan: no TBD/TODO/fill-in-later steps remain; all code changes include exact snippets.
- Type consistency: public provider names are consistent across producer and consumer: `shouldRequestInitialChannelFocusProvider` and `onInitialChannelFocusRequestConsumed`; private item names are `shouldRequestInitialFocusProvider` and `onInitialFocusRequested`.
