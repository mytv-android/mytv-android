# Classic Channel Group Focus Ownership Design

## Problem

In the classic channel panel, moving focus between channel groups can unexpectedly move focus into the channel list. The user expectation is different: pressing Up/Down inside the group list should browse groups only. The channel list may update as a preview of the focused group, but it must not steal focus. The user should not need to press Left after every group change to return to the group list.

This is not solved by toggling `Configs.uiFocusOptimize`, because the immediate cause is an explicit item-level focus request inside the channel list, not only Compose `focusRestorer` behavior.

## Evidence and Root Cause

The relevant flow is in the classic panel:

- `ClassicChannelGroupItem` calls `onFocused()` from `onFocusChanged` when a group item receives focus.
- `ClassicChannelGroupItemList` forwards that focus event through `onChannelGroupFocused`.
- `ClassicChannelScreen` handles `onChannelGroupFocused` by assigning `focusedChannelGroup = group` and calling `focusFirstAvailableChannel(group)`.
- `focusFirstAvailableChannel(group)` changes `focusedChannel` to either the current playback channel in that group or the first channel in the group.
- `ClassicChannelItemList` receives the new `channelList` and `initialChannel`.
- The initial channel item runs `LaunchedEffect(Unit)` and calls `focusRequester.tryRequestFocus()` whenever `initialFocusedProvider()` is true.

That last step transfers focus to the first/current channel item even when the user is only moving through the group list. The logic therefore matches the reported behavior.

Recent git history supports this diagnosis:

- `26ec9ef1 fix(focus): separate group focus from selection to prevent focus jumping back to channel list` previously addressed this class of issue by separating group focus from group selection.
- `e9d71ad2` reverted that approach.
- `f01e3fcf fix(focus): prevent channel list from stealing focus when navigating back to group list` added a `hasFocus` guard so channel items only requested focus when the channel list already had focus.
- `db0c4655 fix(ui): focus current channel in classic panel` removed that guard so opening the panel could reliably focus the current channel, but it also made channel items able to steal focus during group browsing again.

## Design Goal

Separate **content preview state** from **focus ownership**:

- Group focus may update the previewed group and previewed channel.
- Updating the previewed channel list must not imply that the channel list owns focus.
- Channel items may request focus only when the current interaction intent allows the channel pane to own focus.

## Recommended Approach

Add an explicit focus-intent gate between `ClassicChannelScreen` and `ClassicChannelItemList`.

### State Ownership

`ClassicChannelScreen` remains the coordinator for cross-pane state:

- `focusedChannelGroup`: group currently being previewed/highlighted.
- `focusedChannel`: channel currently being previewed/highlighted within the previewed group.
- A new UI-local flag representing whether the channel list is allowed to perform its initial focus request.

The flag should be true only for cases where channel focus is intended:

1. The classic panel has just opened and should initially focus the current channel.
2. The channel list already has focus and its content is being refreshed.
3. The user explicitly enters the channel list from the group list, if such an explicit signal is needed by the implementation.

The flag should be false while the user is moving focus inside the group list.

### Group List Behavior

Keep the current preview behavior:

- When a group item receives focus, update `focusedChannelGroup`.
- Run `focusFirstAvailableChannel(group)` so the channel list content and selected/previewed channel stay in sync with the focused group.
- Do not treat this update as permission for the channel list to request focus.

This preserves the useful behavior where the right pane updates while browsing groups, without changing focus ownership.

### Channel List Behavior

`ClassicChannelItemList` should accept a semantic provider such as `allowInitialFocusRequestProvider` or `shouldRequestInitialChannelFocusProvider`.

Inside `ClassicChannelItem`, the initial focus effect should require both conditions:

- this item is the resolved initial channel; and
- the provider says the channel list may request initial focus.

Conceptually:

```kotlin
LaunchedEffect(Unit) {
    if (initialFocusedProvider() && shouldRequestInitialChannelFocusProvider()) {
        focusRequester.tryRequestFocus()
    }
}
```

The exact name should match surrounding code style.

### Channel List Focus Tracking

`ClassicChannelItemList` should track whether its own `LazyColumn` has focus using `Modifier.onFocusChanged { hasFocus = it.hasFocus }`.

This allows the provider to remain true while the channel list already owns focus, so refreshing content does not break legitimate channel-list navigation.

### Initial Panel Focus

Opening the classic panel should still focus the current channel. To preserve this:

- Initialize the focus-intent gate to allow the first channel-list initial focus request.
- After the initial request opportunity has been consumed or after group-list focus is observed, group browsing should no longer be able to trigger channel-list focus requests.

This avoids regressing the behavior fixed by `db0c4655` while preventing repeated focus stealing during group browsing.

## Alternatives Considered

### Alternative A: Only Restore the Previous `hasFocus` Guard

This is small and directly addresses the stealing focus path. However, by itself it does not explain panel-open initial focus versus group-browsing focus, which is why the later commit removed it. It is useful as part of the recommended design, but not sufficient as the whole design.

### Alternative B: Split Group Focus and Group Selection

Group focus would update only the group highlight; pressing Select would update the channel list. This is conceptually clean and was tried in `26ec9ef1`, but it changes the browsing model more than necessary. The current panel appears to support previewing channels while moving across groups, so this design preserves that behavior.

### Alternative C: Disable Focus Optimization

This is insufficient. The stealing focus path includes an explicit `tryRequestFocus()` from `ClassicChannelItem`, so disabling `focusRestorer` cannot reliably solve the reported behavior.

## Scope

Expected files:

- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`

No changes are planned for playback, EPG data matching, IPTV source loading, or the new non-classic channel screen unless implementation evidence shows the same root cause there.

## Verification Plan

The project instructions say not to compile locally, so verification will be static and code-path based:

1. Re-read every modified Kotlin file.
2. Check imports for unused or missing symbols.
3. Check that every new provider parameter is wired through all call sites.
4. Check that no composable function is called from a non-composable callback.
5. Trace the key scenarios:
   - Opening classic panel still allows current channel initial focus.
   - Moving Up/Down in group list updates the previewed channel list but keeps focus in the group list.
   - Moving from channel list back to group list does not get pulled back into the channel list.
   - Navigating within the channel list after it owns focus still keeps its current-channel focus restoration behavior.

## Success Criteria

1. Pressing Up/Down in the classic group list no longer moves focus to the first/current channel in the newly focused group.
2. The right-side channel list still updates to reflect the focused group.
3. Opening the classic panel still focuses the current channel as before.
4. Navigating from channel list back to group list does not immediately return focus to the channel list.
5. The fix does not depend on `Configs.uiFocusOptimize` being enabled or disabled.
6. Modified files pass static error review under the repository's no-local-compile constraint.
