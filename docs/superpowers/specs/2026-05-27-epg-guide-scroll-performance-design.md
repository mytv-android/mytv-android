# EPG Guide Scroll Performance Design

## Problem

`EPGGuideScreen` feels slow both when entering the page and when moving focus up or down one row at a time. The target data size is medium: roughly 100-300 channels with normal EPG volume. The preferred behavior is to keep the preview feature, but delay playback preparation while the user is actively browsing.

## Goals

- Reduce visible jank when opening the EPG guide.
- Make single-step up/down focus movement feel responsive.
- Keep hero text/details updating immediately on focus change.
- Delay preview playback preparation until focus settles.
- Keep the existing screen layout and visual design.

## Non-goals

- No redesign of the EPG screen.
- No removal of preview playback.
- No broad refactor of the video player architecture.
- No local Gradle compilation, per repository instructions.

## Root-cause hypotheses from code inspection

- `EpgGuideCombinedGrid.kt` tracks `focusedChannelIndex` and calls `listState.scrollToItem(focusedChannelIndex + 1)` whenever focus changes. This can turn every up/down focus move into a synchronous list scroll task even when Compose focus navigation already keeps the focused item visible.
- `EpgGuideScreen.kt` prepares the preview player whenever `line` changes. Because `line` is derived from `focusedChannel`, moving focus up/down can repeatedly call `player.prepare(line)`.
- `EpgGuideCombinedGrid.kt` builds row timeline blocks and virtualized row data inside each visible row. This is necessary work, but it should be kept stable and avoid avoidable recomposition and measurement churn.

## Recommended approach

Use a layered performance fix:

1. Make focus movement cheap.
   - Remove or narrowly limit the focus-change `scrollToItem` effect in `EpgGuideCombinedGrid`.
   - Let `LazyColumn` and TV focus navigation handle normal item visibility.
   - Keep immediate `onProgramFocused` callbacks so the hero text stays responsive.

2. Delay preview preparation.
   - Split immediate focus state from preview playback state in `EpgGuideScreen`.
   - On focus change, update `focusedChannel` and `focusedProgram` immediately.
   - Start a cancellable `LaunchedEffect` delay, then update a separate preview line state only if focus remains stable.
   - Call `player.prepare()` from the delayed preview line, not from every focused channel change.
   - A delay around 500-800ms is appropriate for remote-control browsing; implementation can choose a single simple value.

3. Reduce LazyColumn item churn.
   - Add `contentType = { _, _ -> "channel" }` to the channel `itemsIndexed` in `EpgGuideCombinedGrid`.
   - Keep stable keys based on channel identity rather than creating behavior tied to the current visible index where possible.
   - Avoid new abstractions unless required by the minimal fix.

4. Keep row calculations stable.
   - Preserve the existing row virtualization idea, but ensure its inputs are remembered with correct keys.
   - Avoid moving large calculations into every focus-change path.

## Expected behavior

- Entering EPG should avoid unnecessary immediate playback preparation until a channel/program focus settles.
- Pressing up/down once should move focus and update text without forcing a player prepare on the same interaction.
- Holding or repeatedly pressing up/down should cancel prior preview-delay work and prepare only for the final settled row.
- After the delay, the preview card should load the selected channel as it does today.

## Verification plan

Because this repository instructs agents not to compile locally, verification will be static and code-review based:

- Re-read every modified Kotlin file.
- Check imports for unused additions/removals.
- Check `@Composable` context usage and `LaunchedEffect` keys.
- Check callback wiring from `EpgGuideCombinedGrid` to `EpgGuideScreen`.
- Confirm the delayed preview state cannot call `line!!` when no delayed line exists.
- Confirm the implementation does not change unrelated layout or visual styling.

Manual runtime verification for a device build should check:

- Open EPG with medium-size data and confirm initial page entry is smoother.
- Press up/down once and confirm focus moves without a visible pause.
- Rapidly press or hold up/down and confirm preview playback waits until browsing stops.
- Stop on one row and confirm preview eventually loads for that row.
