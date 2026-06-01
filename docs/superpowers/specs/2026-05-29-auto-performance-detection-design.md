# Auto Performance Detection Design

## Goal

Remove manual "Performance Mode" and "Tunneling Mode" settings. Automatically detect low-performance devices and apply optimizations (disable animations, remove rounded corners, disable blur) with no user-facing toggle.

## 1. DevicePerformance Singleton

File: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/DevicePerformance.kt`

Singleton object, detects once on first access, caches result.

### Detection criteria (any one triggers `isLowPerformance = true`)

| Check | Threshold | Source |
|-------|-----------|--------|
| `ActivityManager.isLowRamDevice()` | true | System OEM flag |
| Physical RAM | < 2GB | `ActivityManager.MemoryInfo.totalMem` |
| CPU cores | <= 2 | `Runtime.availableProcessors()` |
| API level | < 26 (Android 8.0) | `Build.VERSION.SDK_INT` |

### Interface

```kotlin
object DevicePerformance {
    val isLowPerformance: Boolean
}
```

Initialized lazily on first read. No re-detection at runtime.

## 2. Optimization Effects

When `DevicePerformance.isLowPerformance == true`:

### 2a. Shape (existing from old performance mode)

File: `tv/.../ui/theme/Theme.kt`
- All Material3 shapes → `RoundedCornerShape(0.dp)` (no rounded corners)

### 2b. Blur (existing from old performance mode)

File: `tv/.../ui/screensold/classicchannel/ClassicChannelScreen.kt`
- Replace `hazeEffect` with solid color background

### 2c. Visibility animations (new)

File: `tv/.../ui/material/Visibility.kt`
- Force `animateLevel = 0` when `isLowPerformance`, same as existing Android < Q path
- Content appears/disappears instantly, no fade/slide/expand transitions

### 2d. Surface focus transitions (new)

File: `tv/.../ui/material/Surface.kt`
- Skip `updateTransition`/`animateColor`/`animateDp`/`animateFloat`
- Set target values directly (instant color, shadow, scale changes on focus)

### 2e. Navigation animations (new)

File: `tv/.../ui/screen/settings/SettingsScreen.kt`
- Replace `fadeIn/fadeOut(tween(150))` with `EnterTransition.None`/`ExitTransition.None`

### 2f. Other animations (new)

| File | Animation | Behavior when low-perf |
|------|-----------|----------------------|
| `SettingsCategoriesScreen.kt` | Focus scale 1.05x | Direct scale, no animation |
| `SettingsCategoriesScreen.kt` | Infinite gradient bg | Skip infinite transition, use static gradient |
| `AppScreen.kt` | Top bar offset tween | Direct offset, no animation |
| `DashboardModuleItem.kt` | Focus scale | Direct scale, no animation |
| `DashboardFavoriteList.kt` | Carousel AnimatedContent | Skip transition, swap content directly |
| `ClassicChannelScreen.kt` | Panel slide Animatable | Direct offset, no animation |

## 3. Deletions

### Config keys and properties

Remove from `Configs.kt`:
- `KEY.UI_PERFORMANCE_MODE`
- `KEY.VIDEO_PLAYER_TUNNELING_ENABLED`
- `var uiPerformanceMode`
- `var videoPlayerTunnelingEnabled`
- References in export/import/sync maps

### Settings UI

Remove from `SettingsUiScreen.kt`:
- "性能模式" / "Performance Mode" switch item

Remove from `SettingsVideoPlayerScreen.kt`:
- "隧道模式" / "Tunneling Mode" switch item

### Player usage

Remove from `Media3VideoPlayer.kt`:
- `if (Configs.videoPlayerTunnelingEnabled) setTunnelingEnabled(true)` line

### String resources

Remove from `values/strings.xml` and `values-en/strings.xml`:
- `ui_performance_mode`, `ui_performance_mode_desc`
- `ui_player_view_tunneling_mode`, `ui_player_view_tunneling_mode_desc`

## 4. Theme.kt Change

Replace `val performanceMode = Configs.uiPerformanceMode` with `val performanceMode = DevicePerformance.isLowPerformance`. Shape logic stays identical.

## 5. ClassicChannelScreen.kt Change

Replace `val performanceMode = Configs.uiPerformanceMode` with `val performanceMode = DevicePerformance.isLowPerformance`. Blur logic stays identical.

## Out of Scope

- Runtime frame-rate monitoring
- Multi-tier performance classification
- Any refactoring of unrelated code
- Changing animation duration (only full skip/remove)
