# QuickOpScreen Time Style Unification & ClassicChannelScreen Focus Fix

## Problem

1. **Time style inconsistency**: `QuickOpScreen`'s top-right time display uses `tertiaryContainer` / `onTertiaryContainer` color tokens, while `ClassicChannelScreen` (via `ChannelScreenTopRight`) uses `tertiary` / `onTertiary`. The user wants QuickOpScreen to match ClassicChannelScreen's style.

2. **ClassicChannelScreen initial focus missing**: Opening the classic channel panel requires pressing an extra confirm key to activate focus. Root cause: commits `f3c60b69` and `ce9efa35` added `saveFocusRestorer` to `EpgProgrammeItemList` with `focusOnLive = Configs.uiFocusOptimize`. The `focusRestorer` modifier fires on first composition, competing with `ClassicChannelItem`'s `LaunchedEffect { tryRequestFocus() }` for initial focus. Neither wins cleanly, leaving no item focused.

## Design

### Change 1: Unify QuickOpScreen time style with ChannelScreenTopRight

**File**: `tv/.../screensold/quickop/QuickOpScreen.kt`

In `QuickOpScreenTop` (lines 131-161):

- Change `hazeStyle` from `HazeMaterials.thin(MaterialTheme.colorScheme.tertiaryContainer)` to `HazeMaterials.thin(MaterialTheme.colorScheme.tertiary)` — matching `ChannelScreenTopRight`.

- Change the date-time Box background from `MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)` to `MaterialTheme.colorScheme.onTertiary.copy(alpha = 0.8f)` — matching `ChannelScreenTopRight`.

- Keep `QuickOpScreenTop` as a separate composable. It cannot be replaced by `ChannelScreenTopRight` because `ChannelScreenTopRight` uses `fillMaxSize()` internally, which would overlap `QuickOpScreenBottom` in the shared parent Box. The two composables share the same visual tokens now, so divergence risk is low.

**Why**: The user explicitly requested full consistency. Changing only the color tokens achieves identical visual appearance while preserving the different layout contexts (QuickOpScreen uses `Modifier.align(TopEnd)` on the outer Box; ChannelScreenTopRight uses `fillMaxSize` + inner `Row.align(TopEnd)`).

### Change 2: Remove EPG focus restorer that competes with channel list initial focus

**File**: `tv/.../screensold/epg/components/EpgProgrammeItemList.kt`

- Remove the `ifElse(Configs.uiFocusOptimize, Modifier.saveFocusRestorer { ... })` from the `LazyColumn` modifier (lines 62-68). The LazyColumn modifier becomes just `modifier` with no conditional focus restorer.

- Remove the `itemFocusRequesterList` (lines 45-47) and `initialFocusIndex` (lines 50-53) since they were only used by `saveFocusRestorer`.

- Remove `Modifier.focusRequester(itemFocusRequesterList[index])` from each `EpgProgrammeItem` (line 78). Items no longer need per-item FocusRequesters for focus restoration.

- Remove the `focusOnLive` parameter from `EpgProgrammeItemList`'s function signature (line 40) and its usage at line 84 in `ClassicEpgItemList`.

- Remove unused imports: `FocusRequester`, `focusRequester`, `ifElse`, `saveFocusRestorer`, `Configs`, `isLive`, `max`.

**File**: `tv/.../screensold/classicchannel/components/ClassicEpgItemList.kt`

- Remove `focusOnLive = Configs.uiFocusOptimize` from the `EpgProgrammeItemList` call (line 84). The `focusOnLive` parameter is being removed from `EpgProgrammeItemList`.

- Remove the `Configs` import if no longer used elsewhere in this file.

**Why**: The `saveFocusRestorer` on the EPG list fires during initial composition and competes with the channel list's `LaunchedEffect { tryRequestFocus() }`. Removing it eliminates the competition, ensuring the channel list always gets initial focus. When the user navigates right into the EPG, Compose's default focus traversal will land on the first focusable EPG item — the same behavior that existed before the focus optimization was added.

## Scope

- Only the two files listed above plus `ClassicEpgItemList.kt`.
- No changes to `ClassicChannelItemList`, `ClassicChannelGroupItemList`, or any other screen.
- No new abstractions or parameters.

## Success Criteria

1. QuickOpScreen top-right time display is visually identical to ClassicChannelScreen's `ChannelScreenTopRight` (same colors, same layout, same haze style).
2. Opening ClassicChannelScreen immediately focuses the current channel item in the channel list — no extra key press needed.
3. Navigating right from the channel list into the EPG still works; focus lands on a focusable EPG item.
4. No compilation errors in modified files.