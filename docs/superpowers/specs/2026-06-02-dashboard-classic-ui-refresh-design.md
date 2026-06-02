# Dashboard and Classic Channel UI Refresh Design

## Scope

This change updates three areas:

1. Redesign `DashboardScreen` as a cinema-style glass card landing page.
2. Restore the classic channel picker's translucent/blurred panel feel from commit `dfe2e3f77f5dd1b4ec848eb725eb15c5cea1c1aa`.
3. Fix the settings top-left back button so pointer/touch clicks trigger the same action as TV select.

## Dashboard Design

`DashboardScreen` keeps its existing data providers and navigation callbacks. The visual layout changes to a TV landing page with:

- A top status strip containing the current IPTV source and rounded time chip.
- A large hero playback card for the most relevant channel.
- A right-side quick-entry module matrix for Live, Channels, Favorites, Settings, and related destinations.
- Lower content bands for favorites and history.

The style uses dark cinema background treatment, translucent surfaces, soft gradients, rounded cards, and the existing TV focus scale behavior. Existing low-performance-device simplifications remain: avoid expensive animation paths when `DevicePerformance.isLowPerformance` is true.

## Classic Channel Design

`ClassicChannelScreen` is changed surgically. It restores the earlier classic-panel feel without changing panel structure, dimensions, or navigation behavior:

- Use translucent panel colors close to the old `surfaceContainerHighest.copy(alpha = 0.85f)` look.
- Restore the high-performance `hazeEffect` path for the main channel list with `HazeMaterials.thin`.
- Keep a simple translucent background fallback for low-performance devices.
- Restore translucent source/EPG side tips.
- Make the top-right channel/time affordance more rounded, using a pill-like capsule shape.

The classic EPG bug is fixed in the same area. When focusing a different channel group, the parent `focusedChannel` must be reset to a valid channel from that group. `ClassicChannelItemList` also resolves its initial channel against the actual current channel list so stale parent state cannot leave the list without an initial focused item.

## Settings Back Button Fix

`AppScaffoldHeaderBtn` currently handles TV select through `handleKeyEvents`, but its Material button `onClick` is empty. Pointer/touch clicks therefore do nothing. The button should route `onClick` to the same action used by select, while still ignoring actions when `loading` is true.

This affects all top-bar header buttons that use `AppScaffoldHeaderBtn`, which is intended because the pointer/touch behavior should match TV select behavior everywhere.

## Verification

The project instructions say not to compile locally. Verification will be static:

- Re-read all modified Kotlin files.
- Check imports and unresolved references.
- Check `@Composable` context correctness.
- Check callback wiring from callers to callees.
- Check no unused imports or variables were introduced.

After the static check passes, create a git commit as required by `CLAUDE.md`.
