# ClassicChannelScreen Scroll Performance Optimization

**Date:** 2026-05-26
**Scope:** Optimize LazyColumn scroll frame drops when video (SurfaceView, hardware decode) is playing in the background.

## Problem

When playing video via SurfaceView with hardware decoding, scrolling the ClassicChannelScreen channel list (up/down with DPad) drops frames noticeably. Video playback itself is smooth — the issue is purely Compose rendering performance.

## Root Causes (by severity)

1. **DenseListItem scale animation** — `animateFloatAsState(if (isFocused) 1.02f else 1f)` triggers 6-10 frames of recomposition + `Modifier.scale()` re-measurement per focus change.
2. **EPG polling per visible item** — Every visible item starts a `LaunchedEffect` polling EPG data at 300ms intervals. 10 visible items = 10 concurrent polling coroutines.
3. **Duplicate focus state reads** — Both `ClassicChannelItem` and `DenseListItem` call `collectIsFocusedAsState()` on the same `MutableInteractionSource`, double-subscribing to snapshot state.
4. **Non-focused items do full rendering** — Every item loads logo, computes EPG progress bar, creates InteractionSource regardless of focus/selection state.

## Design

### Part 1: Remove focus scale animation

**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt`

- Remove `animateFloatAsState` scale animation (1.0 → 1.02f) from DenseListItem.
- Remove `Modifier.scale(scale)` from the item Modifier chain.
- Focus state is already visually indicated by `containerColor`, `shapes`, `contentColors` changes via `derivedStateOf` — no visual regression.
- The 1.02x scale is imperceptible on TV; removing it eliminates the most expensive per-focus-change recomposition source.

### Part 2: EPG polling optimization

**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt` (rememberEpgProgrammeRecent)
**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`

- Add an `enabled` parameter to `rememberEpgProgrammeRecent` to control whether the polling `LaunchedEffect` starts.
- Only pass `enabled = true` for the currently selected channel and the focused item.
- Non-selected, non-focused items read cached EPG data (already resolved from previous focus) without starting a coroutine.
- This reduces concurrent polling from ~10 to at most 2.

### Part 3: Lightweight non-focused items + beyondBoundsItemCount

**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`
**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt`
**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicEpgItemList.kt`
**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyColumn.kt`

- For non-focused AND non-selected channel items, render a simplified layout:
  - No logo (`ChannelsChannelItemLogo` skipped).
  - No EPG progress bar (skip `widthFraction` computation).
  - Plain text: channel number + name + EPG title.
- Focused or selected items keep full rich layout (logo, progress, etc.).
- Add `beyondBoundsItemCount = 2` to all three LazyColumns (group, channel, EPG) to limit prefetch.

Visual impact: Items scrolling through at speed show simplified text-only. Focused and selected items display full content. On TV with slow DPad scrolling, this is barely noticeable.

### Part 4: Reduce focus state read overhead

**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`
**File:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt`

- Replace `collectIsFocusedAsState()` with `onFocusEvent` callback writing to a single `remember { mutableStateOf(false) }`.
- Pass `isFocused: Boolean` as a parameter into `DenseListItem` instead of having DenseListItem create its own `collectIsFocusedAsState()` subscription.
- Result: focus change triggers one state write instead of two snapshot subscription notifications.

## Files Modified

| File | Changes |
|------|---------|
| `ListItem.kt` | Remove scale animation, accept `isFocused` param |
| `ClassicChannelItemList.kt` | Lightweight items, onFocusEvent, EPG enabled control |
| `ClassicChannelGroupItemList.kt` | beyondBoundsItemCount |
| `ClassicEpgItemList.kt` | beyondBoundsItemCount |
| `LazyColumn.kt` | beyondBoundsItemCount parameter |
| `ChannelsChannelItem.kt` | rememberEpgProgrammeRecent `enabled` param |

## What We're NOT Doing

- Not switching to TextureView (worse video performance).
- Not changing the overall screen layout or panel structure.
- Not removing haze blur (separate concern, already gated behind uiPerformanceMode).
- Not modifying SurfaceView configuration (video playback is fine as-is).
