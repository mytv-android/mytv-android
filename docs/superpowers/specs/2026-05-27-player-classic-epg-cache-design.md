# Player Classic Channel EPG Cache Design

## Background

Users report that programme information appears in `DashboardScreen` and `EpgGuideScreen`, but not in `PlayerActivity`'s `ClassicChannelScreen`. The missing information includes the classic channel item summaries, the right-side programme list, and the bottom channel info card.

## Root Cause

`ClassicChannelScreen` already receives and consumes an `epgListProvider` in all affected areas:

- Channel item summaries use `epgListProvider().recentProgramme(...)`.
- The right-side programme list uses `epgListProvider().match(...)`.
- The bottom info card uses `epgListProvider().recentProgramme(...)`.

The difference is process ownership. `DashboardScreen` and `EpgGuideScreen` use the main process `MainViewModel` state, while `PlayerActivity` runs in the isolated `:player` process and creates its own `MainViewModel`. That player-process `MainViewModel` publishes `Ready` after channels load, then loads EPG asynchronously.

`MainViewModel.refreshEpg()` currently returns before reading anything if the current hour is earlier than `Configs.epgRefreshTimeThreshold`. This prevents network refresh, but it also prevents the player process from loading an existing EPG cache into `MainUiState.Ready.epgList`. The main process can still show programme data because it already has EPG in memory, while the player process sees an empty `EpgList`.

## Design

Fix the data-loading layer, not `ClassicChannelScreen`.

Change `MainViewModel.refreshEpg()` so the refresh threshold only controls whether network refresh is allowed. When the threshold blocks refresh, the player process should still attempt to read existing EPG cache with `noCache = false` and merge it into `MainUiState.Ready.epgList`.

The intended behavior is:

1. If EPG is disabled, return as before.
2. If `MainUiState` is not `Ready`, return as before.
3. Build the filtered channel set and EPG source list as today.
4. Determine whether network refresh is allowed:
   - `epgRefreshTimeThreshold < 0`: force refresh on startup.
   - current hour >= threshold: allow normal cache-expiry refresh.
   - current hour < threshold: cache-only load.
5. For cache-only load, call `EpgRepository.getEpgList(false)` so existing cache can be decoded, but no forced refresh occurs.
6. If cache is missing or invalid, preserve the existing non-blocking behavior and keep `epgList` empty.
7. Keep the final `_uiState.value = currentState.copy(epgList = epgList)` merge unchanged.

## Out of Scope

- Do not add Classic UI fallback text, loading indicators, or polling behavior.
- Do not introduce cross-process EPG sharing.
- Do not change Dashboard, EPGGuide, or programme matching semantics.
- Do not alter the user's refresh threshold setting meaning beyond allowing cached data to be read.

## Verification

Per repository instructions, do not compile locally. After code changes, perform a static self-check by rereading modified Kotlin files and verifying:

- `MainViewModel.refreshEpg()` still runs only after `MainUiState.Ready`.
- Cache-only mode does not force a network refresh.
- Missing cache continues to produce an empty `EpgList` without blocking channel loading.
- `ClassicChannelScreen` receives the restored `Ready.epgList` through the existing provider path.
- No unresolved imports, type mismatches, or coroutine context issues are introduced.
