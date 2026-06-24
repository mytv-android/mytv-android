# EPG Programme Wrap Navigation Design

## Goal

Make the replay programme list wrap focus within the current day's programmes when navigating with a TV remote, and keep the "show replay badge" preference local to the device rather than included in cloud sync import/export data.

## Scope

Implement two constrained behaviours:

1. In the current day's replay programme list, support bidirectional focus wrapping:
   - When focus is on the first programme, pressing Up moves focus to the last programme in the same list.
   - When focus is on the last programme, pressing Down moves focus to the first programme in the same list.
   - Middle items keep their existing focus movement.
2. Preserve `Configs.uiShowReplayBadge` as a local-only UI setting:
   - Do not add it to `Configs.Partial`.
   - Do not add it to `Configs.toPartial()`.
   - Do not add it to `Configs.fromPartial()`.
   - Cloud sync export/import must not overwrite this preference.

Do not change playback, reservation, live-return, EPG parsing, date switching, programme ordering, or visual styling.

## Current Context

`EpgProgrammeItemList` renders the programme list and already owns the list-level focus infrastructure:

- It reads `epgProgrammeListProvider()`.
- It computes `initialFocusIndex` from the current playback programme or the live programme.
- It creates one `FocusRequester` per programme.
- It uses a `LazyColumn` and `LazyListState`.
- It calls `EpgProgrammeItem` for each programme.

`EpgProgrammeItem` owns item display and select-key behaviour:

- Finished programme with playback support calls `onPlayback()`.
- Live programme calls `onLive()`.
- Future programme calls `onReserve()`.

The replay badge setting already exists as `Configs.uiShowReplayBadge`. Current cloud sync data is built through `CloudSync.getData()` and `Configs.toPartial()`, then applied through `CloudSyncData.apply()` and `Configs.fromPartial()`. The replay badge setting is not part of that partial config and should remain excluded.

## Proposed Approach

Use a minimal list-layer focus wrap.

`EpgProgrammeItemList` should pass direction-key callbacks to each `EpgProgrammeItem`. The list knows each item index and can determine whether an item is at the top or bottom boundary. When the focused boundary item receives the matching direction key, the list scrolls to the target boundary item and requests focus there.

Recommended behaviour:

```text
index == 0 and Up pressed
  -> targetIndex = epgProgrammeList.lastIndex

index == epgProgrammeList.lastIndex and Down pressed
  -> targetIndex = 0

all other direction presses
  -> existing/default focus movement
```

The wrap is limited to the current `epgProgrammeList`. It must not ask the day selector for another date or synthesize programmes from a neighbouring day.

## Component Design

### `EpgProgrammeItemList`

Responsibilities stay list-level:

- Render the current programme list.
- Maintain `LazyListState` and per-item `FocusRequester`s.
- Detect whether an item is the first or last item.
- Execute wrap navigation when boundary items request it.

Wrap navigation should:

1. Ignore empty lists and no-op for single-item lists.
2. Treat the action as a user action by calling `onUserAction()`.
3. Scroll the `LazyColumn` to the target index.
4. Request focus on the target item's `FocusRequester` using the existing safe request style.

Scrolling and focus requests are imperative side effects. They should run from a coroutine or equivalent side-effect path, not directly as ordinary composition work.

### `EpgProgrammeItem`

Responsibilities stay item-level:

- Display programme time, title, description, live/replay/reserve indicators.
- Preserve existing select-key behaviour exactly.
- Expose optional direction callbacks such as `onMoveUp` and `onMoveDown`, or equivalent naming consistent with project style.

The new callbacks should default to no special handling so existing previews or future callers are not forced to change unless they need custom focus navigation.

## Data Flow

### Focus wrap flow

1. `EpgProgrammeItemList` receives the current day's `epgProgrammeList`.
2. For each rendered item, the list derives whether Up or Down should wrap:
   - first item: Up wraps to `lastIndex`
   - last item: Down wraps to `0`
3. `EpgProgrammeItem` receives callbacks for those boundary actions.
4. On a boundary key event, the list scrolls and focuses the target item.
5. Playback, reserve, and live-return callbacks remain unchanged.

### Cloud sync flow

Export remains:

```text
CloudSync.getData()
  -> Configs.toPartial()
  -> CloudSyncData(configs = partial.desensitized())
```

Import remains:

```text
CloudSyncData.apply()
  -> Configs.fromPartial(configs)
```

Because `uiShowReplayBadge` is not in the partial config, export does not include it and import does not overwrite it. The setting screen can continue reading and writing `Configs.uiShowReplayBadge` locally.

## Edge Cases

- Empty programme list: no wrap and no focus request.
- Single programme: no-op is acceptable for both Up and Down because wrapping to itself provides no value.
- Changed programme list: target indices are computed from the current list size and `lastIndex`.
- Missing focus requester: use existing safe `getOrElse(... FocusRequester.Default)` / `tryRequestFocus()` style to avoid crashes.
- Current playback not present in list: keep the existing fallback to the live programme or index `0`.
- Day boundary: do not move to the previous or next day.

## Error Handling

This feature should not introduce user-visible error states. Invalid list states should degrade to no-op focus behaviour. Cloud sync should not change error handling because no sync schema behaviour is added for the replay badge setting.

## Testing and Verification

The repository instructs agents not to compile locally, so verification is static:

1. Re-read all modified files.
2. Confirm first item + Up focuses the last item in the same `epgProgrammeList`.
3. Confirm last item + Down focuses the first item in the same `epgProgrammeList`.
4. Confirm middle items preserve existing navigation.
5. Confirm select-key behaviour in `EpgProgrammeItem` is unchanged.
6. Confirm no date/day selector code is modified for this behaviour.
7. Confirm `uiShowReplayBadge` is still absent from `Configs.Partial`, `Configs.toPartial()`, and `Configs.fromPartial()`.
8. Confirm imports, callback wiring, composable context usage, and coroutine usage are statically valid.
9. If Kotlin files are changed during implementation, run the repository's `static-check` skill after the edits.

## Non-Goals

- No cross-day navigation.
- No EPG parser changes.
- No programme sorting changes.
- No playback URL or replay playback changes.
- No reservation logic changes.
- No UI restyling.
- No new setting for wrap behaviour.
- No cloud sync schema expansion for `uiShowReplayBadge`.
