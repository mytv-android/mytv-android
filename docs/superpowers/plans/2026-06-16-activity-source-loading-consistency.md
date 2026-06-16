# Activity Source Loading Consistency Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make IPTV channel processing identical across MainActivity, PlayerActivity, SettingsActivity, and EpgGuideActivity entry paths so hybrid web-source lines are never dropped while session-start loading remains deduplicated per live MainViewModel instance.

**Architecture:** Extract the duplicated MainViewModel/PlayerViewModel channel transformation logic into a small shared `IptvChannelProcessor` object. Both ViewModels and PlayerScreen's SP-derived startup list use this one pipeline. Tie `AppRefreshCoordinator`'s session-start dedup state to the current MainViewModel lifecycle by resetting it when the active MainViewModel is cleared.

**Tech Stack:** Kotlin, Android ViewModel, Kotlin Coroutines, Jetpack Compose state, existing `ChannelGroupList` / `ChannelLineList` models.

---

## File Structure

- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/IptvChannelProcessor.kt`
  - Owns display-time IPTV transformations: similar-channel merge, hybrid web-source injection, channel filters, EPG metadata merge.
  - Contains no ViewModel state and no Android context dependency.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
  - Replace local duplicate merge/filter/hybrid/metadata functions with `IptvChannelProcessor` calls.
  - Reset `AppRefreshCoordinator` in `onCleared()` when this instance is cleared.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt`
  - Replace local duplicate merge/filter/hybrid code with the shared processor.
  - Apply the shared pipeline in `setInitialChannelGroupList()`, `loadFullCachedChannelGroupList()`, and `refreshChannel()`.
  - Merge EPG metadata after player EPG load to match MainViewModel behavior.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt`
  - Keep startup list construction simple; the PlayerViewModel applies the display pipeline.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt`
  - Keep existing `resetSessionState()` and rely on MainViewModel lifecycle to call it.

## Constraints

- Do not compile locally, per `CLAUDE.md`.
- Do not refactor unrelated UI or settings code.
- Keep behavior minimal: only unify the already-existing transformation steps and lifecycle reset.
- Verification is static: re-read modified files and inspect imports/types/Compose side-effect keys/callback wiring.

---

### Task 1: Create shared IPTV channel processor

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/IptvChannelProcessor.kt`

- [ ] **Step 1: Write the processor object**

Create the file with this implementation:

```kotlin
package top.yogiczy.mytv.tv.ui.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.utils.ChannelUtil

object IptvChannelProcessor {
    suspend fun processForDisplay(channelGroupList: ChannelGroupList): ChannelGroupList =
        applyChannelFilters(addHybridWebViewLines(mergeSimilarChannels(channelGroupList)))

    suspend fun mergeSimilarChannels(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            if (!Configs.iptvSimilarChannelMerge) return@withContext channelGroupList

            ChannelGroupList(channelGroupList.map { group ->
                group.copy(
                    channelList = ChannelList(
                        group.channelList
                            .groupBy { channel -> channel.standardName }
                            .map { (standardName, similarChannels) ->
                                if (similarChannels.size == 1) {
                                    similarChannels.first()
                                } else {
                                    val firstChannel = similarChannels.first()
                                    val mergedLineList = similarChannels
                                        .asSequence()
                                        .flatMap { channel ->
                                            channel.lineList.asSequence().map { line ->
                                                line.copy(name = channel.name)
                                            }
                                        }
                                        .distinctBy { it.url }
                                        .toList()

                                    firstChannel.copy(
                                        name = standardName,
                                        lineList = ChannelLineList(mergedLineList),
                                    )
                                }
                            }
                    )
                )
            })
        }

    suspend fun addHybridWebViewLines(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            when (Configs.iptvHybridMode) {
                Configs.IptvHybridMode.DISABLE -> channelGroupList
                Configs.IptvHybridMode.IPTV_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            val hybridLines = ChannelUtil.getHybridWebViewLines(channel.standardName)
                            channel.copy(
                                lineList = ChannelLineList(
                                    (channel.lineList + hybridLines).distinctBy { it.url }
                                )
                            )
                        }))
                    })
                }
                Configs.IptvHybridMode.HYBRID_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            val hybridLines = ChannelUtil.getHybridWebViewLines(channel.standardName)
                            channel.copy(
                                lineList = ChannelLineList(
                                    (hybridLines + channel.lineList).distinctBy { it.url }
                                )
                            )
                        }))
                    })
                }
            }
        }

    suspend fun applyChannelFilters(groupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            ChannelGroupList(
                groupList.filter { it.name !in Configs.iptvChannelGroupHiddenList }.map { group ->
                    group.copy(
                        channelList = ChannelList(group.channelList.filter { channel ->
                            Configs.iptvChannelHiddenList.none { regex ->
                                regex.toRegex().matches(channel.name)
                            }
                        })
                    )
                }.filter { it.channelList.isNotEmpty() }
            ).withMetadata()
        }

    suspend fun mergeEpgMetadata(
        channelGroupList: ChannelGroupList,
        epgList: EpgList,
    ): ChannelGroupList = withContext(Dispatchers.Default) {
        if (epgList.all { epg -> epg.logo == null }) return@withContext channelGroupList

        ChannelGroupList(channelGroupList.map { group ->
            group.copy(channelList = ChannelList(group.channelList.map { channel ->
                channel.copy(
                    logo = epgList.match(channel, Configs.epgSourceFollowIptv)?.logo ?: channel.logo,
                )
            }))
        })
    }
}
```

- [ ] **Step 2: Static review of processor types**

Re-read `IptvChannelProcessor.kt` and verify:
- `distinctBy { it.url }` is used only on `ChannelLine` lists.
- `processForDisplay()` order is merge → hybrid → filters.
- The object imports `Configs`, `ChannelUtil`, `ChannelGroupList`, `ChannelLineList`, `ChannelList`, and `EpgList.match` exactly once.

---

### Task 2: Wire MainViewModel to shared processor

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`

- [ ] **Step 1: Replace transform pipeline calls**

In `refreshChannel()`, replace:

```kotlin
.map { mergeSimilarChannel(it) }
.map { hybridChannel(it) }
.map { groupList ->
    _uiState.value = MainUiState.Ready(
        channelGroupList = groupList,
        filteredChannelGroupList = withContext(Dispatchers.Default) {
            ChannelGroupList(groupList.filter { it.name !in Configs.iptvChannelGroupHiddenList }.map { group ->
                group.copy(
                    channelList = ChannelList(group.channelList.filter { channel ->
                        Configs.iptvChannelHiddenList.none { regex ->
                            regex.toRegex().matches(channel.name)
                        }
                    })
                )
            }.filter { it.channelList.isNotEmpty() })
                .withMetadata()
        }
    )
    groupList
}
```

with:

```kotlin
.map { IptvChannelProcessor.mergeSimilarChannels(it) }
.map { IptvChannelProcessor.addHybridWebViewLines(it) }
.map { groupList ->
    _uiState.value = MainUiState.Ready(
        channelGroupList = groupList,
        filteredChannelGroupList = IptvChannelProcessor.applyChannelFilters(groupList),
    )
    groupList
}
```

- [ ] **Step 2: Replace EPG metadata merge implementation**

Replace the body of `mergeEpgMetadata()` with:

```kotlin
private suspend fun mergeEpgMetadata() {
    val state = _uiState.value as? MainUiState.Ready ?: return
    val channelGroupList = IptvChannelProcessor.mergeEpgMetadata(
        channelGroupList = state.channelGroupList,
        epgList = state.epgList,
    )
    if (channelGroupList !== state.channelGroupList) {
        _uiState.value = state.copy(
            channelGroupList = channelGroupList,
            epgList = state.epgList,
        )
    }
}
```

- [ ] **Step 3: Remove now-local duplicate functions**

Delete these functions from `MainViewModel.kt`:

```kotlin
private suspend fun mergeSimilarChannel(channelGroupList: ChannelGroupList): ChannelGroupList = ...
private suspend fun hybridChannel(channelGroupList: ChannelGroupList) = ...
```

- [ ] **Step 4: Update imports**

Remove unused imports from `MainViewModel.kt`:

```kotlin
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.utils.ChannelUtil
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
```

Add:

```kotlin
import top.yogiczy.mytv.tv.ui.utils.IptvChannelProcessor
```

Keep `ChannelList` import because `refreshChannelFavoriteList()` still uses it indirectly in current file content only if referenced; remove it if the static check shows no remaining usage.

- [ ] **Step 5: Static review MainViewModel**

Re-read `MainViewModel.kt` and verify:
- `refreshChannel()` still persists the processed `groupList` to Room in `onEach`.
- `_uiState` is set to Ready before EPG refresh starts.
- No removed helper is referenced.
- No unused imports remain.

---

### Task 3: Wire PlayerViewModel to shared processor

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt`

- [ ] **Step 1: Apply processor to SP-derived initial list**

Replace `setInitialChannelGroupList()` with:

```kotlin
fun setInitialChannelGroupList(channelGroupList: ChannelGroupList) {
    viewModelScope.launch(Dispatchers.IO) {
        val processedGroupList = IptvChannelProcessor.processForDisplay(channelGroupList)
        _uiState.value = MainUiState.Ready(
            channelGroupList = processedGroupList,
            filteredChannelGroupList = processedGroupList,
            epgList = EpgList(),
        )
        _filteredChannelGroupList.value = processedGroupList
    }
}
```

- [ ] **Step 2: Apply processor to network refresh**

In `refreshChannel()`, replace:

```kotlin
.map { mergeSimilarChannel(it) }
.map { hybridChannel(it) }
.map { applyChannelFilters(it) }
```

with:

```kotlin
.map { IptvChannelProcessor.processForDisplay(it) }
```

- [ ] **Step 3: Apply processor to cached JSON load**

In `loadFullCachedChannelGroupList()`, replace:

```kotlin
val groupList = Globals.json.decodeFromString<ChannelGroupList>(json)
val filteredGroupList = applyChannelFilters(groupList)
```

with:

```kotlin
val groupList = Globals.json.decodeFromString<ChannelGroupList>(json)
val filteredGroupList = IptvChannelProcessor.processForDisplay(groupList)
```

- [ ] **Step 4: Merge EPG metadata after player EPG load**

In `refreshEpg()`, replace:

```kotlin
if (currentState is MainUiState.Ready) {
    _uiState.value = currentState.copy(epgList = epgList)
    log.i("加载节目单：${epgList.size}个频道")
}
```

with:

```kotlin
if (currentState is MainUiState.Ready) {
    val channelGroupList = IptvChannelProcessor.mergeEpgMetadata(
        channelGroupList = currentState.channelGroupList,
        epgList = epgList,
    )
    val filteredChannelGroupList = IptvChannelProcessor.applyChannelFilters(channelGroupList)
    _uiState.value = currentState.copy(
        channelGroupList = channelGroupList,
        filteredChannelGroupList = filteredChannelGroupList,
        epgList = epgList,
    )
    _filteredChannelGroupList.value = filteredChannelGroupList
    log.i("加载节目单：${epgList.size}个频道")
}
```

- [ ] **Step 5: Remove duplicate helper functions**

Delete these functions from `PlayerViewModel.kt`:

```kotlin
private suspend fun mergeSimilarChannel(channelGroupList: ChannelGroupList): ChannelGroupList = ...
private suspend fun hybridChannel(channelGroupList: ChannelGroupList) = ...
private fun applyChannelFilters(groupList: ChannelGroupList): ChannelGroupList = ...
```

- [ ] **Step 6: Update imports**

Remove unused imports from `PlayerViewModel.kt`:

```kotlin
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.utils.ChannelUtil
```

Add:

```kotlin
import top.yogiczy.mytv.tv.ui.utils.IptvChannelProcessor
```

Keep `ChannelGroupList.Companion.channelList` because log statements use `groupList.channelList.size`.

- [ ] **Step 7: Static review PlayerViewModel**

Re-read `PlayerViewModel.kt` and verify:
- All three player loading paths use `processForDisplay()`:
  - `setInitialChannelGroupList()`
  - `refreshChannel()`
  - `loadFullCachedChannelGroupList()`
- `refreshEpg()` updates `_filteredChannelGroupList` after metadata merge.
- No helper deleted in Step 5 is referenced.
- No unused imports remain.

---

### Task 4: Reset session dedup when MainViewModel is cleared

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
- Existing: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt`

- [ ] **Step 1: Reset coordinator in MainViewModel.onCleared()**

Replace:

```kotlin
override fun onCleared() {
    context = null
    if (instance === this) instance = null
    super.onCleared()
}
```

with:

```kotlin
override fun onCleared() {
    context = null
    if (instance === this) {
        instance = null
        AppRefreshCoordinator.resetSessionState()
    }
    super.onCleared()
}
```

- [ ] **Step 2: Static review coordinator semantics**

Re-read `AppRefreshCoordinator.kt` and verify:
- `requestInit(SessionStart)` still runs at most once while one MainViewModel instance is alive.
- `requestInit(UserReload)` still always calls `mainViewModel.init()`.
- `resetSessionState()` only resets `sessionInitialRefreshDone`.

---

### Task 5: Static verification and commit

**Files:**
- Re-read every modified file:
  - `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/IptvChannelProcessor.kt`
  - `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt`
  - `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt`
  - `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt` if touched
  - `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt` if touched

- [ ] **Step 1: Static check modified files**

Verify manually:
- No missing imports.
- No unused imports introduced by the change.
- No unresolved helper calls.
- No `@Composable` context violations.
- All coroutine calls to suspend processor functions happen inside suspend functions or `viewModelScope.launch`.
- `PlayerScreen.LaunchedEffect(initialChannelGroupList)` still calls ViewModel methods only, not suspend functions directly.

- [ ] **Step 2: Check git diff**

Run:

```bash
git diff -- tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/IptvChannelProcessor.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt
```

Expected:
- Diff only contains the shared processor extraction, ViewModel wiring, and coordinator reset.
- No unrelated UI formatting or behavior changes.

- [ ] **Step 3: Commit code changes**

Run:

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/IptvChannelProcessor.kt \
  tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/main/MainViewModel.kt \
  tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerViewModel.kt \
  tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt \
  tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/AppRefreshCoordinator.kt

git commit -m "fix(player): unify source loading across activities"
```

Expected:
- Commit succeeds after static verification.

---

## Self-Review

- Spec coverage: The plan covers consistent hybrid web-source injection, avoiding duplicate Activity loads without skipping new MainViewModel instances, player cache/SP/network paths, and static verification without local compile.
- Placeholder scan: No TBD/TODO placeholders remain.
- Type consistency: All shared calls use `IptvChannelProcessor`; `processForDisplay`, `mergeSimilarChannels`, `addHybridWebViewLines`, `applyChannelFilters`, and `mergeEpgMetadata` names are consistent across tasks.
