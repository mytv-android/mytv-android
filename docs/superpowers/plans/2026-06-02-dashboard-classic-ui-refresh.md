# Dashboard Classic UI Refresh Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Refresh the Dashboard as a cinema-style glass-card TV landing page, restore ClassicChannelScreen translucent/blurred styling, fix Classic EPG focus state, and make top-bar back clicks work.

**Architecture:** Keep existing providers, navigation callbacks, and screen ownership. Dashboard rendering changes stay in `tv/ui/screen/dashboard` components; Classic fixes stay in the old classic/channel screen files; the settings back click fix is a single scaffold button correction in `AppScreen.kt`.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, project `Surface`/`Button` wrappers, Haze (`dev.chrisbanes.haze`), existing `DynamicCinemaTokens`, static verification only per `CLAUDE.md`.

---

## File Structure

- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt`
  - Route pointer/touch click on `AppScaffoldHeaderBtn` to the same guarded callback as TV select.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt`
  - Restore translucent/haze panel treatment.
  - Reset `focusedChannel` when the focused group changes or encrypted group is confirmed.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`
  - Resolve stale `initialChannel` against the current `channelList` before focus/list initialization.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt`
  - Make the top-right channel/time affordance pill-shaped and translucent.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt`
  - Recompose Dashboard into top status strip, feature row, favorites band, and history band.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt`
  - Convert navigation modules from a single horizontal rail to a compact quick-entry grid suitable for the right side of the feature row.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt`
  - Allow module item sizing tuned for the compact grid.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt`
  - Add glass/gradient hero treatment while keeping the same callbacks.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt`
  - Turn the header into the top status strip.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt`
  - Replace the chip with a non-focusable rounded glass capsule.

No new Kotlin files are required.

---

### Task 1: Fix top-bar pointer/touch back clicks

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt:191-227`

- [ ] **Step 1: Inspect the current button implementation**

Read `AppScreen.kt` and confirm `AppScaffoldHeaderBtn` has this empty pointer click path:

```kotlin
Button(
    modifier = modifier.handleKeyEvents(onSelect = { if (!loading) onSelect() }),
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    contentColor = MaterialTheme.colorScheme.onSurface,
    focusedContainerColor = MaterialTheme.colorScheme.primary,
    focusedContentColor = MaterialTheme.colorScheme.onPrimary,
    onClick = {},
) {
```

- [ ] **Step 2: Replace the guarded callback block**

In `AppScaffoldHeaderBtn`, add a local function before `Button(...)` and route both key select and click through it:

```kotlin
fun selectIfReady() {
    if (!loading) onSelect()
}

Button(
    modifier = modifier.handleKeyEvents(onSelect = ::selectIfReady),
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    contentColor = MaterialTheme.colorScheme.onSurface,
    focusedContainerColor = MaterialTheme.colorScheme.primary,
    focusedContentColor = MaterialTheme.colorScheme.onPrimary,
    onClick = ::selectIfReady,
) {
```

- [ ] **Step 3: Static-check the file**

Re-read `AppScreen.kt` and verify:

```text
- `selectIfReady` is inside `AppScaffoldHeaderBtn`.
- Both `handleKeyEvents(onSelect = ::selectIfReady)` and `onClick = ::selectIfReady` compile as `() -> Unit` references.
- No new imports are needed.
- `loading` still prevents pointer/touch and TV select actions.
```

- [ ] **Step 4: Commit this fix**

Run:

```powershell
git status --short
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt"
git commit -m @'
fix: wire header button click action

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only `AppScreen.kt`.

---

### Task 2: Fix Classic EPG stale focused channel state

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt:198-205, 297-308, 437-447`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt:87-106, 163-205`

- [ ] **Step 1: Add channel-list resolution helpers in `ClassicChannelScreen`**

After the existing functions:

```kotlin
fun saveLastSelectedGroupName(name: String) {
    Configs.classicPanelLastSelectedGroupName = name
}
fun getLastSelectedGroupName(): String? = Configs.classicPanelLastSelectedGroupName
```

replace them with:

```kotlin
fun saveLastSelectedGroupName(name: String) {
    Configs.classicPanelLastSelectedGroupName = name
}
fun getLastSelectedGroupName(): String? = Configs.classicPanelLastSelectedGroupName
fun channelListForGroup(group: ChannelGroup): ChannelList =
    if (previewIptvSource == currentIptvSourceProvider() && group == ClassicPanelScreenFavoriteChannelGroup) {
        favoriteChannelListProvider()
    } else {
        group.channelList
    }
fun focusFirstAvailableChannel(group: ChannelGroup) {
    val channels = channelListForGroup(group)
    focusedChannel = channels.firstOrNull { it == currentChannelProvider() }
        ?: channels.firstOrNull()
        ?: Channel()
}
```

- [ ] **Step 2: Reset focused channel when a group receives focus**

Inside `onChannelGroupFocused`, replace the non-encrypted branch body:

```kotlin
focusedChannelGroup = group
if (previewIptvSource == currentIptvSourceProvider()) {
    onChannelFavoriteListVisibleChange(group == ClassicPanelScreenFavoriteChannelGroup)
}
```

with:

```kotlin
focusedChannelGroup = group
focusFirstAvailableChannel(group)
if (previewIptvSource == currentIptvSourceProvider()) {
    onChannelFavoriteListVisibleChange(group == ClassicPanelScreenFavoriteChannelGroup)
}
```

- [ ] **Step 3: Reset focused channel when an encrypted group is confirmed**

Inside `PasswordDialog(onConfirm = { ... })`, replace:

```kotlin
focusedChannelGroup = it
if (previewIptvSource == currentIptvSourceProvider()) {
    onChannelFavoriteListVisibleChange(it == ClassicPanelScreenFavoriteChannelGroup)
}
```

with:

```kotlin
focusedChannelGroup = it
focusFirstAvailableChannel(it)
if (previewIptvSource == currentIptvSourceProvider()) {
    onChannelFavoriteListVisibleChange(it == ClassicPanelScreenFavoriteChannelGroup)
}
```

- [ ] **Step 4: Resolve stale initial channels in `ClassicChannelItemList`**

In `ClassicChannelItemList`, replace:

```kotlin
val initialChannel = initialChannelProvider()
val epgSourceFollowIptv = Configs.epgSourceFollowIptv
val itemFocusRequesterList =
    remember(channelList) { List(channelList.size) { FocusRequester() } }

var focusedChannel by remember(channelList) {
    mutableStateOf(
        initialChannel
    )
}
```

with:

```kotlin
val initialChannel = initialChannelProvider()
val resolvedInitialChannel = remember(channelList, initialChannel) {
    if (channelList.contains(initialChannel)) {
        initialChannel
    } else {
        channelList.firstOrNull() ?: Channel()
    }
}
val epgSourceFollowIptv = Configs.epgSourceFollowIptv
val itemFocusRequesterList =
    remember(channelList) { List(channelList.size) { FocusRequester() } }

var focusedChannel by remember(channelList) {
    mutableStateOf(resolvedInitialChannel)
}
```

Then replace:

```kotlin
val listState = remember(channelGroup) {
    LazyListState(
        max(0, channelList.indexOf(initialChannel) - 2)
    )
}
```

with:

```kotlin
val listState = remember(channelGroup, resolvedInitialChannel) {
    LazyListState(
        max(0, channelList.indexOf(resolvedInitialChannel) - 2)
    )
}
```

- [ ] **Step 5: Use the resolved channel for item selection state**

In `itemsIndexed`, replace:

```kotlin
val initialFocused = channel == initialChannel
```

with:

```kotlin
val initialFocused = channel == resolvedInitialChannel
```

and replace:

```kotlin
isSelectedProvider = { channel == initialChannel },
```

with:

```kotlin
isSelectedProvider = { channel == resolvedInitialChannel },
```

- [ ] **Step 6: Static-check Classic EPG files**

Re-read both modified files and verify:

```text
- `channels` is a local value inside `focusFirstAvailableChannel`; it does not shadow `channelListForGroup`.
- Favorite group uses `favoriteChannelListProvider()` because the synthetic favorite group has no own channel list.
- Encrypted group confirmation and normal group focus both call `focusFirstAvailableChannel`.
- `resolvedInitialChannel` is used for local state, scroll position, initial focus, and selected state.
- Local `focusedChannel` state is remembered by `channelList`, not by `resolvedInitialChannel`, so parent focus updates do not constantly reset the current focused row.
- No new imports are needed because `Channel` and `ChannelList` are already imported in the relevant files.
```

- [ ] **Step 7: Commit this fix**

Run:

```powershell
git status --short
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt"
git commit -m @'
fix: sync classic channel epg focus

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only the Classic EPG state fix.

---

### Task 3: Restore Classic translucent and blur styling

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt:80-82, 115-118, 212-423`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt:109-144`

- [ ] **Step 1: Restore Haze imports in `ClassicChannelScreen`**

At the existing Haze import area, change:

```kotlin
import dev.chrisbanes.haze.HazeState
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
```

into:

```kotlin
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.materials.HazeMaterials
```

Remove `LocalDynamicCinemaTokens` if it is no longer used after the next steps.

- [ ] **Step 2: Restore panel background state in `ClassicChannelScreen`**

Near the top of `ClassicChannelScreen`, replace:

```kotlin
val dynamicCinema = LocalDynamicCinemaTokens.current
val panelBg = dynamicCinema.surfaces.overlay
val performanceMode = DevicePerformance.isLowPerformance
```

with:

```kotlin
val hazeState = hazeStateProvider()
val performanceMode = DevicePerformance.isLowPerformance
val panelBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f)
```

- [ ] **Step 3: Restore translucent side-tip backgrounds**

Replace both side-tip backgrounds:

```kotlin
.background(dynamicCinema.surfaces.content)
```

with:

```kotlin
.background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f))
```

This applies to the source tip and EPG tip modifiers.

- [ ] **Step 4: Restore the main channel list blur path**

In the `ClassicChannelItemList` modifier, replace:

```kotlin
modifier = Modifier
    .background(panelBg)
    .onSizeChanged { channelListWidth = it.width }
```

with:

```kotlin
modifier = Modifier
    .then(
        if (performanceMode) {
            Modifier.background(panelBg)
        } else {
            Modifier.hazeEffect(
                state = hazeState,
                style = HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                inputScale = if (android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) {
                    HazeInputScale.None
                } else {
                    HazeInputScale.Auto
                }
            }
        }
    )
    .onSizeChanged { channelListWidth = it.width }
```

- [ ] **Step 5: Keep the other Classic panels translucent**

Verify these modifiers still use `panelBg`:

```kotlin
ClassicIptvSourceItemList(
    modifier = Modifier
        .background(panelBg)
```

```kotlin
ClassicChannelGroupItemList(
    modifier = Modifier
        .background(panelBg)
```

```kotlin
ClassicEpgItemList(
    modifier = Modifier
        .background(panelBg)
```

```kotlin
LiveChannelsChannelInfo(
    modifier = Modifier
        .background(panelBg),
```

- [ ] **Step 6: Make the top-right channel/time affordance more pill-like**

In `ChannelScreen.kt`, add this import if absent:

```kotlin
import androidx.compose.foundation.shape.CircleShape
```

In `ChannelScreenTopRight`, replace the outer Row modifier:

```kotlin
modifier = Modifier.align(Alignment.TopEnd)
    .clip(MaterialTheme.shapes.extraLarge)
    .background(dynamicCinema.surfaces.content)
    .padding(4.dp),
```

with:

```kotlin
modifier = Modifier.align(Alignment.TopEnd)
    .clip(CircleShape)
    .background(dynamicCinema.surfaces.content.copy(alpha = 0.82f))
    .padding(5.dp),
```

Replace the inner DateTime `Box` modifier:

```kotlin
modifier = Modifier
    .clip(MaterialTheme.shapes.extraLarge)
    .background(dynamicCinema.surfaces.contentHigh)
    .padding(horizontal = 16.dp, vertical = 8.dp)
```

with:

```kotlin
modifier = Modifier
    .clip(CircleShape)
    .background(dynamicCinema.surfaces.contentHigh.copy(alpha = 0.88f))
    .padding(horizontal = 18.dp, vertical = 8.dp)
```

- [ ] **Step 7: Static-check Classic visual files**

Re-read both modified files and verify:

```text
- `LocalDynamicCinemaTokens` is removed from `ClassicChannelScreen.kt` imports if unused.
- `HazeInputScale`, `hazeEffect`, and `HazeMaterials` are imported and used.
- `hazeStateProvider()` is called exactly once into `val hazeState` inside `ClassicChannelScreen`.
- Low-performance devices still use `Modifier.background(panelBg)` for the channel list.
- `CircleShape` is imported in `ChannelScreen.kt` and used by `ChannelScreenTopRight`.
```

- [ ] **Step 8: Commit this visual restore**

Run:

```powershell
git status --short
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt"
git commit -m @'
fix: restore classic channel glass panels

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing Classic visual restoration only.

---

### Task 4: Convert Dashboard modules to a compact quick-entry grid

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt:35-142`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt:1-160`

- [ ] **Step 1: Add module size parameters in `DashboardModuleItem`**

In `DashboardModuleItem`, extend the parameter list from:

```kotlin
isPrimary: Boolean = true,
onSelected: () -> Unit = {},
```

to:

```kotlin
isPrimary: Boolean = true,
compact: Boolean = false,
onSelected: () -> Unit = {},
```

Replace size calculations:

```kotlin
val itemSize = if (isPrimary) 1.5f.gridColumns() else 1.1f.gridColumns()
val iconSize = if (isPrimary) 45.dp else 32.dp
```

with:

```kotlin
val itemSize = when {
    compact -> 0.95f.gridColumns()
    isPrimary -> 1.5f.gridColumns()
    else -> 1.1f.gridColumns()
}
val iconSize = when {
    compact -> 30.dp
    isPrimary -> 45.dp
    else -> 32.dp
}
```

Replace the title style expression:

```kotlin
style = if (isPrimary) {
```

with:

```kotlin
style = if (isPrimary && !compact) {
```

- [ ] **Step 2: Replace `DashboardModuleList` with a grid implementation**

In `DashboardModuleList.kt`, replace the file body after imports with this implementation while keeping the package declaration:

```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Outlined

@Composable
fun DashboardModuleList(
    modifier: Modifier = Modifier,
    toLiveScreen: () -> Unit = {},
    toChannelsScreen: () -> Unit = {},
    toFavoritesScreen: () -> Unit = {},
    toSearchScreen: () -> Unit = {},
    toEPGScreen: () -> Unit = {},
    toMultiViewScreen: () -> Unit = {},
    toPushScreen: () -> Unit = {},
    toSettingsScreen: () -> Unit = {},
    toAboutScreen: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val modules = dashboardModules(
        favoriteEnable = Configs.iptvChannelFavoriteEnable,
        toLiveScreen = toLiveScreen,
        toChannelsScreen = toChannelsScreen,
        toFavoritesScreen = toFavoritesScreen,
        toSearchScreen = toSearchScreen,
        toEPGScreen = toEPGScreen,
        toMultiViewScreen = toMultiViewScreen,
        toPushScreen = toPushScreen,
        toSettingsScreen = toSettingsScreen,
        toAboutScreen = toAboutScreen,
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(dynamicCinema.spacing.compact),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_list_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = childPadding.start),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = childPadding.start),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            modules.chunked(3).forEachIndexed { rowIndex, rowModules ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowModules.forEachIndexed { columnIndex, module ->
                        val index = rowIndex * 3 + columnIndex
                        DashboardModuleItem(
                            modifier = Modifier.then(if (index == 0) Modifier.focusOnLaunched() else Modifier),
                            imageVector = module.imageVector,
                            title = stringResource(module.title),
                            tag = module.tag,
                            isPrimary = module.isPrimary,
                            compact = true,
                            onSelected = module.onSelected,
                        )
                    }
                }
            }
        }
    }
}

@Immutable
private data class DashboardModuleSpec(
    val imageVector: ImageVector,
    val title: Int,
    val tag: String? = null,
    val isPrimary: Boolean,
    val onSelected: () -> Unit,
)

@Composable
private fun dashboardModules(
    favoriteEnable: Boolean,
    toLiveScreen: () -> Unit,
    toChannelsScreen: () -> Unit,
    toFavoritesScreen: () -> Unit,
    toSearchScreen: () -> Unit,
    toEPGScreen: () -> Unit,
    toMultiViewScreen: () -> Unit,
    toPushScreen: () -> Unit,
    toSettingsScreen: () -> Unit,
    toAboutScreen: () -> Unit,
): List<DashboardModuleSpec> = buildList {
    add(DashboardModuleSpec(Outlined.LiveTv, R.string.ui_dashboard_module_live, isPrimary = true, onSelected = toLiveScreen))
    add(DashboardModuleSpec(Outlined.GridView, R.string.ui_dashboard_module_all_channels, isPrimary = true, onSelected = toChannelsScreen))
    if (favoriteEnable) {
        add(DashboardModuleSpec(Outlined.Favorite, R.string.ui_dashboard_module_favorites, isPrimary = true, onSelected = toFavoritesScreen))
    }
    add(DashboardModuleSpec(Outlined.TvGuide, R.string.ui_dashboard_module_epg_guide, tag = "BETA", isPrimary = true, onSelected = toEPGScreen))
    add(DashboardModuleSpec(Outlined.Search, R.string.ui_dashboard_module_search, isPrimary = true, onSelected = toSearchScreen))
    add(DashboardModuleSpec(Outlined.Settings, R.string.ui_dashboard_module_settings, isPrimary = false, onSelected = toSettingsScreen))
    add(DashboardModuleSpec(Outlined.Cards, R.string.ui_dashboard_module_multi_view, isPrimary = false, onSelected = toMultiViewScreen))
    add(DashboardModuleSpec(Outlined.CloudUpload, R.string.ui_dashboard_module_push, isPrimary = false, onSelected = toPushScreen))
    add(DashboardModuleSpec(Outlined.Info, R.string.ui_dashboard_module_about, isPrimary = false, onSelected = toAboutScreen))
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardModuleListPreview() {
    MyTvTheme {
        AppScreen {
            DashboardModuleList(
                modifier = Modifier.padding(vertical = 20.dp),
            )
        }
    }
}
```

- [ ] **Step 3: Remove invalid imports after replacement**

After replacing the file, verify these imports are absent because the grid implementation does not use them:

```kotlin
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.focus.focusRequester
import top.yogiczy.mytv.tv.ui.material.LazyRow
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
```

If any of those remain unused, delete them.

- [ ] **Step 4: Static-check module files**

Re-read both module files and verify:

```text
- `DashboardModuleItem` has `compact: Boolean = false` and uses it in size/style decisions.
- `DashboardModuleList` imports `ImageVector`, `Immutable`, `Row`, `LocalDynamicCinemaTokens`, and `Outlined`.
- `dashboardModules` returns strings as resource IDs and the composable caller resolves them with `stringResource(module.title)`.
- No `focusRequester` import remains.
- No `handleKeyEvents` import remains.
- No `LazyRow` import remains.
```

- [ ] **Step 5: Commit module grid changes**

Run:

```powershell
git status --short
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt"
git commit -m @'
feat: add dashboard quick entry grid

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only dashboard module changes.

---

### Task 5: Redesign Dashboard screen composition and glass surfaces

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt:1-176`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt:1-82`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt:1-46`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt:1-45`

- [ ] **Step 1: Update Dashboard imports**

In `DashboardScreen.kt`, add these imports if absent:

```kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Brush
```

Remove unused imports after the body changes:

```kotlin
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardImmersiveFavoriteList
```

Add this import:

```kotlin
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardFavoriteList
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardHeader
```

- [ ] **Step 2: Replace Dashboard body layout**

In `DashboardScreen`, delete the unused `lazyListState` and `isModuleListVisible` block:

```kotlin
val lazyListState = rememberLazyListState()
val isModuleListVisible by remember {
    derivedStateOf {
        val layoutInfo = lazyListState.layoutInfo
        layoutInfo.visibleItemsInfo.any {
            it.index == 2 && (it.offset + it.size / 2) <= layoutInfo.viewportEndOffset
        }
    }
}
```

Replace the `AppScreen { LazyColumn(...) { ... } }` content with:

```kotlin
AppScreen(
    modifier = modifier,
    onBackPressed = onBackPressed,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    0.45f to MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.48f),
                    1f to MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                )
            ),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = childPadding.bottom),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item(key = "header") {
                DashboardHeader(
                    modifier = Modifier.padding(
                        start = childPadding.start,
                        top = 20.dp,
                        end = childPadding.end,
                    ),
                    currentIptvSourceProvider = currentIptvSourceProvider,
                    toSettingsIptvSourceScreen = toSettingsIptvSourceScreen,
                    onReload = onReload,
                )
            }

            item(key = "feature") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = childPadding.start, end = childPadding.end),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    DashboardHero(
                        modifier = Modifier.weight(1.35f),
                        channel = heroChannel,
                        currentProgramme = heroRecent,
                        onPlay = onChannelSelected,
                        onFavoriteToggle = onChannelFavoriteToggle,
                    )
                    DashboardModuleList(
                        modifier = Modifier
                            .weight(1f)
                            .focusOnLaunched(),
                        toLiveScreen = toLiveScreen,
                        toChannelsScreen = toChannelsScreen,
                        toFavoritesScreen = toFavoritesScreen,
                        toSearchScreen = toSearchScreen,
                        toEPGScreen = toEPGScreen,
                        toMultiViewScreen = toMultiViewScreen,
                        toPushScreen = toPushScreen,
                        toSettingsScreen = toSettingsScreen,
                        toAboutScreen = toAboutScreen,
                    )
                }
            }

            item(key = "favorites") {
                DashboardFavoriteList(
                    modifier = Modifier.padding(start = childPadding.start, end = childPadding.end),
                    channelFavoriteListProvider = channelFavoriteListProvider,
                    onChannelSelected = onChannelSelected,
                    onChannelUnFavorite = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                )
            }

            if (historyEnable) {
                item(key = "history") {
                    DashboardHistoryList(
                        channelHistoryListProvider = channelHistoryListProvider,
                        onChannelSelected = onChannelSelected,
                        epgListProvider = epgListProvider,
                    )
                }
            }

            item(key = "bottom-spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
```

- [ ] **Step 3: Update `DashboardHero` glass styling**

In `DashboardHero.kt`, add imports:

```kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
```

Inside the `Surface` content, replace:

```kotlin
Column(modifier = Modifier.padding(28.dp)) {
```

with:

```kotlin
Box(
    modifier = Modifier
        .fillMaxSize()
        .background(
            Brush.linearGradient(
                0f to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                0.6f to Color.Transparent,
                1f to MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.22f),
            )
        )
) {
    Column(modifier = Modifier.padding(30.dp)) {
```

Add one closing brace before the `Surface` closing brace so the structure is:

```kotlin
        }
    }
}
```

- [ ] **Step 4: Update `DashboardHeader` status strip spacing**

In `DashboardHeader.kt`, replace the `Row` modifier:

```kotlin
modifier = modifier
    .fillMaxWidth()
    .padding(horizontal = 16.dp),
```

with:

```kotlin
modifier = modifier.fillMaxWidth(),
```

Replace:

```kotlin
DashboardTime(modifier = Modifier.height(48.dp))
```

with:

```kotlin
DashboardTime(modifier = Modifier.height(44.dp))
```

- [ ] **Step 5: Replace `DashboardTime` with a glass capsule**

In `DashboardTime.kt`, replace imports:

```kotlin
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SuggestionChip
```

with:

```kotlin
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
```

Replace the `SuggestionChip(...)` block with:

```kotlin
val dynamicCinema = LocalDynamicCinemaTokens.current

Surface(
    modifier = modifier,
    isFocusable = false,
    color = dynamicCinema.surfaces.content.copy(alpha = 0.72f),
    contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
    shape = CircleShape,
) {
    Box(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = formatted,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
            )
        )
    }
}
```

- [ ] **Step 6: Static-check Dashboard files**

Re-read the four modified Dashboard files and verify:

```text
- `DashboardScreen.kt` no longer imports or uses `rememberLazyListState`, `derivedStateOf`, or `DashboardImmersiveFavoriteList`.
- `DashboardScreen.kt` imports and uses `DashboardFavoriteList` and `DashboardHeader`.
- The feature row contains `DashboardHero` and `DashboardModuleList` with weights.
- `DashboardHero.kt` has balanced braces around the new gradient `Box` and `Column`.
- `DashboardTime.kt` no longer imports `SuggestionChip` or `focusable`.
- `DashboardTime.kt` uses the project `Surface` with `isFocusable = false`.
```

- [ ] **Step 7: Commit Dashboard redesign**

Run:

```powershell
git status --short
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt"
git commit -m @'
feat: refresh dashboard glass layout

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

Expected: a new commit containing only Dashboard layout/surface changes.

---

### Task 6: Final static self-check

**Files:**
- Read/check all modified Kotlin files from Tasks 1-5.

- [ ] **Step 1: Verify no unexpected working tree changes**

Run:

```powershell
git status --short
```

Expected after task commits:

```text
```

Empty output means all task changes are committed.

- [ ] **Step 2: Review changed files across the branch**

Run:

```powershell
git log --oneline -6
git diff HEAD~5..HEAD --stat
```

Expected: recent commits include the five implementation commits after the spec commit; diff stat only includes the files listed in this plan.

- [ ] **Step 3: Static-read modified files**

Read these files and verify imports, callbacks, and composable scopes:

```text
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt
```

Expected:

```text
- No unused imports introduced by the plan.
- No unresolved references to removed imports.
- No composable function is called from a non-composable callback.
- All Dashboard navigation callbacks still flow from `DashboardScreen` into `DashboardModuleList`.
- Classic EPG reads the focused channel that is reset on group focus.
- Pointer/touch and TV select share the same header button action.
```

- [ ] **Step 4: Do not compile locally**

Do not run Gradle build, Android compilation, or test commands because `CLAUDE.md` explicitly says not to compile locally.

---

## Self-Review

Spec coverage:

- Dashboard cinema glass-card landing page: Task 4 and Task 5.
- Existing data providers/navigation unchanged: Task 5 keeps existing `DashboardScreen` parameters and callback wiring.
- Classic translucent/blurred panel restoration: Task 3.
- Classic EPG stale focused channel fix: Task 2.
- Settings top-left back click fix: Task 1.
- Static verification/no local compile: Task 6.

Placeholder scan:

- No `TBD`, `TODO`, `implement later`, or unspecified test steps remain.

Type consistency:

- `DashboardModuleSpec.title` is an `Int` string resource ID and is resolved with `stringResource(module.title)` in composition.
- `DashboardModuleItem.compact` defaults to `false`, preserving existing preview callers.
- `focusFirstAvailableChannel` uses existing `Channel`, `ChannelGroup`, and `ChannelList` types already imported in `ClassicChannelScreen.kt`.
