# Auto Performance Detection Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace manual performance/tunneling mode settings with automatic device capability detection, removing all animation rendering on low-end devices.

**Architecture:** A singleton `DevicePerformance` object detects device capabilities once at startup. All animation/visual effect sites read `DevicePerformance.isLowPerformance` and skip animation when true. Manual config keys and UI toggles for performance mode and tunneling mode are removed.

**Tech Stack:** Kotlin, Android ActivityManager/Build APIs, Jetpack Compose animation APIs

---

## File Structure

| Action | File | Responsibility |
|--------|------|---------------|
| Create | `tv/.../ui/utils/DevicePerformance.kt` | Device capability detection singleton |
| Modify | `tv/.../ui/theme/Theme.kt` | Read DevicePerformance instead of Configs |
| Modify | `tv/.../ui/material/Visibility.kt` | Skip animation when low-perf |
| Modify | `tv/.../ui/material/Surface.kt` | Skip transition animation when low-perf |
| Modify | `tv/.../ui/screen/settings/SettingsScreen.kt` | Skip navigation animation when low-perf |
| Modify | `tv/.../ui/screen/settings/SettingsCategoriesScreen.kt` | Skip scale/gradient animation when low-perf |
| Modify | `tv/.../ui/screen/components/AppScreen.kt` | Skip top-bar offset animation when low-perf |
| Modify | `tv/.../ui/screen/dashboard/components/DashboardModuleItem.kt` | Skip scale animation when low-perf |
| Modify | `tv/.../ui/screen/dashboard/components/DashboardFavoriteList.kt` | Skip carousel transition when low-perf |
| Modify | `tv/.../ui/screensold/classicchannel/ClassicChannelScreen.kt` | Read DevicePerformance + skip panel slide animation |
| Modify | `tv/.../ui/utils/Configs.kt` | Remove performanceMode + tunneling keys/properties/Partial fields |
| Modify | `tv/.../ui/screen/settings/categories/SettingsUiScreen.kt` | Remove performance mode toggle |
| Modify | `tv/.../ui/screen/settings/categories/SettingsVideoPlayerScreen.kt` | Remove tunneling mode toggle |
| Modify | `tv/.../ui/screensold/videoplayer/player/Media3VideoPlayer.kt` | Remove tunneling config line |
| Modify | `tv/src/main/res/values/strings.xml` | Remove 4 string resources |
| Modify | `tv/src/main/res/values-en/strings.xml` | Remove 4 string resources |

---

### Task 1: Create DevicePerformance singleton

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DevicePerformance.kt`

- [ ] **Step 1: Write DevicePerformance.kt**

```kotlin
package top.yogiczy.mytv.tv.ui.utils

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import top.yogiczy.mytv.core.data.utils.Globals

object DevicePerformance {
    val isLowPerformance: Boolean by lazy { detect() }

    private fun detect(): Boolean {
        val context: Context = Globals.applicationContext
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        if (am.isLowRamDevice) return true

        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        if (memInfo.totalMem < 2L * 1024 * 1024 * 1024) return true

        if (Runtime.getRuntime().availableProcessors() <= 2) return true

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true

        return false
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DevicePerformance.kt
git commit -m "feat: add DevicePerformance singleton for auto hardware detection"
```

---

### Task 2: Wire Theme.kt and ClassicChannelScreen.kt to DevicePerformance

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Theme.kt:44`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt:117`

- [ ] **Step 1: In Theme.kt, replace `val performanceMode = Configs.uiPerformanceMode` with:**

```kotlin
val performanceMode = DevicePerformance.isLowPerformance
```

Also add the import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 2: In ClassicChannelScreen.kt, replace `val performanceMode = Configs.uiPerformanceMode` with:**

```kotlin
val performanceMode = DevicePerformance.isLowPerformance
```

Also add the import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/theme/Theme.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt
git commit -m "refactor: read DevicePerformance instead of Configs for shape/blur optimization"
```

---

### Task 3: Skip Visibility animations when low-perf

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Visibility.kt:39`

- [ ] **Step 1: In Visibility.kt, replace line 39:**

Old:
```kotlin
val applyedAnimateLevel = if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) 0 else animateLevel // below Android 10 no animation
```

New:
```kotlin
val applyedAnimateLevel = if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q || DevicePerformance.isLowPerformance) 0 else animateLevel
```

Add import at top:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Visibility.kt
git commit -m "perf: skip Visibility animations on low-performance devices"
```

---

### Task 4: Skip Surface focus transition animations when low-perf

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Surface.kt`

- [ ] **Step 1: In the first `Surface` composable (onClick overload, lines 43-135), replace the animation block (lines 79-100) with conditional logic:**

Replace:
```kotlin
val transition: Transition<Int> = updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
val animatedColor by transition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
    when(it) {
        2 -> pressedColor
        1 -> focusedColor
        else -> color
    }
}
val animatedContentColor by transition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
    when(it) {
        2 -> pressedContentColor
        1 -> focusedContentColor
        else -> contentColor
    }
}
val animatedShadowElevation by transition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
    when(it) {
        2 -> pressedShadowElevation
        1 -> focusedShadowElevation
        else -> shadowElevation
    }
}
```

With:
```kotlin
val lowPerf = DevicePerformance.isLowPerformance
val transition: Transition<Int> = updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
val animatedColor by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
} else transition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
    when(it) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
}
val animatedContentColor by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
} else transition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
    when(it) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
}
val animatedShadowElevation by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
} else transition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
    when(it) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
}
```

Add import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 2: Apply the same pattern to the second `Surface` composable (isFocusable overload, lines 137-225).**

Replace lines 175-213 with the same conditional pattern. The second overload also has `animatedScale` — apply the same treatment:

```kotlin
val lowPerf = DevicePerformance.isLowPerformance
val transition: Transition<Int> = updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
val animatedColor by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
} else transition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
    when(it) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
}
val animatedContentColor by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
} else transition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
    when(it) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
}
val animatedShadowElevation by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
} else transition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
    when(it) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
}
val animatedScale by if (lowPerf) derivedStateOf {
    when(buttonState) { 2 -> pressedScale; 1 -> focusedScale; else -> 1f }
} else transition.animateFloat(transitionSpec = { tween(200) }, label = "scale") {
    when(it) { 2 -> pressedScale; 1 -> focusedScale; else -> 1f }
}
```

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/material/Surface.kt
git commit -m "perf: skip Surface focus transition animations on low-performance devices"
```

---

### Task 5: Skip navigation animations when low-perf

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt:109-112`

- [ ] **Step 1: Replace lines 109-112:**

Old:
```kotlin
enterTransition = { fadeIn(animationSpec = tween(150)) },
exitTransition = { fadeOut(animationSpec = tween(150)) },
popEnterTransition = { fadeIn(animationSpec = tween(150)) },
popExitTransition = { fadeOut(animationSpec = tween(150)) },
```

New:
```kotlin
enterTransition = { if (DevicePerformance.isLowPerformance) EnterTransition.None else fadeIn(animationSpec = tween(150)) },
exitTransition = { if (DevicePerformance.isLowPerformance) ExitTransition.None else fadeOut(animationSpec = tween(150)) },
popEnterTransition = { if (DevicePerformance.isLowPerformance) EnterTransition.None else fadeIn(animationSpec = tween(150)) },
popExitTransition = { if (DevicePerformance.isLowPerformance) ExitTransition.None else fadeOut(animationSpec = tween(150)) },
```

Add imports:
```kotlin
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt
git commit -m "perf: skip settings navigation animations on low-performance devices"
```

---

### Task 6: Skip animations in SettingsCategoriesScreen, AppScreen, DashboardModuleItem

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt:121-123, 172-181`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt:91-100`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt:51-54`

- [ ] **Step 1: In SettingsCategoriesScreen.kt, replace the `animateFloatAsState` call (lines 121-123):**

Old:
```kotlin
val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.05f else 1.0f,
    label = "scale"
)
```

New:
```kotlin
val scale = if (DevicePerformance.isLowPerformance) {
    if (isFocused) 1.05f else 1.0f
} else {
    animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        label = "scale"
    ).value
}
```

Add import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 2: In SettingsCategoriesScreen.kt `SettingsCategoryItemThemeBackground`, replace the infinite transition (lines 172-181):**

Old:
```kotlin
val infiniteTransition = rememberInfiniteTransition(label = "")
val animatedOffset = infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
        animation = tween(durationMillis = 3000, easing = LinearEasing),
        repeatMode = RepeatMode.Reverse
    ),
    label = "",
)
```

New:
```kotlin
val animatedOffsetValue = if (DevicePerformance.isLowPerformance) {
    0.5f
} else {
    val infiniteTransition = rememberInfiniteTransition(label = "")
    infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "",
    ).value
}
```

Then replace references to `animatedOffset.value` with `animatedOffsetValue` in the `Offset(...)` calculations below.

- [ ] **Step 3: In AppScreen.kt, replace the two `animateIntAsState` calls (lines 91-100):**

Old:
```kotlin
val topBarYOffsetPx by animateIntAsState(
    targetValue = if (isTopBarVisible) 0 else -topBarHeightPx,
    animationSpec = tween(durationMillis = 150),
    label = "",
)
val contentPaddingPx by animateIntAsState(
    targetValue = if (isTopBarVisible) topBarHeightPx else 0,
    animationSpec = tween(durationMillis = 150),
    label = "",
)
```

New:
```kotlin
val lowPerf = DevicePerformance.isLowPerformance
val topBarYOffsetPx by animateIntAsState(
    targetValue = if (isTopBarVisible) 0 else -topBarHeightPx,
    animationSpec = if (lowPerf) snap() else tween(durationMillis = 150),
    label = "",
)
val contentPaddingPx by animateIntAsState(
    targetValue = if (isTopBarVisible) topBarHeightPx else 0,
    animationSpec = if (lowPerf) snap() else tween(durationMillis = 150),
    label = "",
)
```

Add imports:
```kotlin
import androidx.compose.animation.core.snap
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 4: In DashboardModuleItem.kt, replace the `animateFloatAsState` call (lines 51-54):**

Old:
```kotlin
val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.05f else 1.0f,
    label = "scale"
)
```

New:
```kotlin
val scale = if (DevicePerformance.isLowPerformance) {
    if (isFocused) 1.05f else 1.0f
} else {
    animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        label = "scale"
    ).value
}
```

Add import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsCategoriesScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/components/AppScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardModuleItem.kt
git commit -m "perf: skip scale/gradient/offset animations on low-performance devices"
```

---

### Task 7: Skip DashboardFavoriteList carousel animation when low-perf

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardFavoriteList.kt:108-118`

- [ ] **Step 1: Replace the AnimatedContent block (lines 108-141):**

Old:
```kotlin
AnimatedContent(
    targetState = currentItem,
    transitionSpec = {
        val dir = direction
        (slideInHorizontally(animationSpec = tween(360)) { full -> full * dir } +
                fadeIn(tween(360))) togetherWith
                (slideOutHorizontally(animationSpec = tween(360)) { full -> -full * dir } +
                        fadeOut(tween(360)))
    },
    label = "dashboard-featured-hero",
) { idx ->
```

New:
```kotlin
val lowPerf = DevicePerformance.isLowPerformance
val transitionSpec = if (lowPerf) {
    ContentTransform(
        initialContent = { },
        targetContent = { },
        targetContentZIndex = 0f,
        sizeTransform = null,
    )
} else {
    val dir = direction
    (slideInHorizontally(animationSpec = tween(360)) { full -> full * dir } +
            fadeIn(tween(360))) togetherWith
            (slideOutHorizontally(animationSpec = tween(360)) { full -> -full * dir } +
                    fadeOut(tween(360)))
}
```

Wait — simpler approach: just conditionally use `AnimatedContent` vs plain composition.

Replace the entire `AnimatedContent(...)` block with:

```kotlin
if (DevicePerformance.isLowPerformance) {
    val safeIdx = currentItem.coerceIn(0, count - 1)
    val favorite = channelFavoriteList[safeIdx]
    FeaturedHeroCard(
        channel = favorite.channel,
        groupName = favorite.groupName,
        epgListProvider = epgListProvider,
        onPlay = { onChannelSelected(favorite.channel.copy(index = -1)) },
        onUnFavorite = { onChannelUnFavorite(favorite.channel.copy(index = -1)) },
        onLeft = if (count > 1) {
            {
                direction = -1
                currentItem = (currentItem - 1 + count) % count
            }
        } else null,
        onRight = if (count > 1) {
            {
                direction = 1
                currentItem = (currentItem + 1) % count
            }
        } else null,
        onCtaFocusChanged = { isCtaFocused = it },
    )
} else {
    AnimatedContent(
        targetState = currentItem,
        transitionSpec = {
            val dir = direction
            (slideInHorizontally(animationSpec = tween(360)) { full -> full * dir } +
                    fadeIn(tween(360))) togetherWith
                    (slideOutHorizontally(animationSpec = tween(360)) { full -> -full * dir } +
                            fadeOut(tween(360)))
        },
        label = "dashboard-featured-hero",
    ) { idx ->
        val safeIdx = idx.coerceIn(0, count - 1)
        val favorite = channelFavoriteList[safeIdx]
        FeaturedHeroCard(
            channel = favorite.channel,
            groupName = favorite.groupName,
            epgListProvider = epgListProvider,
            onPlay = { onChannelSelected(favorite.channel.copy(index = -1)) },
            onUnFavorite = { onChannelUnFavorite(favorite.channel.copy(index = -1)) },
            onLeft = if (count > 1) {
                {
                    direction = -1
                    currentItem = (currentItem - 1 + count) % count
                }
            } else null,
            onRight = if (count > 1) {
                {
                    direction = 1
                    currentItem = (currentItem + 1) % count
                }
            } else null,
            onCtaFocusChanged = { isCtaFocused = it },
        )
    }
}
```

Add import:
```kotlin
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
```

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/dashboard/components/DashboardFavoriteList.kt
git commit -m "perf: skip carousel transition on low-performance devices"
```

---

### Task 8: Skip ClassicChannelScreen panel slide animation when low-perf

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt:186-200`

- [ ] **Step 1: Replace the Animatable + LaunchedEffect block (lines 186-192):**

Old:
```kotlin
val offsetXPx = remember { Animatable(0, Int.VectorConverter) }
LaunchedEffect(epgListVisible, epgListIsFocused, groupWidth, channelListWidth) {
    val target = if (epgListVisible) {
        if (epgListIsFocused) -groupWidth - channelListWidth else -groupWidth
    } else 0
    offsetXPx.animateTo(target, tween())
}
```

New:
```kotlin
val targetOffset = if (epgListVisible) {
    if (epgListIsFocused) -groupWidth - channelListWidth else -groupWidth
} else 0
val offsetXPx = if (performanceMode) {
    remember { mutableIntStateOf(0) }.apply { value = targetOffset }
} else {
    val animatable = remember { Animatable(0, Int.VectorConverter) }
    LaunchedEffect(targetOffset) {
        animatable.animateTo(targetOffset, tween())
    }
    animatable
}
```

Then at line 200, change `offsetXPx.value` to handle both types. Since `Animatable.value` and `MutableIntState.value` are different, use a simpler approach — just compute the offset directly:

Replace lines 186-200 with:
```kotlin
val targetOffset = if (epgListVisible) {
    if (epgListIsFocused) -groupWidth - channelListWidth else -groupWidth
} else 0
val offsetXPx by if (performanceMode) {
    mutableIntStateOf(targetOffset)
} else {
    val animatable = remember { Animatable(0, Int.VectorConverter) }
    LaunchedEffect(targetOffset) {
        animatable.animateTo(targetOffset, tween())
    }
    derivedStateOf { animatable.value }
}
```

Then line 200 stays the same: `IntOffset(x = offsetXPx, y = 0)`.

- [ ] **Step 2: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/classicchannel/ClassicChannelScreen.kt
git commit -m "perf: skip panel slide animation on low-performance devices"
```

---

### Task 9: Remove Configs keys, properties, and Partial fields

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

- [ ] **Step 1: Remove KEY.UI_PERFORMANCE_MODE enum entry (lines 227-228)**

Delete:
```kotlin
        /** 界面性能模式 */
        UI_PERFORMANCE_MODE,
```

- [ ] **Step 2: Remove KEY.VIDEO_PLAYER_TUNNELING_ENABLED enum entry (lines 295-296)**

Delete:
```kotlin
        /** 播放器 隧道模式 */
        VIDEO_PLAYER_TUNNELING_ENABLED,
```

- [ ] **Step 3: Remove property `uiPerformanceMode` (lines 683-684)**

Delete:
```kotlin
    /** 界面性能模式 */
    var uiPerformanceMode by SpState.boolean(KEY.UI_PERFORMANCE_MODE.name, false)
```

- [ ] **Step 4: Remove property `videoPlayerTunnelingEnabled` (lines 859-860)**

Delete:
```kotlin
    /** 播放器 隧道模式 */
    var videoPlayerTunnelingEnabled by SpState.boolean(KEY.VIDEO_PLAYER_TUNNELING_ENABLED.name, false)
```

- [ ] **Step 5: Remove from `toPartial()` method — line 1282**

Delete:
```kotlin
            uiPerformanceMode = uiPerformanceMode,
```

- [ ] **Step 6: Remove from `toPartial()` method — line 1309**

Delete:
```kotlin
            videoPlayerTunnelingEnabled = videoPlayerTunnelingEnabled,
```

- [ ] **Step 7: Remove from `fromPartial()` method — line 1404**

Delete:
```kotlin
        configs.uiPerformanceMode?.let { uiPerformanceMode = it }
```

- [ ] **Step 8: Remove from `fromPartial()` method — line 1431**

Delete:
```kotlin
        configs.videoPlayerTunnelingEnabled?.let { videoPlayerTunnelingEnabled = it }
```

- [ ] **Step 9: Remove from `Partial` data class — line 1526**

Delete:
```kotlin
        val uiPerformanceMode: Boolean? = null,
```

- [ ] **Step 10: Remove from `Partial` data class — line 1543**

Delete:
```kotlin
        val videoPlayerTunnelingEnabled: Boolean? = null,
```

- [ ] **Step 11: Remove from `desensitized()` method — line 1592**

Delete:
```kotlin
            uiPerformanceMode = null,
```

- [ ] **Step 12: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
git commit -m "refactor: remove uiPerformanceMode and videoPlayerTunnelingEnabled config keys"
```

---

### Task 10: Remove settings UI toggles and player tunneling usage

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsUiScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsVideoPlayerScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`

- [ ] **Step 1: In SettingsUiScreen.kt, remove the performance mode item (lines 245-256)**

Delete:
```kotlin
        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_performance_mode),
            supportingContent = stringResource(R.string.ui_performance_mode_desc),
            trailingContent = {
                Switch(Configs.uiPerformanceMode, null)
            },
            onSelect = {
                Configs.uiPerformanceMode = !Configs.uiPerformanceMode
            },
            )
        }
```

- [ ] **Step 2: In SettingsVideoPlayerScreen.kt, remove the tunneling mode item (lines 145-157)**

Delete:
```kotlin
        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_tunneling_mode),
                supportingContent = stringResource(R.string.ui_player_view_tunneling_mode_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerTunnelingEnabled, null)
                },
                onSelect = {
                    Configs.videoPlayerTunnelingEnabled =
                        !Configs.videoPlayerTunnelingEnabled
                },
            )
        }
```

- [ ] **Step 3: In Media3VideoPlayer.kt, remove the tunneling line (line 209)**

Delete:
```kotlin
                .apply { if (Configs.videoPlayerTunnelingEnabled) setTunnelingEnabled(true) }
```

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsUiScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/categories/SettingsVideoPlayerScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt
git commit -m "refactor: remove performance mode and tunneling mode settings UI"
```

---

### Task 11: Remove string resources

**Files:**
- Modify: `tv/src/main/res/values/strings.xml`
- Modify: `tv/src/main/res/values-en/strings.xml`

- [ ] **Step 1: In values/strings.xml, remove 4 strings:**

```xml
<string name="ui_performance_mode">性能模式</string>
<string name="ui_performance_mode_desc">关闭圆角和模糊效果，提升界面流畅度</string>
<string name="ui_player_view_tunneling_mode">隧道模式</string>
<string name="ui_player_view_tunneling_mode_desc">当在Android 14设备上硬解播放遇到卡帧问题，可尝试开启此选项，此选项开启可能会导致播放器无法正常工作，请慎用</string>
```

- [ ] **Step 2: In values-en/strings.xml, remove 4 strings:**

```xml
<string name="ui_performance_mode">Performance Mode</string>
<string name="ui_performance_mode_desc">Disable rounded corners and blur effects to improve UI smoothness</string>
<string name="ui_player_view_tunneling_mode">Tunneling Mode</string>
<string name="ui_player_view_tunneling_mode_desc">If you experience frame stuttering with hardware decoding on Android 14, try enabling this option. Enabling this may cause the player to malfunction, use with caution.</string>
```

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/res/values/strings.xml tv/src/main/res/values-en/strings.xml
git commit -m "refactor: remove performance mode and tunneling mode string resources"
```

---

### Task 12: Static error check

- [ ] **Step 1: Re-read all modified files and verify:**
- No compilation errors (missing imports, type mismatches, unresolved references)
- No `@Composable` context violations
- All new imports properly added
- No unused imports introduced by deletions

---

### Task 13: Final commit

- [ ] **Step 1: Create squashed summary commit (optional, only if user wants)**

```bash
git add -A
git commit -m "feat: auto-detect low-performance devices and skip animations

Replace manual Performance Mode and Tunneling Mode settings with
automatic DevicePerformance detection. Low-end devices (low RAM,
<=2 CPU cores, API <26) get shapes flattened, blur replaced with
solid color, and all animations skipped for maximum UI fluidity."
```
