# Channel Number Select: Back to Cancel & OK to Confirm

## Summary

Add two keyboard shortcuts to the channel number selection (数字选台) feature:
1. **Back key cancels** — pressing Back during number input clears the input and dismisses the overlay, without triggering the default back navigation.
2. **OK/Enter confirms immediately** — pressing OK (DPAD_CENTER) or Enter during number input immediately switches to the entered channel number, bypassing the debounce timer.

## Current Behavior

- User presses digit keys (0-9) to build a channel number string, shown in a top-right overlay.
- After input stops, a debounce timer waits (3s for 1 digit, 2s for 2 digits, 1s for 3 digits) then auto-switches.
- Pressing Back during input triggers the default `onBackPressed()` (exits the screen) — does not cancel the number entry.
- Pressing OK during input triggers the default select action — does not confirm the channel number.

## Design

### File 1: `ChannelNumberSelectState` (`ChannelNumberSelectScreen.kt`)

Add a `_cancelled` boolean flag to prevent the debounce callback from executing after cancel/confirm.

**New methods:**
- `cancel()`: sets `_channelNumber = ""` and `_cancelled = true`. The ongoing debounce flow will see `_cancelled == true` and skip the channel switch.
- `confirm()`: reads `_channelNumber`, calls the extracted `switchToChannel(number)` method, then resets `_channelNumber = ""` and `_cancelled = true`. If `_channelNumber` is empty, does nothing.
- `switchToChannel(number: String)` (private): parses the number string to an index, looks up the channel in `channelGroupList.channelList`, and calls `mainContentState.changeCurrentChannel(channel)`.

**Modified `observe()` method:**
After debounce resolves, check `_cancelled`. If true, reset `_cancelled = false` and continue. If false, call `switchToChannel(it)` and reset `_channelNumber = ""`.

### File 2: `MainContent.kt`

**Back key handling (line ~184):**
Replace the simple `backHandler { onBackPressed() }` with a conditional version using `backHandler(condition, callback)`:
- Condition: `channelNumberSelectState.channelNumber.isNotEmpty()`
- When true: call `channelNumberSelectState.cancel()` — consumes the back event, no screen exit.
- Below it, keep the existing `backHandler { onBackPressed() }` as the fallback (fires when channel number is empty).

**OK/Enter key handling (line ~208, `onSelect` callback):**
At the top of the existing `onSelect` lambda, add a guard:
- If `channelNumberSelectState.channelNumber.isNotEmpty()`, call `channelNumberSelectState.confirm()` and return early.
- Otherwise, fall through to the existing `getKeyDownEvent(...)` logic.

### Not Changed
- `handleKeyEvents` modifier — no new parameters needed.
- Debounce timing logic — unchanged.
- UI composables (`ChannelNumber`, `ChannelNumberSelectScreen`) — unchanged.

## Files Modified
1. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelNumberSelectScreen.kt`
2. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContent.kt`
