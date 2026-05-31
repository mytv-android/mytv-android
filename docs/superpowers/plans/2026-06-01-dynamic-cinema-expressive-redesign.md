# Dynamic Cinema Expressive Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement the approved Dynamic Cinema Expressive Material 3 redesign across the main Android TV UI and legacy player UI while preserving D-pad clarity, existing functionality, and low-performance stability.

**Architecture:** Build the redesign from the shared design system outward: first define dynamic-color, surface, focus, shape, typography, spacing, and motion tokens; then apply them to the custom TV material component layer; then use Dashboard as the reference hero implementation; finally migrate main screens and legacy player overlays in reviewable commits. The custom `tv/ui/material/` layer remains the compatibility boundary, and Dashboard is the only Transformative hero surface.

**Tech Stack:** Kotlin, Jetpack Compose, Compose Material 3 Expressive, custom TV material components, Navigation Compose, Coil, existing `DevicePerformance` and `Configs` utilities.

---

## Source Design

Use `docs/superpowers/specs/2026-06-01-dynamic-cinema-expressive-redesign-design.md` as the acceptance source for every task.

Confirmed decisions:

- Scope covers both `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/` and `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/`.
- The route is Dynamic Cinema Expressive.
- Dashboard is the only Transformative hero moment.
- Material 3 dynamic color leads the color system.
- Motion is tiered by device performance.
- No local Gradle compile/build/test commands are allowed by `CLAUDE.md`; verification is static reread and diff review.
- Commit after each task's static self-check passes.

## File Structure and Responsibilities

### Theme foundations

- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/DynamicCinemaTokens.kt` — shared dynamic-color, surface, focus, shape, spacing, and motion tokens.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Theme.kt` — provide tokens from `MyTvTheme`, preserve dynamic color branches, and ensure typography/shapes are consistent across `MaterialExpressiveTheme` and `DynamicMaterialExpressiveTheme`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Type.kt` — add TV-readable emphasis through HarmonyOS Sans weights without changing the type scale structure.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Color.kt` and `PureColor.kt` only when a color branch needs a valid Material role adjustment.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Padding.kt` only if named spacing helpers are added.

### Custom TV material compatibility boundary

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Surface.kt` — focus, tonal lift, shape, border, scale, and motion-tier primitives while preserving all overloads.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Button.kt`, `SegmentButton.kt`, `Switch.kt`, `Slider.kt`, `Tag.kt`, `ProgressBar.kt`, `CircularProgressIndicator.kt` — action/input surfaces.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Card.kt`, `ListItem.kt`, `Drawer.kt`, `Popup.kt`, `Snackbar.kt`, `SnackbarUIState.kt`, `Visibility.kt`, `LazyRow.kt`, `LazyColumn.kt`, `LazyList.kt`, `TvLazy.kt`, `Text.kt` — containers, overlays, lists, and focus travel.

### App shell and Dashboard

- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt` — app-level surface/scrim posture.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt` — only shell integration; preserve routes, callbacks, remote keys, voice navigation, reload/update logic, and `EnterTransition.None` / `ExitTransition.None`.
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt` and `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/*.kt` — Dashboard hero, modules, favorites shelf, and history shelf.
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt` — Dashboard-only hero surface if keeping it separate avoids bloating `DashboardScreen.kt`.

### Main screens

- Modify EPG: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt`, `components/EpgGuideCombinedGrid.kt`, `components/EpgGuideProgramDetail.kt`.
- Modify Channels: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/ChannelsScreen.kt`, `components/ChannelsChannelGrid.kt`, `ChannelsChannelItem.kt`, `ChannelsChannelGroupList.kt`, `ChannelsChannelGroupItem.kt`.
- Modify Favorites/Search: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/favorites/FavoritesScreen.kt`, `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/SearchScreen.kt`, `components/SearchResult.kt`, `components/SearchKeyboard.kt`.
- Modify Settings shared UI: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`, `SettingsCategoriesScreen.kt`, `components/SettingsCategoryScreen.kt`, `components/SettingsListItem.kt`.
- Modify MultiView: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/MultiViewScreen.kt`, `components/MultiViewItem.kt`, `MultiViewItemMove.kt`, `MultiViewItemActions.kt`, `MultiViewLayout.kt`.
- Modify supporting screens: `push/PushScreen.kt`, `about/AboutScreen.kt`, `update/UpdateScreen.kt`, `agreement/AgreementScreen.kt`, `loading/LoadingScreen.kt`, `crash/CrashHandlerScreen.kt`, `monitor/MonitorPopup.kt`.

### Legacy player

- Modify high-frequency player shell/control files: `screen/player/PlayerScreen.kt`, `screensold/main/components/MainContent.kt`, `MainContentState.kt`, `PlaybackEndedOptionScreen.kt`, `screensold/videoplayer/VideoPlayerScreen.kt`, `VideoPlayerState.kt`, `screensold/videoplayer/components/VideoPlayerError.kt`, `VideoPlayerMetadata.kt`, `VideoPlayerComponentNotReady.kt`, `screensold/videoplayercontroller/VideoPlayerControllerScreen.kt`, `VideoPlayerControllerBtn.kt`, `VideoPlayerControllerPositionCtrl.kt`, `VideoPlayerControllerStateCtrl.kt`.
- Modify channel panels: `screensold/channel/*.kt`, `screensold/channel/components/*.kt`, `screensold/classicchannel/*.kt`, `screensold/classicchannel/components/*.kt`, and `screen/live/channels/components/LiveChannelsChannelInfo.kt`.
- Modify contextual panels: `screensold/channelline/*.kt`, `screensold/channelline/components/*.kt`, `screensold/epg/*.kt`, `screensold/epg/components/*.kt`, `screensold/quickop/*.kt`, `screensold/quickop/components/*.kt`, `screensold/datetime/*.kt`, `screensold/datetime/components/*.kt`.
- Modify low-frequency player settings: `screensold/audiotracks/AudioTracksScreen.kt`, `subtitletracks/SubtitleTracksScreen.kt`, `videotracks/VideoTracksScreen.kt`, `videoplayerdiaplaymode/VideoPlayerDisplayModeScreen.kt`, `videoplayercore/VideoPlayerCoreScreen.kt`, `iptvsource/IptvSourceScreen.kt`, `screensold/components/SelectDialog.kt`, `ScreenAutoClose.kt`.

## Global Static Check Rules

Use these after every task that edits Kotlin files:

- [ ] Reread every modified Kotlin file.
- [ ] Verify balanced braces, valid imports, no introduced unused imports, no unresolved references visible from edited context.
- [ ] Verify no composable function is called from `handleKeyEvents`, `onKeyEvent`, coroutine callbacks, or other non-composable lambdas.
- [ ] Verify `DevicePerformance.isLowPerformance` branches keep focus and state visible without animation.
- [ ] Verify critical actions keep text labels or an equivalent visible label.
- [ ] Run `git diff --check -- <modified files>` and expect no output.
- [ ] Run `git status --short` and stage only files changed by the task.

---

### Task 1: Shared Dynamic Cinema Theme Foundations

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/DynamicCinemaTokens.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Theme.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Type.kt`

- [ ] **Step 1: Create shared token file**

Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/DynamicCinemaTokens.kt` with these public token types and builders:

```kotlin
package top.yogiczy.mytv.tv.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class DynamicCinemaTokens(
    val surfaces: DynamicCinemaSurfaces = DynamicCinemaSurfaces(),
    val focus: DynamicCinemaFocus = DynamicCinemaFocus(),
    val shapes: DynamicCinemaShapes = DynamicCinemaShapes(),
    val spacing: DynamicCinemaSpacing = DynamicCinemaSpacing(),
    val motion: DynamicCinemaMotion = DynamicCinemaMotion(),
)

@Immutable
data class DynamicCinemaSurfaces(
    val background: Color = Color.Unspecified,
    val content: Color = Color.Unspecified,
    val contentHigh: Color = Color.Unspecified,
    val overlay: Color = Color.Unspecified,
    val overlayContent: Color = Color.Unspecified,
    val hero: Color = Color.Unspecified,
    val heroContent: Color = Color.Unspecified,
)

@Immutable
data class DynamicCinemaFocus(
    val container: Color = Color.Unspecified,
    val content: Color = Color.Unspecified,
    val border: Color = Color.Unspecified,
    val ringWidth: Dp = 2.dp,
    val scale: Float = 1.04f,
    val pressedScale: Float = 0.98f,
) {
    val borderStroke: BorderStroke
        get() = BorderStroke(ringWidth, border)
}

@Immutable
data class DynamicCinemaShapes(
    val hero: Shape = RoundedCornerShape(36.dp),
    val heroFocused: Shape = RoundedCornerShape(44.dp),
    val content: Shape = RoundedCornerShape(28.dp),
    val contentFocused: Shape = RoundedCornerShape(32.dp),
    val utility: Shape = RoundedCornerShape(18.dp),
    val utilityFocused: Shape = RoundedCornerShape(24.dp),
)

@Immutable
data class DynamicCinemaSpacing(
    val screenHorizontal: Dp = SAFE_AREA_HORIZONTAL_PADDING.dp,
    val screenVertical: Dp = SAFE_AREA_VERTICAL_PADDING.dp,
    val grid: Dp = LAYOUT_GRID_SPACING.dp,
    val section: Dp = 24.dp,
    val card: Dp = 16.dp,
    val compact: Dp = 8.dp,
)

@Immutable
data class DynamicCinemaMotion(
    val focusDurationMillis: Int = 200,
    val panelDurationMillis: Int = 150,
    val heroDurationMillis: Int = 360,
    val enableScale: Boolean = true,
    val enableShapeMorph: Boolean = true,
)

val LocalDynamicCinemaTokens = staticCompositionLocalOf { DynamicCinemaTokens() }

fun dynamicCinemaTokens(
    colorScheme: ColorScheme,
    lowPerformance: Boolean,
): DynamicCinemaTokens {
    val motion = if (lowPerformance) {
        DynamicCinemaMotion(
            focusDurationMillis = 0,
            panelDurationMillis = 0,
            heroDurationMillis = 0,
            enableScale = false,
            enableShapeMorph = false,
        )
    } else {
        DynamicCinemaMotion()
    }

    val shapes = if (lowPerformance) {
        DynamicCinemaShapes(
            hero = RoundedCornerShape(8.dp),
            heroFocused = RoundedCornerShape(8.dp),
            content = RoundedCornerShape(6.dp),
            contentFocused = RoundedCornerShape(6.dp),
            utility = RoundedCornerShape(4.dp),
            utilityFocused = RoundedCornerShape(4.dp),
        )
    } else {
        DynamicCinemaShapes()
    }

    return DynamicCinemaTokens(
        surfaces = DynamicCinemaSurfaces(
            background = colorScheme.surfaceDim,
            content = colorScheme.surfaceContainer,
            contentHigh = colorScheme.surfaceContainerHigh,
            overlay = colorScheme.surfaceContainerHighest,
            overlayContent = colorScheme.onSurface,
            hero = colorScheme.primaryContainer,
            heroContent = colorScheme.onPrimaryContainer,
        ),
        focus = DynamicCinemaFocus(
            container = colorScheme.primaryContainer,
            content = colorScheme.onPrimaryContainer,
            border = colorScheme.primary,
            scale = if (lowPerformance) 1f else 1.04f,
            pressedScale = if (lowPerformance) 1f else 0.98f,
        ),
        shapes = shapes,
        spacing = DynamicCinemaSpacing(),
        motion = motion,
    )
}
```

- [ ] **Step 2: Provide tokens from `MyTvTheme`**

In `Theme.kt`, after `colorScheme` is computed and before app content is invoked, provide `LocalDynamicCinemaTokens` in both theme branches.

Implementation shape:

```kotlin
val dynamicCinemaTokens = remember(colorScheme, performanceMode) {
    dynamicCinemaTokens(colorScheme, performanceMode)
}

CompositionLocalProvider(
    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    LocalDynamicCinemaTokens provides dynamicCinemaTokens,
) {
    content()
}
```

Apply the same provider shape inside the `DynamicMaterialExpressiveTheme` branch, using `MaterialTheme.colorScheme` after the dynamic expressive theme is active:

```kotlin
val providedTokens = dynamicCinemaTokens(MaterialTheme.colorScheme, performanceMode)
CompositionLocalProvider(
    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    LocalDynamicCinemaTokens provides providedTokens,
) {
    content()
}
```

Also pass the custom typography into `DynamicMaterialExpressiveTheme` if that API accepts `typography = Typography`; if the API in this repo does not accept typography, wrap its content in a nested `MaterialExpressiveTheme` only if doing so keeps the dynamic color scheme intact. Do not leave the custom seed-color branch silently on default Roboto typography.

- [ ] **Step 3: Add emphasized TV weights in `Type.kt`**

Keep HarmonyOS Sans and the existing type scale, but change selected weights:

```kotlin
// displayLarge/displayMedium/headlineLarge/titleLarge: FontWeight.Bold
// titleMedium/titleSmall/labelLarge: FontWeight.Medium
// body styles: FontWeight.Normal
```

Do not change font sizes in this task.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/DynamicCinemaTokens.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Theme.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Type.kt"
```

Expected: no output.

Reread all three files and verify:

- `LocalDynamicCinemaTokens` is provided in every branch that calls `content()`.
- Dynamic color still leads for supported devices.
- Pure color mode still works through existing branches.
- Low-performance mode still has static shape and motion tokens.
- No local compile command was run.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/DynamicCinemaTokens.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Theme.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Type.kt"
git commit -m @'
feat: define dynamic cinema theme foundations

Add shared Material 3 Expressive TV design tokens so the redesign can use dynamic color, coherent focus, shape, spacing, and motion tiers from one source.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 2: Surface Focus and Motion Primitives

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Surface.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Visibility.kt`

- [ ] **Step 1: Use dynamic cinema tokens in `Surface.kt`**

Import tokens:

```kotlin
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
```

Inside each `Surface` overload, read tokens in composable scope:

```kotlin
val dynamicCinema = LocalDynamicCinemaTokens.current
val focusDuration = dynamicCinema.motion.focusDurationMillis
```

Replace hardcoded `tween(200)` focus transitions with:

```kotlin
tween(focusDuration)
```

For focusable overloads, change default focus values to token-backed values without removing existing parameters:

```kotlin
focusedColor: Color = LocalDynamicCinemaTokens.current.focus.container,
focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
focusedBorder: BorderStroke? = LocalDynamicCinemaTokens.current.focus.borderStroke,
focusedScale: Float = LocalDynamicCinemaTokens.current.focus.scale,
pressedScale: Float = LocalDynamicCinemaTokens.current.focus.pressedScale,
```

If Kotlin default-parameter evaluation makes `LocalDynamicCinemaTokens.current` invalid in this position for any overload, keep the existing public defaults and compute internal fallback values before animation:

```kotlin
val effectiveFocusedColor = if (focusedColor == color) dynamicCinema.focus.container else focusedColor
val effectiveFocusedContentColor = if (focusedContentColor == contentColorFor(focusedColor)) dynamicCinema.focus.content else focusedContentColor
val effectiveFocusedBorder = focusedBorder ?: dynamicCinema.focus.borderStroke
```

Use effective values in animation targets. Preserve every existing public overload and parameter name.

- [ ] **Step 2: Keep low-performance focus visible**

In every low-performance branch, verify static state still changes color/border even when scale and shape morph are disabled:

```kotlin
val animatedScale by if (lowPerf || !dynamicCinema.motion.enableScale) derivedStateOf {
    1f
} else transition.animateFloat(transitionSpec = { tween(focusDuration) }, label = "scale") {
    when (it) { 2 -> pressedScale; 1 -> focusedScale; else -> 1f }
}
```

Focus must still have tonal lift and border when `animatedScale` is `1f`.

- [ ] **Step 3: Align `Visibility.kt` durations**

In `Visibility.kt`, read `LocalDynamicCinemaTokens.current.motion.panelDurationMillis` in composable scope and use it for panel fade/slide transitions instead of hardcoded durations. Preserve its existing low-performance/API guard behavior.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Surface.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Visibility.kt"
```

Expected: no output.

Reread both files and verify:

- All three `Surface` overloads remain source-compatible.
- No composable token read happens inside a non-composable callback.
- `DevicePerformance.isLowPerformance` still avoids animation.
- Focus remains visible without scale or motion.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Surface.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Visibility.kt"
git commit -m @'
feat: align tv surface focus motion with dynamic cinema

Move shared focus timing and static low-performance focus affordances into the TV surface layer without changing existing call sites.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 3: Action and Input Material Components

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Button.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/SegmentButton.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Switch.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Slider.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Tag.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ProgressBar.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/CircularProgressIndicator.kt`

- [ ] **Step 1: Apply token imports**

In each file that chooses colors/shapes directly, import:

```kotlin
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
```

Use token roles for default focused/selected/container states:

```kotlin
val dynamicCinema = LocalDynamicCinemaTokens.current
val containerColor = dynamicCinema.surfaces.content
val focusedColor = dynamicCinema.focus.container
val focusedContentColor = dynamicCinema.focus.content
```

- [ ] **Step 2: Update action components**

In `Button.kt` and `SegmentButton.kt`:

- Keep existing haptic/audio feedback.
- Keep public function names and default parameters source-compatible.
- Use `dynamicCinema.shapes.utility` for routine buttons.
- Use `dynamicCinema.shapes.utilityFocused` or existing `ButtonShapes` pressed shape for focused/pressed states.
- Use `dynamicCinema.focus.borderStroke` when a focused button otherwise depends on color alone.

- [ ] **Step 3: Update input components**

In `Switch.kt` and `Slider.kt`:

- Keep current checked/unchecked behavior.
- Ensure selected/checked state uses Material roles plus non-color state where already available.
- Do not add new behavior or settings.

- [ ] **Step 4: Update tag and progress components**

In `Tag.kt`, use content/utility shapes and dynamic surface roles rather than one-off backgrounds.

In `ProgressBar.kt` and `CircularProgressIndicator.kt`:

- Keep `LinearWavyProgressIndicator` and `LoadingIndicator`.
- Ensure low-performance branches do not run decorative infinite animation beyond existing necessary loading indication.
- Use semantic error/primary roles only for status meaning; routine progress uses surface/on-surface roles.

- [ ] **Step 5: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Button.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/SegmentButton.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Switch.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Slider.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Tag.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ProgressBar.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/CircularProgressIndicator.kt"
```

Expected: no output.

Reread all modified files and verify no public component signature changed unless every call site was updated in this same task.

- [ ] **Step 6: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Button.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/SegmentButton.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Switch.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Slider.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Tag.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ProgressBar.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/CircularProgressIndicator.kt"
git commit -m @'
feat: update action components for dynamic cinema

Align TV buttons, inputs, tags, and progress indicators with shared dynamic color, focus, shape, and motion tokens.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 4: Container, List, Popup, and TV Navigation Components

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Card.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Drawer.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Popup.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Snackbar.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/SnackbarUIState.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Text.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyRow.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyColumn.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/TvLazy.kt`

- [ ] **Step 1: Update container defaults**

In `Card.kt`, `ListItem.kt`, `Drawer.kt`, `Popup.kt`, and `Snackbar.kt`, use `LocalDynamicCinemaTokens.current.surfaces` and shape tiers for default container/focused/overlay values.

Use this role mapping:

```kotlin
// routine cards/lists: dynamicCinema.surfaces.content + onSurface
// focused/selected: dynamicCinema.focus.container + dynamicCinema.focus.content
// overlays/drawers/popups: dynamicCinema.surfaces.overlay + dynamicCinema.surfaces.overlayContent
// Dashboard-only hero is not introduced in this task
```

- [ ] **Step 2: Keep popup/snackbar behavior unchanged**

Do not rewrite `PopupManager`, popup stacking, snackbar debounce, or auto-dismiss behavior. Only adjust colors, shapes, spacing, focus affordances, and low-performance-safe animation values.

- [ ] **Step 3: Add text helpers only if useful**

`Text.kt` is currently empty. If repeated emphasis helpers are needed, define small wrappers there:

```kotlin
package top.yogiczy.mytv.tv.ui.material

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

@Composable
fun EmphasizedLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        style = MaterialTheme.typography.labelLargeEmphasized,
    )
}
```

If this helper is not used in the same task, leave `Text.kt` empty and do not add dead code.

- [ ] **Step 4: Preserve lazy focus behavior**

In `LazyRow.kt`, `LazyColumn.kt`, `LazyList.kt`, and `TvLazy.kt`, only adjust spacing/focus visibility if the shared surface tokens require it. Do not alter wrap navigation, speed limiting, focus requester wiring, or `ProvideTvBringIntoViewSpec` behavior.

- [ ] **Step 5: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Card.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Drawer.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Popup.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Snackbar.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/SnackbarUIState.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Text.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyRow.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyColumn.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/TvLazy.kt"
```

Expected: no output.

Reread modified files and verify behavioral code paths are preserved.

- [ ] **Step 6: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Card.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/ListItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Drawer.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Popup.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Snackbar.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/SnackbarUIState.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Text.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyRow.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyColumn.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/LazyList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/material/TvLazy.kt"
git commit -m @'
feat: update tv containers for dynamic cinema

Align cards, lists, overlays, snackbars, and TV list containers with the shared Material 3 Expressive visual system.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 5: App Shell and Background Posture

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt`

- [ ] **Step 1: Align `AppScreen.kt` with tonal surfaces**

Use `LocalDynamicCinemaTokens.current.surfaces.background` for the base screen posture and a consistent scrim/container approach for app backgrounds. Keep existing wallpaper/theme-background support, but do not let it become the primary depth model for operational screens.

- [ ] **Step 2: Preserve root navigation behavior**

In `MainScreen.kt`, verify route registration, voice keyword navigation, remote key dispatch, reload/update logic, and loading/error UI remain unchanged unless a visual shell hook is required.

Do not add global navigation animations. Confirm these remain:

```kotlin
enterTransition = { EnterTransition.None }
exitTransition = { ExitTransition.None }
```

- [ ] **Step 3: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt"
```

Expected: no output.

Reread both files and verify all destinations still exist.

- [ ] **Step 4: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt"
git commit -m @'
feat: align app shell with dynamic cinema surfaces

Update the app shell surface posture while preserving root navigation, remote input, and no-transition TV behavior.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 6: Dashboard Hero Reference Implementation

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt`

- [ ] **Step 1: Create `DashboardHero.kt`**

Create a focused hero component that accepts existing data and callbacks only:

```kotlin
package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens

@Composable
fun DashboardHero(
    modifier: Modifier = Modifier,
    channel: Channel?,
    currentProgramme: Epg? = null,
    onPlay: (Channel) -> Unit,
    onShowGuide: () -> Unit,
    onFavoriteToggle: (Channel) -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        onSelect = { channel?.let(onPlay) },
        color = dynamicCinema.surfaces.hero,
        contentColor = dynamicCinema.surfaces.heroContent,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.hero,
        focusedShape = dynamicCinema.shapes.heroFocused,
        focusedScale = dynamicCinema.focus.scale,
    ) {
        Column(modifier = Modifier.padding(28.dp)) {
            Text(
                text = channel?.name.ifNullOrBlank("选择一个频道开始观看"),
                style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = currentProgramme?.title.ifNullOrBlank("打开直播、节目单或频道列表继续"),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row {
                Text(
                    text = if (channel == null) "浏览频道" else "播放",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
                Spacer(modifier = Modifier.size(20.dp))
                Text(
                    text = "查看节目单",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

private fun String?.ifNullOrBlank(fallback: String): String =
    if (this.isNullOrBlank()) fallback else this
```

If `Epg` is not the correct programme entity name in this repo, use the exact EPG programme type already used by `DashboardImmersiveFavoriteList.kt` after reading that file. Keep the fallback helper local.

- [ ] **Step 2: Wire hero in `DashboardScreen.kt`**

Derive a hero channel from existing providers in priority order:

1. first favorite channel when favorites are enabled and non-empty,
2. first history channel when history is enabled and non-empty,
3. null fallback.

Render `DashboardHero` as the first `LazyColumn` item before module list. Use existing `onChannelSelected`, `onChannelFavoriteToggle`, and `toEPGScreen` callbacks.

- [ ] **Step 3: Keep Dashboard header/time quiet**

In `DashboardHeader.kt` and `DashboardTime.kt`, reduce visual dominance by using `MaterialTheme.typography.titleMedium`/`bodyMedium` and surface/on-surface variant roles. They must not compete with `DashboardHero`.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt"
```

Expected: no output.

Reread all modified Dashboard files and verify provider calls remain cheap and no poster asset is required.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHero.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHeader.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardTime.kt"
git commit -m @'
feat: add dynamic cinema dashboard hero

Introduce Dashboard as the single Transformative hero surface using existing channel, favorite, history, and EPG data paths.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 7: Dashboard Modules, Favorites Shelf, and History Shelf

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardFavoriteList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardImmersiveFavoriteList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHistoryList.kt`

- [ ] **Step 1: Split module visual priority**

In module list code, make these primary destinations visually stronger: Live, EPG Guide, Channels, Favorites, Search, MultiView.

Make these utility destinations quieter: Push, Settings, About, Update.

Keep all labels visible.

- [ ] **Step 2: Align shelves**

Use `LocalDynamicCinemaTokens.current.surfaces.content` for favorites/history shelves and `contentHigh` only for focused/selected shelf cards. Empty states should use calm body text and one clear next action.

- [ ] **Step 3: Preserve focus path**

Ensure the intended path is hero -> primary modules -> favorites/history -> utility actions. If `focusOnLaunched()` currently lands on module list, move it to hero only when the hero has a concrete focus target; otherwise keep the existing safe default.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardFavoriteList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardImmersiveFavoriteList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHistoryList.kt"
```

Expected: no output.

Reread modified files and verify favorites/history feature flags still guard rendering.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/DashboardScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardFavoriteList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardImmersiveFavoriteList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardHistoryList.kt"
git commit -m @'
feat: refine dashboard shelves and modules

Separate primary watching destinations from quieter utility actions while aligning Dashboard shelves with the Dynamic Cinema hero system.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 8: EPG Guide Refinement

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideProgramDetail.kt`

- [ ] **Step 1: Preserve structure**

Keep the existing sidebar, hero/detail, date bar, and grid structure unless a small spacing adjustment is required for focus visibility.

- [ ] **Step 2: Apply hierarchy roles**

Use:

```kotlin
// current time/current programme/current selected cell: focus or contentHigh roles
// routine programme cells: content role
// programme details: overlay/contentHigh role depending on existing layout
```

Do not make every programme cell a large expressive card.

- [ ] **Step 3: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideProgramDetail.kt"
```

Expected: no output.

Reread files and verify selected/current/focused states are not color-only.

- [ ] **Step 4: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/EpgGuideScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/epgguide/components/EpgGuideProgramDetail.kt"
git commit -m @'
feat: refine epg guide visual hierarchy

Tune the EPG guide to the shared Dynamic Cinema surface and focus system while preserving its scannable TV grid structure.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 9: Channels Browsing Surfaces

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/ChannelsScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGrid.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGroupList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGroupItem.kt`

- [ ] **Step 1: Distinguish channel states**

For channel cards, ensure current playing, favorite, unavailable, selected, and focused states each have a distinct non-color-only cue when available: icon, border, tone, typography, or label.

- [ ] **Step 2: Preserve grid behavior**

Keep existing 3-column/5-column grid logic and group-to-grid focus movement. Do not modify channel selection behavior.

- [ ] **Step 3: Review shared call sites**

Before committing, search for `ChannelsChannelItem(` usages and confirm any visual API remains compatible with Favorites, Search, Dashboard history, and Settings call sites.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/ChannelsScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGrid.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGroupList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGroupItem.kt"
```

Expected: no output.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/ChannelsScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGrid.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGroupList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/channels/components/ChannelsChannelGroupItem.kt"
git commit -m @'
feat: update channels browsing visuals

Clarify channel browsing states and focus treatment using the shared Dynamic Cinema TV visual system.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 10: Favorites and Search Surfaces

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/favorites/FavoritesScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/SearchScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchKeyboard.kt`

- [ ] **Step 1: Align Favorites**

Use the same content-card language as Channels, with slightly calmer personal-shelf spacing. Empty Favorites state should say what happened and provide the next action without using error styling.

- [ ] **Step 2: Keep Search utility-first**

Separate input, keyboard, and results with tonal containers. Focused keyboard key/result must be obvious through tone/border/shape, not color alone.

- [ ] **Step 3: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/favorites/FavoritesScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/SearchScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchKeyboard.kt"
```

Expected: no output.

Reread modified files and verify favorite/unfavorite and search input callbacks remain unchanged.

- [ ] **Step 4: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/favorites/FavoritesScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/SearchScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchResult.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/search/components/SearchKeyboard.kt"
git commit -m @'
feat: align favorites and search surfaces

Bring favorites and search into the Dynamic Cinema system while preserving explicit TV task flow and labels.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 11: Settings Calm Visual System

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/components/SettingsCategoryScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/components/SettingsListItem.kt`

- [ ] **Step 1: Keep settings structure unchanged**

Do not change nested settings routes or ViewModel state. Avoid editing `SettingsViewModel.kt`.

- [ ] **Step 2: Apply calm containers**

Use restrained content/utility surfaces for categories and settings rows. Current value, description, and focused item should have clear hierarchy. Dangerous/error settings keep semantic color plus label.

- [ ] **Step 3: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/components/SettingsCategoryScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/components/SettingsListItem.kt"
```

Expected: no output.

Reread modified files and verify no route names changed.

- [ ] **Step 4: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/components/SettingsCategoryScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/components/SettingsListItem.kt"
git commit -m @'
feat: calm settings surfaces with dynamic cinema

Apply the shared visual system to settings while keeping nested navigation and utility-first hierarchy intact.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 12: MultiView Structure and Tile States

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/MultiViewScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItem.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItemMove.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItemActions.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewLayout.kt`

- [ ] **Step 1: Clarify tile states**

Active tile, focused tile, move mode, loading, error, and action-menu states must be visually distinct using tone, border, label, and layout, not color alone.

- [ ] **Step 2: Keep grid order**

Do not make tiles free-floating. Keep layout changes understandable and keep controls compact over video.

- [ ] **Step 3: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/MultiViewScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItemMove.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItemActions.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewLayout.kt"
```

Expected: no output.

- [ ] **Step 4: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/MultiViewScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItemMove.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewItemActions.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/multiview/components/MultiViewLayout.kt"
git commit -m @'
feat: refine multiview tile hierarchy

Make MultiView tile states and controls clearer within the Dynamic Cinema visual system.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 13: Supporting Screens

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/push/PushScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/about/AboutScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/agreement/AgreementScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/loading/LoadingScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/crash/CrashHandlerScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/monitor/MonitorPopup.kt`

- [ ] **Step 1: Apply low-intensity visual system**

Use shared surfaces and focus styling, but keep these screens calmer than Dashboard.

Specific targets:

- Push: step clarity and connection status.
- About: restrained brand expression.
- Update: version, risk, progress, and action clarity.
- Agreement: reading and confirmation priority.
- Loading: compact expressive indicator with low-performance fallback.
- Crash/Monitor: semantic clarity and readable diagnostics.

- [ ] **Step 2: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/push/PushScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/about/AboutScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/agreement/AgreementScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/loading/LoadingScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/crash/CrashHandlerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/monitor/MonitorPopup.kt"
```

Expected: no output.

Reread modified files and verify no supporting screen becomes a second hero.

- [ ] **Step 3: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/push/PushScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/about/AboutScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/update/UpdateScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/agreement/AgreementScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/loading/LoadingScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/crash/CrashHandlerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/monitor/MonitorPopup.kt"
git commit -m @'
feat: align supporting screens with dynamic cinema

Apply the shared low-intensity Dynamic Cinema treatment to supporting, loading, update, agreement, and diagnostic surfaces.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 14: Legacy Player Main Controls and Core Overlays

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContent.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContentState.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/PlaybackEndedOptionScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerError.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerMetadata.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/VideoPlayerControllerScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerBtn.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerPositionCtrl.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerStateCtrl.kt`

- [ ] **Step 1: Establish three-layer player posture**

Separate visual hierarchy into:

```text
Main layer: current channel/programme/progress
Action layer: playback and related controls
Auxiliary layer: source, decoder, retry, diagnostics
```

Only the relevant layer should be dominant in each overlay state.

- [ ] **Step 2: Align controls**

Use tonal containers and connected action groups for related controls. Critical recovery actions must be explicitly labeled: retry, switch source, return, settings.

- [ ] **Step 3: Keep playback as visual star**

Do not add Dashboard-style hero containers, editorial title treatment, or large decorative motion to playback overlays.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContent.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContentState.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/PlaybackEndedOptionScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerError.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerMetadata.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/VideoPlayerControllerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerBtn.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerPositionCtrl.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerStateCtrl.kt"
```

Expected: no output.

Reread modified files and verify player functionality paths remain present.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContent.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContentState.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/PlaybackEndedOptionScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/VideoPlayerState.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerError.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerMetadata.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/components/VideoPlayerComponentNotReady.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/VideoPlayerControllerScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerBtn.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerPositionCtrl.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercontroller/components/VideoPlayerControllerStateCtrl.kt"
git commit -m @'
feat: align player controls with dynamic cinema

Bring high-frequency playback overlays and controls into the shared utility-cinematic visual system without making playback a second hero surface.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 15: Legacy Channel Information and Switching Panels

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelTempScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelInfo.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemGrid.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItem.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemLogo.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelNo.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemGroupList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicEpgItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicIptvSourceItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/live/channels/components/LiveChannelsChannelInfo.kt`

- [ ] **Step 1: Preserve modern and classic panel paths**

Keep both channel panel systems controlled by `Configs.uiUseClassicPanelScreen`.

- [ ] **Step 2: Replace glass depth with tonal containers**

Where `hazeEffect` or glassmorphism-style depth is the primary hierarchy cue, replace or visually downgrade it in favor of tonal surface containers and scrims.

- [ ] **Step 3: Clarify current channel and focus**

Current channel/programme should be strongest. Nearby channels remain browsable. Focus must stay visible over video.

- [ ] **Step 4: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelTempScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelInfo.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemGrid.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemLogo.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelNo.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemGroupList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicEpgItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicIptvSourceItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/live/channels/components/LiveChannelsChannelInfo.kt"
```

Expected: no output.

- [ ] **Step 5: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/ChannelTempScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelInfo.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemGrid.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemLogo.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelNo.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channel/components/ChannelItemGroupList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicEpgItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicIptvSourceItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/components/ClassicChannelGroupItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/live/channels/components/LiveChannelsChannelInfo.kt"
git commit -m @'
feat: align player channel panels with dynamic cinema

Unify modern and classic channel switching panels with tonal containers, clearer focus, and shared player visual hierarchy.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 16: Legacy Programme, EPG, Quick Operation, and Time Panels

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/ChannelLineScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/components/ChannelLineItem.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/components/ChannelLineItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/EpgScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgDayItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/EpgProgrammeProgressScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/QuickOpScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/components/QuickOpBtn.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/components/QuickOpBtnList.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/datetime/DatetimeScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/datetime/components/DateTimeDetail.kt`

- [ ] **Step 1: Treat panels as contextual surfaces**

These panels are not full-screen heroes. Use overlay/content surfaces, clear current state, and compact labeled actions.

- [ ] **Step 2: Avoid stacked translucent layers**

Where multiple translucent layers overlap video, collapse them into one scrim plus one tonal container.

- [ ] **Step 3: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/ChannelLineScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/components/ChannelLineItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/components/ChannelLineItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/EpgScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgDayItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/EpgProgrammeProgressScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/QuickOpScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/components/QuickOpBtn.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/components/QuickOpBtnList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/datetime/DatetimeScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/datetime/components/DateTimeDetail.kt"
```

Expected: no output.

- [ ] **Step 4: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/ChannelLineScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/components/ChannelLineItem.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/channelline/components/ChannelLineItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/EpgScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgDayItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/components/EpgProgrammeItemList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/epg/EpgProgrammeProgressScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/QuickOpScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/components/QuickOpBtn.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/quickop/components/QuickOpBtnList.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/datetime/DatetimeScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/datetime/components/DateTimeDetail.kt"
git commit -m @'
feat: refine player contextual panels

Align programme, quick operation, and time panels with restrained player overlay hierarchy.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 17: Legacy Low-Frequency Player Settings and Dialogs

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/audiotracks/AudioTracksScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/subtitletracks/SubtitleTracksScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videotracks/VideoTracksScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayerdiaplaymode/VideoPlayerDisplayModeScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercore/VideoPlayerCoreScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/iptvsource/IptvSourceScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/components/SelectDialog.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/components/ScreenAutoClose.kt`

- [ ] **Step 1: Apply utility visual posture**

Use utility shapes, restrained tonal containers, explicit selected/current/focus states, and readable labels. Do not change player architecture or settings behavior.

- [ ] **Step 2: Static check**

Run:

```powershell
git diff --check -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/audiotracks/AudioTracksScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/subtitletracks/SubtitleTracksScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videotracks/VideoTracksScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayerdiaplaymode/VideoPlayerDisplayModeScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercore/VideoPlayerCoreScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/iptvsource/IptvSourceScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/components/SelectDialog.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/components/ScreenAutoClose.kt"
```

Expected: no output.

Reread modified files and verify advanced options remain calm and readable.

- [ ] **Step 3: Commit**

```powershell
git add -- "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/audiotracks/AudioTracksScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/subtitletracks/SubtitleTracksScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videotracks/VideoTracksScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayerdiaplaymode/VideoPlayerDisplayModeScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayercore/VideoPlayerCoreScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/iptvsource/IptvSourceScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/components/SelectDialog.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/components/ScreenAutoClose.kt"
git commit -m @'
feat: align player settings dialogs with dynamic cinema

Bring low-frequency player settings and dialogs into the shared utility overlay language.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

### Task 18: Whole-Scope Static Design Review and Cleanup

**Files:**
- Modify only files that fail the review checklist.

- [ ] **Step 1: Cross-check against spec**

Read `docs/superpowers/specs/2026-06-01-dynamic-cinema-expressive-redesign-design.md` and verify every goal maps to a committed task:

```text
first-impression quality -> Tasks 6-7
global consistency -> Tasks 1-5, 8-17
remote clarity -> Tasks 2-4, 6-17
performance stability -> Tasks 1-5, 14-17
function completeness -> Tasks 5-17
```

- [ ] **Step 2: Verify non-goals**

Confirm the final diff history did not introduce:

```text
stock component replacement for the custom TV material layer
hero treatment outside Dashboard
icon-only critical actions
global heavy NavHost transitions
blur/glassmorphism as primary depth
legacy player architecture rewrite
local compile/build/test claims
```

- [ ] **Step 3: Final static check**

Run:

```powershell
git status --short
git diff --check
```

Expected: `git diff --check` has no output. `git status --short` should show only intentional files if fixes remain uncommitted.

- [ ] **Step 4: Commit fixes only if needed**

If cleanup edits are made:

```powershell
git add -- <exact fixed files>
git commit -m @'
fix: polish dynamic cinema static issues

Resolve static review issues found after the full Dynamic Cinema Expressive rollout.

Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
'@
```

If no cleanup edits are needed, do not create an empty commit.
