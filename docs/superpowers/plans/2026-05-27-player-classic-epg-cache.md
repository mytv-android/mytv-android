# Player Classic EPG Cache Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restore programme information in `PlayerActivity`'s `ClassicChannelScreen` by loading existing EPG cache in the isolated player process even before the configured EPG refresh threshold.

**Architecture:** Add an explicit cache-only EPG decode path to `EpgRepository`, then route `MainViewModel.refreshEpg()` through cache-only mode when the refresh threshold blocks network refresh. The UI stays unchanged because `ClassicChannelScreen` already consumes `MainUiState.Ready.epgList` through the existing provider chain.

**Tech Stack:** Kotlin, Android ViewModel, Kotlin coroutines, `StateFlow`, kotlinx.serialization, existing file cache repository.

---

## File Structure

- Modify `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt`
  - Responsibility: expose a cache-only JSON decode method that never refreshes XML/network data.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
  - Responsibility: decide when EPG loading is cache-only, keep the current network-refresh path unchanged, and merge loaded cached EPG into `MainUiState.Ready`.
- Do not modify `ClassicChannelScreen`, Dashboard, or EPGGuide UI files.
- Do not add local Gradle test/build commands. `CLAUDE.md` says not to compile locally, so verification is static self-check plus `git diff --check`.

---

### Task 1: Add Cache-Only EPG Decode

**Files:**
- Modify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt:48-68`

- [ ] **Step 1: Inspect the current EPG repository methods**

Use the Read tool on `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt` and confirm these imports already exist:

```kotlin
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import top.yogiczy.mytv.core.data.utils.Globals
```

Expected: all three imports are already present, so this task should not add imports.

- [ ] **Step 2: Add the cache-only method**

Insert this method immediately after `getEpgList(noCache: Boolean)`:

```kotlin
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun getCachedEpgListOrNull(): EpgList? = withContext(Dispatchers.Default) {
        val stream = getCacheInputStream() ?: return@withContext null
        runCatching {
            stream.use { Globals.json.decodeFromStream<EpgList>(it) }
        }.onSuccess { epgList ->
            log.i("加载节目单缓存（${source.name}）：${epgList.size}个频道，${epgList.sumOf { it.programmeList.size }}个节目")
        }.onFailure { ex ->
            log.e("加载节目单缓存（${source.name}）失败", ex)
        }.getOrNull()
    }
```

Expected: the method compiles by using existing imports and the protected `getCacheInputStream()` inherited from `FileCacheRepository`.

- [ ] **Step 3: Static-check the repository change**

Use the Read tool on `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt` and verify:

```text
- The new method is inside `class EpgRepository`, not inside `companion object` or `EpgXmlRepository`.
- The method returns `EpgList?`.
- The method calls `getCacheInputStream()` and does not call `getOrRefreshInputStream()`.
- The method does not call `refreshAsStream()`.
- The method catches decode failures with `runCatching` and returns null through `getOrNull()`.
```

Expected: every item is true.

---

### Task 2: Route Refresh-Threshold Loads Through Cache-Only Mode

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt:215-292`

- [ ] **Step 1: Replace `refreshSingleEpg` with a cache-aware version**

Replace the existing `refreshSingleEpg` function with this implementation:

```kotlin
    private suspend fun refreshSingleEpg(
        epgSource: EpgSource,
        filteredChannels: Set<String>,
        cacheOnly: Boolean = false,
    ): EpgList =
        flow {
            val repository = EpgRepository(epgSource)
            val sourceEpgList = if (cacheOnly) {
                repository.getCachedEpgListOrNull() ?: EpgList()
            } else {
                repository.getEpgList(Configs.epgRefreshTimeThreshold < 0)
            }
            emit(
                EpgList(
                    sourceEpgList.filter { epg ->
                        epg.id in filteredChannels || epg.channelList.any { it in filteredChannels }
                    }
                )
            )
        }.retryWhen { e, attempt ->
            if (cacheOnly) return@retryWhen false
            if (attempt >= Configs.networkRetryCount) return@retryWhen false
            if (e !is HttpException) return@retryWhen false
            delay(Configs.networkRetryInterval)
            true
        }
            .catch {
                emit(EpgList())
                if (!cacheOnly) {
                    Snackbar.show(
                        context?.getString(R.string.ui_iptv_channel_epg_failed) ?: "",
                        type = SnackbarType.ERROR
                    )
                }
            }
            .first()
```

Expected: network retry and Snackbar behavior remain unchanged when `cacheOnly` is false; cache-only mode does not retry and does not show a network failure Snackbar.

- [ ] **Step 2: Replace the threshold early return in `refreshEpg`**

In `refreshEpg`, remove this block:

```kotlin
        if (Configs.epgRefreshTimeThreshold >= 0 && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < Configs.epgRefreshTimeThreshold) {
            val threshold = Configs.epgRefreshTimeThreshold.toString().padStart(2, '0') + ":00"
            log.i("当前时间未到${threshold}，不获取节目单")
            return
        }
```

Insert this block after the `state !is MainUiState.Ready` check:

```kotlin
        val refreshThreshold = Configs.epgRefreshTimeThreshold
        val cacheOnly = refreshThreshold >= 0 &&
            Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < refreshThreshold
        if (cacheOnly) {
            val threshold = refreshThreshold.toString().padStart(2, '0') + ":00"
            log.i("当前时间未到${threshold}，不刷新节目单，仅读取缓存")
        }
```

Expected: `refreshEpg()` still exits when EPG is disabled or state is not ready, but it no longer exits solely because the refresh threshold has not been reached.

- [ ] **Step 3: Pass `cacheOnly` into all EPG source loads**

In the `Configs.epgSourceLoadAll` branch, replace this line:

```kotlin
                mergedEpgList = EpgList.merge(mergedEpgList, refreshSingleEpg(epgSourceItem, filteredChannels))
```

with:

```kotlin
                mergedEpgList = EpgList.merge(mergedEpgList, refreshSingleEpg(epgSourceItem, filteredChannels, cacheOnly))
```

In the single-source branch, replace this line:

```kotlin
            refreshSingleEpg(epgSource, filteredChannels)
```

with:

```kotlin
            refreshSingleEpg(epgSource, filteredChannels, cacheOnly)
```

Expected: every call to `refreshSingleEpg` passes the computed `cacheOnly` value.

- [ ] **Step 4: Static-check the ViewModel change**

Use the Read tool on `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt` and verify:

```text
- `refreshEpg()` still begins with `if (!Configs.epgEnable) return`.
- `val state = _uiState.value` and `if (state !is MainUiState.Ready) return` occur before channel filtering.
- `cacheOnly` is true only when the threshold is non-negative and current hour is below that threshold.
- `EpgList.clearCache()` is still called before matching/filtering cached or refreshed EPG data.
- `Configs.epgSourceFollowIptv`, `Configs.epgSourceLoadAll`, and `Configs.epgSourceCurrent` selection behavior is unchanged.
- `_uiState.value = currentState.copy(epgList = epgList)` remains the final successful merge path.
- No UI files were edited.
```

Expected: every item is true.

---

### Task 3: Verify and Commit the Bugfix

**Files:**
- Verify: `core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt`
- Verify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`

- [ ] **Step 1: Run whitespace/conflict-marker verification**

Run:

```powershell
git diff --check
```

Expected: no output and exit code 0.

- [ ] **Step 2: Inspect the final diff**

Run:

```powershell
git diff -- "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt"
```

Expected: the diff shows only the cache-only repository method and the `MainViewModel` cache-only routing changes from Tasks 1 and 2.

- [ ] **Step 3: Apply the static Android/Kotlin checklist**

Read both modified files and verify:

```text
- No missing imports were introduced.
- No unused imports were introduced.
- No type mismatch exists between `getCachedEpgListOrNull(): EpgList?` and `repository.getCachedEpgListOrNull() ?: EpgList()`.
- No Compose-only APIs are called outside composable context.
- No coroutine call is made from a non-suspend context.
- Cache-only mode cannot call `refreshAsStream()` or trigger XML/network fetch.
- Refresh-allowed mode still calls `repository.getEpgList(Configs.epgRefreshTimeThreshold < 0)`.
```

Expected: every item is true.

- [ ] **Step 4: Commit only the bugfix files**

Run:

```powershell
git add "core/data/src/main/java/top/yogiczy/mytv/core/data/repositories/epg/EpgRepository.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt" && git commit -m @'
fix: load cached EPG in player before refresh threshold

Allow the isolated player process to populate MainUiState from existing EPG cache when the refresh threshold blocks network refresh, restoring ClassicChannelScreen programme data without UI changes.

Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>
'@ && git status --short
```

Expected: commit succeeds, and `git status --short` shows no staged Kotlin changes. It may still show pre-existing unrelated untracked `.superpowers/...` files; do not stage those.

---

## Static Regression Scenarios

Check these scenarios by reading the final code paths:

```text
Scenario A: Player process starts before threshold, EPG cache exists.
- `cacheOnly` is true.
- `refreshSingleEpg(..., cacheOnly = true)` calls `getCachedEpgListOrNull()`.
- Cached EPG is filtered and merged into `MainUiState.Ready.epgList`.
- `ClassicChannelScreen` receives the non-empty EPG through the existing provider.

Scenario B: Player process starts before threshold, EPG cache is missing or invalid.
- `cacheOnly` is true.
- `getCachedEpgListOrNull()` returns null.
- `refreshSingleEpg` returns an empty `EpgList` without retrying network refresh.
- Channel loading remains non-blocking.

Scenario C: App starts after threshold.
- `cacheOnly` is false.
- Existing `getEpgList(Configs.epgRefreshTimeThreshold < 0)` behavior is used.
- Retry and Snackbar behavior remain unchanged.

Scenario D: Startup-refresh setting is negative.
- `cacheOnly` is false.
- `getEpgList(true)` still forces refresh as before.
```

---

## Self-Review

- Spec coverage: the plan implements cache-only loading before threshold, preserves non-blocking empty-cache behavior, avoids UI changes, and keeps the existing final `Ready.epgList` merge path.
- Placeholder scan: no placeholder markers or deferred implementation steps are present.
- Type consistency: `getCachedEpgListOrNull(): EpgList?` is consumed as nullable and converted to `EpgList()` only in cache-only mode; `cacheOnly` is a Boolean threaded through all `refreshSingleEpg` calls.
