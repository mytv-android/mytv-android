# Classic Source Confirm Focus Handoff Design

Implemented in commit `85f7125d` (branch `beta`).

## Problem

In the classic channel panel, pressing OK on a source in the subscription source list should move focus to the target item of the group list. Two failure modes were reported:

- If the source has **not been loaded yet**, focus is lost and never lands on the first item of the group list that appears after loading.
- If the source **is already loaded**, focus is still lost on *some* devices, apparently correlated with stutter in the collapse animation of the source panel.

## Evidence and Root Cause

The focus handoff races the source panel's `AnimatedVisibility` collapse animation.

- Pressing OK runs `onIptvSourceSelected`, which sets `sourceListVisible = false` (starting the source panel's 150 ms `slideOutHorizontally` exit) and `channelGroupListInitialFocusPending = true` (`ClassicChannelScreen.kt`).
- Focus is requested only inside one `LaunchedEffect` in `ClassicChannelGroupItemList`, which consumes the one-shot pending flag based on the return value of `tryRequestFocus()`.
- `tryRequestFocus()` (`ui/utils/ModifierUtils.kt`) is `runCatching { requestFocus() }.isSuccess`. When the target node exists but the focus search finds no valid destination — because the whole tree is mid-relayout as the source panel collapses and slides — `FocusRequester.requestFocus()` **returns `false` instead of throwing**. `runCatching` therefore reports success, the pending flag is consumed, and focus is never recovered.
- Loaded source: the request fires immediately as the exit animation starts; whether it collides depends on whether the device drops frames, hence "some devices, related to stutter".
- Not-loaded source: at OK time the list is still the `[loading]` placeholder, so `indexOf(focusedChannelGroup) == -1` and the request is deferred until the fetch completes and the list recomposes — exactly during the collapse animation, hence effectively always reproducible.
- Low-end devices (`isLowPerformance`) or API < 29 force `animateLevel = 0` in `material/Visibility.kt` (no panel animation), so they never hit this, matching "only some devices".

## Design Goal

The focus request must be issued only after the source panel's collapse animation has fully finished and the layout is stable, eliminating the race at its source. Do not rely on the `runCatching` boolean, and do not use blind retry loops.

## Recommended Approach

Gate the focus handoff on the real end of the exit transition (option B). Animation duration on janky devices only delays when the gate opens; it never creates a race.

### Expose the transition state from `Visibility`

`material/Visibility.kt` gains an optional parameter:

```kotlin
transitionState: MutableTransitionState<Boolean>? = null
```

When provided, the animated branch uses `AnimatedVisibility(visibleState = transitionState, ...)` so the caller can observe the transition. When null, behavior is unchanged (`AnimatedVisibility(visibleProvider(), ...)`), so all other call sites are unaffected. The non-animated branch never reads the state.

### Gate the pending flag in `ClassicChannelScreen`

- Hold `val sourceListTransitionState = remember { MutableTransitionState(sourceListVisible) }` and `val sourceListTransition = rememberTransition(sourceListTransitionState)`, and sync `targetState` from `sourceListVisible` via a `LaunchedEffect`.
- Pass `transitionState = sourceListTransitionState` to the source panel `Visibility`.
- `onIptvSourceSelected` sets `sourceListVisible = false`, then sets `channelGroupListInitialFocusPending = true` only after the exit finishes:

```kotlin
if (sourcePanelAnimated) {
    snapshotFlow {
        sourceListTransition.currentState == false && sourceListTransition.isIdle
    }.filter { it }.first()
} else {
    withFrameNanos { } // no-animation path: release after one frame
}
channelGroupListInitialFocusPending = true
```

`sourcePanelAnimated` mirrors `Visibility`'s own `applyedAnimateLevel` gate (`SDK_INT >= Q && !isLowPerformance`), so the low-end / no-animation path releases after a single frame and cannot stall waiting for a transition that never runs.

The group-list target resolution (`sourceSelectionTargetGroupIndex`) is unchanged.

## Alternatives Considered

### Alternative A: Retry until focus actually lands

Drive focus off a pending state cleared only when `onFocusChanged` reports real focus, retrying across frames. Rejected: it is a blind-retry workaround that still fights the animation rather than removing the race, and the user explicitly preferred the gating approach.

### Alternative B: Gate on exit animation end (chosen)

Issue the request only after the collapse finishes. Fixes both loaded and not-loaded cases without depending on animation timing, and needs no retry loop. Slightly larger diff because `Visibility` must expose its transition state.

## Scope

Modified files:

- `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Visibility.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt`

No changes to playback, EPG matching, IPTV source loading, or the non-classic channel screen. `ClassicChannelGroupItemList` keeps its existing request logic and gains no retry loop.

## Verification

Local compilation was not possible in the authoring environment (Gradle distribution could not be downloaded), so verification is static plus device-side:

1. Re-read both modified files: imports present and non-redundant, parameters wired through call sites, no composable called from a non-composable callback, no-animation path always reaches the pending assignment.
2. Run `./gradlew :tv:testDebugUnitTest --tests "*ClassicSourceFocusPolicyTest*"` (the test only covers the pure function `sourceSelectionTargetGroupIndex`, which is unchanged).
3. On a device with panel animation enabled (not low-performance): pressing OK on a not-loaded source lands focus on the new group list's first item; on a loaded source, focus lands on the target group repeatedly without loss; low-performance mode works on both paths; pressing a direction key immediately after OK does not deadlock or leave nothing focused.

## Success Criteria

1. OK on a not-loaded source moves focus to the target group after load + collapse, on all devices.
2. OK on a loaded source moves focus to the target group reliably, independent of frame drops.
3. Low-performance / no-animation path still hands off focus (no regression).
4. Other `Visibility` call sites are behaviorally unchanged.
