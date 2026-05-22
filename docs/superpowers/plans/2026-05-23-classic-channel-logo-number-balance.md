# Classic Channel Logo Number Balance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Improve the classic channel selector identity area so the channel number and logo look coordinated only when the standalone channel-number option is enabled.

**Architecture:** Make one surgical Jetpack Compose layout change inside `ClassicChannelItem`. Keep the existing `Configs.uiClassicShowChannelNo` branch as the behavior boundary and reuse `ChannelsChannelItemLogo` so the global logo setting and placeholder behavior stay unchanged.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3 theme tokens, Android TV remote-first UI.

---

## File Structure

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt:255-312`
  - Responsible for the classic channel row identity area and list item content.
  - Keep all behavior in this file; do not create a new component file for this one-use layout.
- Reference: `docs/superpowers/specs/2026-05-23-classic-channel-logo-number-balance-design.md`
  - Approved design constraints and validation expectations.

No new settings, data models, navigation routes, or resources are needed.

---

### Task 1: Replace the channel-number/logo layout

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt:255-312`

- [ ] **Step 1: Confirm the current failing layout**

Read `ClassicChannelItemList.kt:255-312`.

Expected current failure signal:

```kotlin
Text(
    channel.no,
    style = MaterialTheme.typography.titleMedium,
    color = MaterialTheme.colorScheme.onSurface,
)
ChannelsChannelItemLogo(
    modifier = Modifier.weight(1f).fillMaxHeight().aspectRatio(16 / 9f),
    channelProvider = { channel },
)
```

This fails the approved design because the `true` branch shows a plain channel-number text directly beside the logo without badge containment or a shared identity group.

- [ ] **Step 2: Replace the identity-area block**

In `ClassicChannelItem`, replace the block beginning with `val showChannelNo = Configs.uiClassicShowChannelNo` and ending at the matching closing brace of the `Box` that wraps the `CompositionLocalProvider` with this code:

```kotlin
        val showChannelNo = Configs.uiClassicShowChannelNo
        Box(modifier = Modifier.width(if (showChannelNo) 120.dp else 60.dp).fillMaxHeight()) {
            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleLarge) {
                if (showChannelNo) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.35f),
                                shape = MaterialTheme.shapes.large,
                            )
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .background(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                    shape = MaterialTheme.shapes.extraLarge,
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                channel.no,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        ChannelsChannelItemLogo(
                            modifier = Modifier.weight(1f).fillMaxHeight().aspectRatio(16 / 9f),
                            channelProvider = { channel },
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                                    shape = MaterialTheme.shapes.large
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    channel.name.take(1),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onTertiary,
                                )
                            }
                        }
                    }
                } else {
                    ChannelsChannelItemLogo(
                        modifier = Modifier.align(Alignment.Center),
                        channelProvider = { channel },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                                shape = MaterialTheme.shapes.large
                            )
                        ) {
                            Text(
                                channel.no,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.align(Alignment.Center).padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
```

- [ ] **Step 3: Check imports after the replacement**

Read the import list at the top of `ClassicChannelItemList.kt`.

Expected result:

```kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
```

No new imports should be required for this change, because the replacement only uses APIs already imported in the file.

- [ ] **Step 4: Static-check the modified branch behavior**

Read `ClassicChannelItemList.kt:259-312` after editing.

Expected result:

```kotlin
if (showChannelNo) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.large,
            )
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    shape = MaterialTheme.shapes.extraLarge,
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                channel.no,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        ChannelsChannelItemLogo(
            modifier = Modifier.weight(1f).fillMaxHeight().aspectRatio(16 / 9f),
            channelProvider = { channel },
        ) {
```

This confirms that the coordinated badge + logo group only exists in the `showChannelNo` branch.

- [ ] **Step 5: Commit if the user explicitly authorizes committing**

Only run these commands if the user has explicitly asked for a commit in the execution session:

```bash
git status --short
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt" "docs/superpowers/specs/2026-05-23-classic-channel-logo-number-balance-design.md" "docs/superpowers/plans/2026-05-23-classic-channel-logo-number-balance.md"
git commit -m "$(cat <<'EOF'
fix: balance classic channel logo and number layout

Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>
EOF
)"
```

Expected result: a new commit is created only when commit authorization is in scope.

---

### Task 2: Final static verification

**Files:**
- Verify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`

- [ ] **Step 1: Verify the option-off path is unchanged**

Read the `else` branch inside the identity-area `Box`.

Expected result:

```kotlin
                } else {
                    ChannelsChannelItemLogo(
                        modifier = Modifier.align(Alignment.Center),
                        channelProvider = { channel },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                color = MaterialTheme.colorScheme.tertiary.copy(0.5f),
                                shape = MaterialTheme.shapes.large
                            )
                        ) {
                            Text(
                                channel.no,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.align(Alignment.Center).padding(vertical = 10.dp),
                            )
                        }
                    }
                }
```

This preserves the user's constraint that the new coordinated number + logo treatment appears only when the standalone channel-number option is enabled.

- [ ] **Step 2: Verify Compose correctness by inspection**

Read the full modified `ClassicChannelItem` function.

Expected checks:

- `ChannelsChannelItemLogo` is still called from composable scope.
- Its placeholder lambda still returns composable UI.
- No callback or key-event code changed.
- `DenseListItem` focus and selection modifiers are unchanged.
- No new state is introduced.
- No import is unused due to the change.

- [ ] **Step 3: Respect repository verification limits**

Do not run a local compile or Gradle build. The repository instruction says to rely on static error checking for this project.

Expected verification statement:

```text
Static check complete: modified Kotlin file re-read; no missing imports, unresolved references, composable-context violations, callback wiring changes, or newly unused imports found. Local compile not run per CLAUDE.md.
```

---

## Self-Review

- Spec coverage: Task 1 implements the enabled-state badge + logo group; Task 2 verifies the disabled-state path remains unchanged and the global logo placeholder path still flows through `ChannelsChannelItemLogo`.
- Placeholder scan: no open-ended placeholders or deferred implementation steps remain.
- Type consistency: all referenced APIs already exist in `ClassicChannelItemList.kt`; the plan adds no new functions, parameters, or types.
