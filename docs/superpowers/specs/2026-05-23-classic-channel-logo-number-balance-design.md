# Classic channel selector logo and number balance

## Goal

Improve the classic channel selector when the standalone channel-number option is enabled, so the channel number and logo read as one channel identity group instead of two mismatched elements.

## Scope

Only change the left identity area inside `ClassicChannelItem`, where `Configs.uiClassicShowChannelNo` currently places `channel.no` beside `ChannelsChannelItemLogo`.

Do not change channel selection, focus handling, favorite toggling, EPG progress, list behavior, or settings behavior.

## Behavior

- When `Configs.uiClassicShowChannelNo` is `true`, show the channel number as a compact rounded badge next to the channel logo inside a shared fixed-width identity area.
- When `Configs.uiClassicShowChannelNo` is `false`, keep the existing behavior: the left identity area shows the logo when enabled, or the existing placeholder content when logos are disabled/unavailable.
- The global logo setting `Configs.uiShowChannelLogo` must continue to control whether `ChannelsChannelItemLogo` loads an image or shows its placeholder.

## Visual design

- Use a calm shared container width so the identity group aligns consistently across rows.
- Make the channel number visually lighter than the channel title by using badge containment instead of large plain text.
- Keep the logo in a 16:9 shape and vertically centered with the badge.
- Use Material theme colors and shapes already available in the component.
- Keep the channel title and current programme text as the strongest textual hierarchy in the row.

## Validation

- Static review the modified Kotlin file for missing imports, unresolved references, composable-context errors, and unused imports.
- Verify both states by reading the code path: `uiClassicShowChannelNo = true` uses the new badge + logo group, and `false` preserves the existing logo/placeholder path.
- Do not run a local compile, per repository instruction.
