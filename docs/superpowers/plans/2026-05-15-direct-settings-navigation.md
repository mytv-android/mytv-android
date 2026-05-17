# PlayerActivity Quick Menu Settings → Direct Settings Navigation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When the user clicks "Settings" from PlayerActivity's quick menu (QuickOpScreen), navigate directly to the Settings screen without DashboardScreen as an intermediate visible step.

**Architecture:** The root cause is in `MainScreen.kt`'s `toDashboardScreen` lambda (invoked from LoadingScreen on app startup). When `toSettings` is true, the lambda currently calls `navigateSingleTop(Dashboard)` followed by `navigateSingleTop(Settings)` — Dashboard is added to the backstack and rendered as a visible intermediate destination. The fix removes the intermediate Dashboard navigation call and navigates directly to Settings. Dashboard is added silently to the backstack via a simple `navigate()` call in the same execution frame, so Back still lands on Dashboard.

**Tech Stack:** Jetpack Navigation Compose, Kotlin

---

## Current Flow

```
PlayerActivity QuickOpScreen Settings button
  → toSettingsScreen(null)
    → PlayerActivity.handleExit → launchMain(NAV_SETTINGS, sub)
      → MainActivity.onNewIntent → applyNavIntent → navigateToSettings(sub)
        → navController is null (app initializing) → toSettingsState = true
          → NavHost shows LoadingScreen
            → LoadingScreen LaunchedEffect(Unit) calls toDashboardScreen()
              → navController.navigateUp()                         // pop Loading
              → navController.navigateSingleTop(Dashboard)         // Dashboard ← user sees this
              → navController.navigateSingleTop(Settings)          // Settings  ← then this
              → Result: user briefly sees Dashboard before Settings
```

When `navController` IS already ready (app running in background), `MainActivity.navigateToSettings()` navigates directly to Settings — that path is fine. The bug is only in the initial loading path where `LoadingScreen` invokes `toDashboardScreen`.

## File to Modify

- **`tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt`** lines 294-300 (the `if (toSettings)` block inside the `toDashboardScreen` lambda)

---

### Task 1: Remove intermediate Dashboard navigation in LoadingScreen's toDashboardScreen callback

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt:289-308`

- [ ] **Step 1: Replace the `if (toSettings)` block**

Read `MainScreen.kt` lines 289-308. Replace the `if (toSettings)` block (lines 294-300):

```kotlin
                            if (toSettings) {
                                navController.navigateSingleTop(Screens.Dashboard.name)
                                if (toSettingsSub != null) {
                                    navController.navigateSingleTop(Screens.Settings.withArgs(toSettingsSub))
                                } else {
                                    navController.navigateSingleTop(Screens.Settings())
                                }
                                onNavRequestConsumed()
```

With:

```kotlin
                            if (toSettings) {
                                // 直接导航到设置，Dashboard 静默入栈保证 Back 键可退回
                                navController.navigate(Screens.Dashboard.name)
                                navController.navigate(
                                    if (toSettingsSub != null)
                                        Screens.Settings.withArgs(toSettingsSub)
                                    else
                                        Screens.Settings()
                                ) {
                                    launchSingleTop = true
                                }
                                onNavRequestConsumed()
```

The rest of the `toDashboardScreen` lambda (the `else if` and `else` branches, the `checkUpdate()` call) stays exactly as-is.

- [ ] **Step 2: Static verification — re-read the modified file**

Check:
- No unused imports introduced
- `navController` is available in scope (it is — defined at line 107)
- `Screens.Settings()` and `Screens.Dashboard.name` references are correct (they already exist in the file)
- `toSettingsSub: String?` is used consistently
- `launchSingleTop = true` is a valid NavOptionsBuilder property
- The `else if` and `else` branches are unmodified

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainScreen.kt
git commit -m "fix: navigate directly to Settings from PlayerActivity quick menu

Remove the intermediate navigateSingleTop(Dashboard) call in
LoadingScreen's toDashboardScreen callback when toSettings is true.
Dashboard is added silently to the backstack so Back still returns to
the home screen.

Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>"
```

---

## Self-Review

**1. Spec coverage:**
- Direct navigation to Settings from PlayerActivity quick menu → Task 1 removes intermediate Dashboard navigation
- Back still returns to Dashboard → Task 1 adds Dashboard to backstack silently via `navigate(Dashboard)`
- Only the `toSettings` branch is changed → the `else if` and `else` branches remain unmodified

**2. Placeholder scan:** No TBD, TODO, or incomplete code.

**3. Type consistency:** `toSettingsSub: String?`, all route strings via `Screens` enum are `String` type, consistent throughout.

---

## Backstack Comparison

**Before fix:**
| Action | Backstack |
|--------|-----------|
| `navigateUp()` | `[]` |
| `navigateSingleTop(Dashboard)` | `[Dashboard]` ← **visible** |
| `navigateSingleTop(Settings)` | `[Dashboard, Settings]` ← visible |

**After fix:**
| Action | Backstack |
|--------|-----------|
| `navigateUp()` | `[]` |
| `navigate(Dashboard)` | `[Dashboard]` |
| `navigate(Settings) { launchSingleTop=true }` | `[Dashboard, Settings]` ← visible |

Both `navigate()` calls execute synchronously inside the same `toDashboardScreen` lambda invocation (called from `LaunchedEffect(Unit)` with no suspension points). Compose batches the state changes and renders only the final backstack state, so Settings appears directly.
