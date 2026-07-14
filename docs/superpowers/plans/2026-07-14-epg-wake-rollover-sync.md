# EPG Wake Rollover Sync Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Recheck daily EPG synchronization when either app process resumes after TV standby, while preserving the existing 30-minute foreground fallback and preventing cache-only loads from suppressing the day's real refresh.

**Architecture:** Add one pure rollover predicate shared by both ViewModels. Each ViewModel exposes an idempotent `checkEpgRollover()` used by both its polling job and Activity `onResume()`, and tracks whether a normal EPG load—not a pre-threshold cache-only load—completed that day.

**Tech Stack:** Kotlin/JVM, Android AppCompat lifecycle, Kotlin Coroutines, StateFlow, JUnit4.

## Global Constraints

- Work only on the current `dev` branch; do not create or switch branches or worktrees.
- Do not compile the project or run Gradle locally, per `CLAUDE.md`.
- Preserve TDD edit order by adding the pure JVM regression test before production code; record expected RED/GREEN outcomes without claiming execution.
- Keep changes limited to EPG rollover policy, the two EPG ViewModels, the two Activity resume hooks, and their JVM test.
- Do not add `AlarmManager`, `WorkManager`, receivers, settings, strings, or cross-process synchronization.
- Preserve existing repository cache expiration, retry, Snackbar, UI update, and Room persistence behavior.
- Re-read every modified source file and statically check imports, signatures, coroutine cancellation, caller wiring, and unused declarations before committing.

## File Structure

- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/EpgRolloverPolicy.kt`: pure predicate for deciding whether a process should start a daily EPG refresh.
- Create `tv/src/test/java/top/yogiczy/mytv/tv/ui/screen/EpgRolloverPolicyTest.kt`: JVM regression coverage for date, threshold, readiness, and in-flight gating.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`: reuse the policy from polling and resume, and only mark a normal successful EPG load complete.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt`: mirror the same behavior in the `:player` process.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt`: invoke the main-process check from `onResume()`.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt`: invoke the player-process check from `onResume()` after refreshing cross-process settings.

---

### Task 1: Pure Rollover Decision

**Files:**
- Create: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screen/EpgRolloverPolicyTest.kt`
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/EpgRolloverPolicy.kt`

**Interfaces:**
- Consumes: EPG enabled/readiness flags, current job state, last completed date, current date, configured threshold, and current hour.
- Produces: `shouldRefreshEpgForRollover(...): Boolean` for both ViewModels.

- [ ] **Step 1: Add the failing JVM regression tests**

```kotlin
package top.yogiczy.mytv.tv.ui.screen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpgRolloverPolicyTest {
    @Test
    fun refreshesAfterDateChangesAndThresholdIsReached() {
        assertTrue(
            shouldRefreshEpgForRollover(
                epgEnabled = true,
                uiReady = true,
                refreshInProgress = false,
                lastCompletedDate = "2026-07-13",
                currentDate = "2026-07-14",
                refreshThresholdHour = 2,
                currentHour = 8,
            ),
        )
    }

    @Test
    fun waitsUntilThresholdAndIgnoresStartupOnlyMode() {
        assertFalse(
            shouldRefreshEpgForRollover(true, true, false, "2026-07-13", "2026-07-14", 2, 1),
        )
        assertFalse(
            shouldRefreshEpgForRollover(true, true, false, "2026-07-13", "2026-07-14", -1, 8),
        )
    }

    @Test
    fun skipsSameDayDisabledUnreadyAndActiveRefreshes() {
        assertFalse(
            shouldRefreshEpgForRollover(true, true, false, "2026-07-14", "2026-07-14", 2, 8),
        )
        assertFalse(
            shouldRefreshEpgForRollover(false, true, false, "2026-07-13", "2026-07-14", 2, 8),
        )
        assertFalse(
            shouldRefreshEpgForRollover(true, false, false, "2026-07-13", "2026-07-14", 2, 8),
        )
        assertFalse(
            shouldRefreshEpgForRollover(true, true, true, "2026-07-13", "2026-07-14", 2, 8),
        )
    }
}
```

- [ ] **Step 2: Record the expected RED result without running Gradle locally**

CI command: `./gradlew :tv:testOriginalDebugUnitTest --tests "top.yogiczy.mytv.tv.ui.screen.EpgRolloverPolicyTest"`

Expected before implementation: compilation fails because `shouldRefreshEpgForRollover` is unresolved.

- [ ] **Step 3: Add the minimal pure implementation**

```kotlin
package top.yogiczy.mytv.tv.ui.screen

internal fun shouldRefreshEpgForRollover(
    epgEnabled: Boolean,
    uiReady: Boolean,
    refreshInProgress: Boolean,
    lastCompletedDate: String?,
    currentDate: String,
    refreshThresholdHour: Int,
    currentHour: Int,
): Boolean = epgEnabled &&
    uiReady &&
    !refreshInProgress &&
    refreshThresholdHour >= 0 &&
    currentHour >= refreshThresholdHour &&
    lastCompletedDate != currentDate
```

- [ ] **Step 4: Record the expected GREEN result and statically inspect both files**

CI command: `./gradlew :tv:testOriginalDebugUnitTest --tests "top.yogiczy.mytv.tv.ui.screen.EpgRolloverPolicyTest"`

Expected after implementation: all three tests pass.

- [ ] **Step 5: Commit the isolated policy and test**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/EpgRolloverPolicy.kt tv/src/test/java/top/yogiczy/mytv/tv/ui/screen/EpgRolloverPolicyTest.kt
git commit -m "test(epg): define rollover refresh policy"
```

### Task 2: Resume Hooks and Reliable Completion Tracking

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt:51-84,235-344`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt:48-77,202-290`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt:17-26,205-215`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt:30-40,148-164`

**Interfaces:**
- Consumes: `shouldRefreshEpgForRollover(...)` from Task 1, existing `Configs`, `MainUiState`, EPG repositories, and ViewModel singleton references.
- Produces: public `MainViewModel.checkEpgRollover()` and `PlayerViewModel.checkEpgRollover()` lifecycle entry points.

- [ ] **Step 1: Replace duplicated polling conditions with an idempotent ViewModel entry point**

In each ViewModel, keep the date helper and make the polling loop call:

```kotlin
fun checkEpgRollover() {
    val today = todayDateString()
    val threshold = Configs.epgRefreshTimeThreshold
    if (!shouldRefreshEpgForRollover(
            epgEnabled = Configs.epgEnable,
            uiReady = _uiState.value is MainUiState.Ready,
            refreshInProgress = _epgJob?.isActive == true,
            lastCompletedDate = lastEpgRefreshDate,
            currentDate = today,
            refreshThresholdHour = threshold,
            currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        )
    ) return

    // MainViewModel: launch refreshEpg() followed by mergeEpgMetadata().
    // PlayerViewModel: call the existing refreshEpg(), which owns its Job.
}
```

For `MainViewModel`, assign `_epgJob = viewModelScope.launch { refreshEpg(); mergeEpgMetadata() }`. For `PlayerViewModel`, call `refreshEpg()` because that method already cancels/assigns `_epgJob`.

The polling bodies become only:

```kotlin
while (true) {
    checkEpgRollover()
    delay(30 * 60 * 1000)
}
```

- [ ] **Step 2: Track whether a source load completed instead of treating failure as an empty success**

Add a private result holder in each ViewModel:

```kotlin
private data class EpgLoadResult(
    val epgList: EpgList,
    val completed: Boolean,
)
```

Change `refreshSingleEpg` / `loadSingleEpg` to return `EpgLoadResult`. A repository return uses `completed = true`, even when channel filtering yields an empty list. Existing caught failures return `EpgLoadResult(EpgList(), completed = false)` and retain current logging/Snackbar behavior. Cancellation continues to throw.

When loading all sources, OR each result's `completed` flag while merging its list. In single-source mode, use that result directly.

- [ ] **Step 3: Mark the day only after a non-cache-only normal load completes**

Replace unconditional date assignment with:

```kotlin
if (!cacheOnly && epgLoadCompleted) {
    lastEpgRefreshDate = todayDateString()
}
```

Do this in both ViewModels after the selected source load(s) finish. Do not write the date before launching rollover work. Preserve all current UI and Room updates.

- [ ] **Step 4: Wire Activity resume callbacks**

Import `MainViewModel` in `MainActivity` and append this to `onResume()`:

```kotlin
MainViewModel.instance?.checkEpgRollover()
```

In `PlayerActivity.onResume()`, after `SpStateRegistry.refreshAll()` and settings refresh, append:

```kotlin
PlayerViewModel.instance?.checkEpgRollover()
```

Do not instantiate a ViewModel from either Activity callback.

- [ ] **Step 5: Perform the required static error check**

Re-read all six modified/created Kotlin files and verify:

- both Activity imports resolve to the correct ViewModel classes;
- both public methods are callable from their Activity packages;
- `refreshEpg()` call style matches each ViewModel (`suspend` in Main, Job-owning in Player);
- `EpgLoadResult` is used consistently in single- and multi-source branches;
- cancellation is rethrown and failures remain retryable;
- cache-only paths never update `lastEpgRefreshDate`;
- no unused imports or variables were introduced.

Do not run Gradle locally. CI command for later verification:

`./gradlew :tv:testOriginalDebugUnitTest --tests "top.yogiczy.mytv.tv.ui.screen.EpgRolloverPolicyTest"`

- [ ] **Step 6: Commit the runtime integration**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt
git commit -m "fix(epg): refresh daily data after wake"
```
