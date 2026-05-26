# ClassicChannelScreen Scroll Performance Optimization Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate frame drops when scrolling the ClassicChannelScreen channel list while video plays via SurfaceView.

**Architecture:** Remove expensive per-item recomposition triggers (scale animation, duplicate focus reads, unnecessary EPG polling) and lighten non-focused item rendering. Changes are scoped to 6 files with no structural changes.

**Tech Stack:** Kotlin, Jetpack Compose, Android TV

---

## Task 1: Remove scale animation from DenseListItem

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt:160-206`

The `animateFloatAsState` scale animation in DenseListItem triggers 6-10 frames of recomposition + re-measurement per focus change. Remove it entirely.

- [ ] **Step 1: Edit DenseListItem to remove scale animation**

In `ListItem.kt`, inside `DenseListItem` (starting line 142):

Remove line 164:
```kotlin
val scale by animateFloatAsState(if (isFocused) 1.02f else 1f, label = "scale")
```

Change line 196-206, remove `.scale(scale)` from the modifier chain:

```kotlin
val baseModifier = modifier.ifElse(
        enabled,
        Modifier.focusable(
            interactionSource = applyInteractionSource,
        )
    )
    .fillMaxWidth()
    .background(containerColor, shapes)
    .defaultMinSize(minHeight = 48.dp)
    .padding(horizontal = 12.dp, vertical = 4.dp)
```

Also remove the now-unused import at line 2:
```kotlin
import androidx.compose.animation.core.animateFloatAsState
```

And remove line 33:
```kotlin
import androidx.compose.ui.draw.scale
```

- [ ] **Step 2: Self-check — read the modified file and verify no compilation errors**

Read `ListItem.kt` and confirm:
- `animateFloatAsState` is not referenced anywhere in the file
- `.scale()` is not referenced anywhere in the file
- The `baseModifier` chain has no missing dots or broken chain
- `isFocused` is still used for `containerColor`, `shapes`, `contentColors` derivedStateOf blocks (these stay)
- `DenseListItem` still accepts `interactionSource` parameter

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt
git commit -m "perf: remove scale animation from DenseListItem to reduce recomposition during scroll"
```

---

## Task 2: Add `isFocused` parameter to DenseListItem, remove internal `collectIsFocusedAsState`

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt:142-231`

Currently DenseListItem derives `isFocused` internally via `applyInteractionSource.collectIsFocusedAsState()`. We'll accept it as a parameter so callers can provide it more efficiently.

- [ ] **Step 1: Add `isFocused` parameter to DenseListItem**

Change the DenseListItem signature to add `isFocused: Boolean = false` parameter. Remove the internal `isFocused` derivation from `collectIsFocusedAsState()`:

```kotlin
@Composable
fun DenseListItem(
    selected: Boolean,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    overlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
    contentColor: Color = contentColorFor(color),
    focusedContainerColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
    focusedContentColor: Color = contentColorFor(focusedContainerColor),
    selectedContainerColor: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f),
    selectedContentColor: Color = contentColorFor(selectedContainerColor),
    shape:Shape = MaterialTheme.shapes.extraExtraLarge,
    selectedShape:Shape = MaterialTheme.shapes.medium,
    focusedShape:Shape = MaterialTheme.shapes.large,
    interactionSource: MutableInteractionSource? = null,
    isFocused: Boolean = false,
){
```

Remove the line:
```kotlin
val isFocused = applyInteractionSource.collectIsFocusedAsState().value
```

- [ ] **Step 2: Self-check — verify all DenseListItem call sites still compile**

Grep for `DenseListItem(` across the project. Every call site already passes `interactionSource`, so the new `isFocused` parameter uses its default value (`false`) for existing callers that don't pass it. Verify:
- `ClassicChannelItem` in `ClassicChannelItemList.kt` — passes `interactionSource` explicitly, needs to also pass `isFocused` (will be done in Task 4)
- `ClassicChannelGroupItem` in `ClassicChannelGroupItemList.kt` — passes `interactionSource`, needs to also pass `isFocused` (will be done in Task 4)
- Any other callers use default `isFocused = false` which is fine for now

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt
git commit -m "perf: add isFocused parameter to DenseListItem, remove internal collectIsFocusedAsState"
```

---

## Task 3: Add `enabled` parameter to `rememberEpgProgrammeRecent`

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt:453-467`

Add an `enabled` parameter that controls whether the polling `LaunchedEffect` starts. When disabled, only return cached data without polling.

- [ ] **Step 1: Add `enabled` parameter**

Change the function:

```kotlin
@Composable
fun rememberEpgProgrammeRecent(
    provider: () -> EpgProgrammeRecent? = { null },
    enabled: Boolean = true,
): EpgProgrammeRecent? {
    var recentEpgProgramme by remember { mutableStateOf<EpgProgrammeRecent?>(null) }
    val currentProvider by rememberUpdatedState(provider)
    LaunchedEffect(Unit) {
        if (!enabled) return@LaunchedEffect
        while (isActive && recentEpgProgramme == null) {
            recentEpgProgramme = EpgList.action(currentProvider)
            if (recentEpgProgramme == null) delay(300)
        }
    }

    return recentEpgProgramme
}
```

The `enabled` parameter defaults to `true` so all existing callers continue working unchanged.

- [ ] **Step 2: Self-check — verify the function signature and existing callers**

Grep for `rememberEpgProgrammeRecent` across the project. All existing callers don't pass `enabled`, so they get the default `true` — no breakage.

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt
git commit -m "perf: add enabled parameter to rememberEpgProgrammeRecent to control polling"
```

---

## Task 4: Optimize ClassicChannelItem — focus state, EPG polling control, lightweight items

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`

This is the main optimization task. Three changes in ClassicChannelItem:
1. Replace `collectIsFocusedAsState()` with `onFocusEvent` callback
2. Pass `isFocused` to DenseListItem
3. Enable EPG polling only for focused/selected items
4. Skip logo for non-focused, non-selected items

- [ ] **Step 1: Replace `collectIsFocusedAsState` with `onFocusEvent` in ClassicChannelItem**

In `ClassicChannelItem` (starting line 215), change lines 232-233:

Remove:
```kotlin
val interactionSource = remember { MutableInteractionSource() }
val isFocused = interactionSource.collectIsFocusedAsState().value
```

Replace with:
```kotlin
val interactionSource = remember { MutableInteractionSource() }
var isFocused by remember { mutableStateOf(false) }
```

And add a focus state tracker using `onFocusEvent` inside the existing `Modifier.onFocusChanged` at line 348. The current code is:

```kotlin
.onFocusChanged {
    if (it.isFocused) onChannelFocused()
}
```

Change to:
```kotlin
.onFocusChanged {
    isFocused = it.isFocused
    if (it.isFocused) onChannelFocused()
}
```

This eliminates the `collectIsFocusedAsState()` subscription that causes double recomposition on focus change.

- [ ] **Step 2: Pass `isFocused` to DenseListItem**

In the `DenseListItem` call (line 345), add the `isFocused` parameter:

```kotlin
DenseListItem(
    // ... existing params ...
    interactionSource = interactionSource,
    isFocused = isFocused,
)
```

- [ ] **Step 3: Control EPG polling with `enabled` parameter**

In `ClassicChannelItem`, change line 229 from:

```kotlin
val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)
```

To:

```kotlin
val recentEpgProgramme = rememberEpgProgrammeRecent(
    provider = recentEpgProgrammeProvider,
    enabled = isFocused || isSelected,
)
```

- [ ] **Step 4: Skip logo for non-focused, non-selected items**

Wrap the logo sections in `ClassicChannelItem` with an `isFocused || isSelected` check. In the `Box` at line 260 that shows the channel number/logo area, the content depends on `showChannelNo`.

For the `showChannelNo = true` branch (line 262-307), the logo part is the `ChannelsChannelItemLogo` call at lines 289-306. Wrap only the logo, keeping the channel number always visible.

For the `showChannelNo = false` branch (line 308-327), the whole thing is a `ChannelsChannelItemLogo`. Show a simpler fallback when not focused/selected.

Change lines 259-329 to:

```kotlin
val showChannelNo = Configs.uiClassicShowChannelNo
val showFullItem = isFocused || isSelected
Box(modifier = Modifier.width(if (showChannelNo) 120.dp else 60.dp).fillMaxHeight()) {
    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleLarge) {
        if (showChannelNo) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.35f),
                        shape = MaterialTheme.shapes.large,
                    )
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            shape = MaterialTheme.shapes.extraLarge,
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        channel.no,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (showFullItem) {
                    ChannelsChannelItemLogo(
                        modifier = Modifier.weight(1f).fillMaxHeight().aspectRatio(16 / 9f),
                        channelProvider = { channel },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                                shape = MaterialTheme.shapes.large
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                channel.name.take(1),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiary,
                            )
                        }
                    }
                }
            }
        } else {
            if (showFullItem) {
                ChannelsChannelItemLogo(
                    modifier = Modifier.align(Alignment.Center),
                    channelProvider = { channel },
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                            shape = MaterialTheme.shapes.large
                        )
                    ) {
                        Text(
                            channel.no,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.align(Alignment.Center).padding(vertical = 10.dp),
                        )
                    }
                }
            } else {
                Text(
                    channel.no,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier.align(Alignment.Center).padding(vertical = 10.dp),
                )
            }
        }
    }
}
```

- [ ] **Step 5: Self-check — read the modified file and verify**

Read `ClassicChannelItemList.kt` and confirm:
- `collectIsFocusedAsState` is no longer imported or used in `ClassicChannelItem`
- `isFocused` is set via `onFocusChanged` callback
- `DenseListItem` receives both `interactionSource` and `isFocused`
- `rememberEpgProgrammeRecent` receives `enabled = isFocused || isSelected`
- Logo is skipped for non-focused, non-selected items
- The `interactionSource` is still created with `remember` and passed to DenseListItem for its `focusable()` modifier
- No unused imports

- [ ] **Step 6: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt
git commit -m "perf: optimize ClassicChannelItem focus tracking, EPG polling, and skip logo for non-focused items"
```

---

## Task 5: Optimize ClassicChannelGroupItem focus state

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt:166-221`

Same pattern as Task 4 — replace `collectIsFocusedAsState()` with `onFocusEvent`, pass `isFocused` to DenseListItem.

- [ ] **Step 1: Replace focus tracking in ClassicChannelGroupItem**

In `ClassicChannelGroupItem` (line 166), change lines 176-177:

Remove:
```kotlin
val interactionSource = remember { MutableInteractionSource() }
val isFocused = interactionSource.collectIsFocusedAsState().value
```

Replace with:
```kotlin
val interactionSource = remember { MutableInteractionSource() }
var isFocused by remember { mutableStateOf(false) }
```

Update the `onFocusChanged` modifier (line 182-184) to also track focus state:

```kotlin
.onFocusChanged {
    isFocused = it.isFocused
    if (it.isFocused) onFocused()
}
```

Add `isFocused` to the DenseListItem call (line 179):

```kotlin
DenseListItem(
    // ... existing params ...
    interactionSource = interactionSource,
    isFocused = isFocused,
)
```

- [ ] **Step 2: Self-check — verify no `collectIsFocusedAsState` in this file**

Grep the file for `collectIsFocusedAsState` — should find zero matches. The import at line 9 can be removed.

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt
git commit -m "perf: optimize ClassicChannelGroupItem focus tracking with onFocusEvent"
```

---

## Task 6: Add `beyondBoundsItemCount` to LazyColumns

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt:149`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt:122`

The custom `LazyColumn` wrapper doesn't expose `beyondBoundsItemCount`. We need to add it.

- [ ] **Step 1: Add `beyondBoundsItemCount` parameter to custom LazyColumn**

In `LazyColumn.kt`, add parameter to the function signature:

```kotlin
@Composable
fun LazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical =
        if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    backHandler: Boolean = false,
    initialFocusRequester: FocusRequester? = null,
    beyondBoundsItemCount: Int = 0,
    content: LazyListScope.(LazyListRuntime) -> Unit,
)
```

Pass it to the underlying `androidx.compose.foundation.lazy.LazyColumn` call:

```kotlin
androidx.compose.foundation.lazy.LazyColumn(
    modifier = modifier
        .dpadSpeedLimit()
        .focusGroup()
        .saveFocusRestorer { initialFocusRequester ?: firstItemFocusRequester }
        .backHandler({ backHandler && !isFirstItemFocused }) {
            coroutineScope.launch {
                scrollToFirst()
                firstItemFocusRequester.tryRequestFocus()
            }
        },
    state = state,
    contentPadding = contentPadding,
    reverseLayout = reverseLayout,
    verticalArrangement = verticalArrangement,
    horizontalAlignment = horizontalAlignment,
    flingBehavior = flingBehavior,
    userScrollEnabled = userScrollEnabled,
    beyondBoundsItemCount = beyondBoundsItemCount,
    content = {
        content(
            LazyListRuntime(
                LazyListDirection.Vertical,
                firstItemFocusRequester,
                lastItemFocusRequester,
                { isFirstItemFocused = it },
                { scrollToFirst() },
                { scrollToLast() },
            )
        )
    },
)
```

- [ ] **Step 2: Pass `beyondBoundsItemCount = 2` in ClassicChannelItemList**

In `ClassicChannelItemList.kt`, add to the LazyColumn call at line 149:

```kotlin
LazyColumn(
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
    state = listState,
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    beyondBoundsItemCount = 2,
) { _ ->
```

- [ ] **Step 3: Pass `beyondBoundsItemCount = 2` in ClassicChannelGroupItemList**

In `ClassicChannelGroupItemList.kt`, add to the LazyColumn call at line 122:

```kotlin
LazyColumn(
    modifier = modifier
        .width(140.dp)
        .fillMaxHeight()
        .ifElse(
            Configs.uiFocusOptimize,
            Modifier.saveFocusRestorer {
                val index = channelGroupList.indexOf(focusedChannelGroup).takeIf { it >= 0 } ?: 0
                itemFocusRequesterList.getOrElse(index) { FocusRequester.Default }
            }
        ),
    state = listState,
    flingBehavior = flingBehavior,
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    beyondBoundsItemCount = 2,
) { _ ->
```

- [ ] **Step 4: Self-check**

Read all three modified files. Verify:
- `LazyColumn.kt` accepts `beyondBoundsItemCount` with default `0` (backward compatible)
- Both caller sites pass `beyondBoundsItemCount = 2`
- No compilation errors in modifier chains

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyColumn.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt
git commit -m "perf: add beyondBoundsItemCount=2 to channel list LazyColumns"
```

---

## Task 7: Remove unused imports

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt`

- [ ] **Step 1: Clean up imports**

In `ClassicChannelItemList.kt`, remove if no longer used:
```kotlin
import androidx.compose.foundation.interaction.collectIsFocusedAsState
```

In `ClassicChannelGroupItemList.kt`, remove if no longer used:
```kotlin
import androidx.compose.foundation.interaction.collectIsFocusedAsState
```

In `ListItem.kt`, remove if no longer used:
```kotlin
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.scale
```

Also check if `collectIsFocusedAsState` import is still needed in ListItem.kt — the `ListItem` composable (not DenseListItem) still uses it at line 68, so keep that import.

- [ ] **Step 2: Final self-check — read all modified files**

Read all 6 modified files:
1. `ListItem.kt` — no `animateFloatAsState`, no `.scale()`, DenseListItem has `isFocused` param
2. `ClassicChannelItemList.kt` — no `collectIsFocusedAsState`, uses `onFocusChanged`, passes `isFocused`
3. `ClassicChannelGroupItemList.kt` — no `collectIsFocusedAsState`, uses `onFocusChanged`, passes `isFocused`
4. `ChannelsChannelItem.kt` — `rememberEpgProgrammeRecent` has `enabled` param
5. `LazyColumn.kt` — has `beyondBoundsItemCount` param
6. No unused imports in any file

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "chore: clean up unused imports after scroll performance optimization"
```
