# ASR Subtitle Latency Tuning Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reduce streaming ASR subtitle finalization delay and add a user-adjustable lead time for experimental SourceTap subtitles.

**Architecture:** Keep the ASR pipeline intact. Add one persisted `Configs` integer for the experimental lead time, surface it as a slider on the existing ASR settings page, use it only in `VideoPlayer`'s gated PTS lookup, and tune sherpa-onnx streaming endpoint thresholds in place.

**Tech Stack:** Android Kotlin, Jetpack Compose settings UI, existing `SpState`/`Configs` settings store, Media3 subtitle cue flow, sherpa-onnx `OnlineRecognizerConfig`.

---

## File Structure

- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
  - Add `VIDEO_PLAYER_ASR_LEAD_TIME_MS` key.
  - Add `videoPlayerASRLeadTimeMs` persisted setting with default `500`.
  - Add the setting to `toPartial()`, `fromPartial()`, and `Partial` for config import/export/sync.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt`
  - Add provider/callback parameters for lead time.
  - Add a slider section below the experimental leading subtitle toggle.
  - Clamp and round slider values to 0..10000ms in 100ms steps.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`
  - Wire ASR screen lead-time provider/callback to `Configs.videoPlayerASRLeadTimeMs`.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`
  - Use `currentPosition + Configs.videoPlayerASRLeadTimeMs` only when `asrUseGatedDisplay` is true.
  - Query original and translation stores with the same lead-adjusted PTS.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt`
  - Tune endpoint rules: rule1 1.5s, rule2 0.65s, rule3 unchanged 15s.
- Modify `tv/src/main/res/values/strings.xml`
  - Add Chinese strings for the lead-time setting.
- Modify `tv/src/main/res/values-en/strings.xml`
  - Add English strings for the lead-time setting.

No new source files are required. Do not change ASR model definitions, translation engines, VAD detector, or media-source tapping architecture.

---

### Task 1: Add persisted ASR lead-time config

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

- [ ] **Step 1: Inspect the current ASR config block**

Read `Configs.kt` around the existing ASR keys and properties:

```powershell
# Do not compile. Use file reads/searches only.
# Inspect around enum KEY entries:
# tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt:340-365
# Inspect around ASR properties:
# tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt:957-986
```

Expected: you see `VIDEO_PLAYER_REAL_TIME_ASR`, `VIDEO_PLAYER_ASR_MODEL`, translation keys, and `VIDEO_PLAYER_ASR_MODE` in `KEY`; you see `videoPlayerRealTimeASR`, `videoPlayerASRModel`, translation settings, and `videoPlayerASRMode` properties.

- [ ] **Step 2: Add the config key**

In `Configs.KEY`, insert the new key after `VIDEO_PLAYER_ASR_MODE`:

```kotlin
        /** 播放器 ASR 模式 (OFF / RENDERER_ONLY / SOURCE_TAP_PREFERRED) */
        VIDEO_PLAYER_ASR_MODE,

        /** 播放器 ASR 领先字幕显示提前量（毫秒） */
        VIDEO_PLAYER_ASR_LEAD_TIME_MS,
```

- [ ] **Step 3: Add the persisted property**

Near `videoPlayerASRMode`, add:

```kotlin
    /** 播放器 ASR 领先字幕显示提前量（毫秒） */
    var videoPlayerASRLeadTimeMs by SpState.int(
        KEY.VIDEO_PLAYER_ASR_LEAD_TIME_MS.name,
        500,
    )
```

If `SpState.int` is not available, inspect nearby usages of numeric `SpState` delegates in the same file and use the existing integer delegate form with the same default value. Keep the property type as `Int`.

- [ ] **Step 4: Add the value to `toPartial()`**

In the `Partial(...)` construction around the video-player fields, add the new field after `videoPlayerBufferTime = videoPlayerBufferTime,` or after nearby ASR fields if they exist there:

```kotlin
            videoPlayerBufferTime = videoPlayerBufferTime,
            videoPlayerASRLeadTimeMs = videoPlayerASRLeadTimeMs,
            videoPlayerDisplayMode = videoPlayerDisplayMode,
```

- [ ] **Step 5: Add the value to `fromPartial()`**

In `fromPartial(configs: Partial)`, add the assignment near the matching video-player settings:

```kotlin
        configs.videoPlayerBufferTime?.let { videoPlayerBufferTime = it }
        configs.videoPlayerASRLeadTimeMs?.let { videoPlayerASRLeadTimeMs = it.coerceIn(0, 10_000) }
        configs.videoPlayerDisplayMode?.let { videoPlayerDisplayMode = it }
```

Use `coerceIn(0, 10_000)` here so imported/synced config cannot persist a value outside the UI range.

- [ ] **Step 6: Add the field to `Partial`**

In `data class Partial`, add the nullable field near `videoPlayerBufferTime`:

```kotlin
        val videoPlayerBufferTime: Long? = null,
        val videoPlayerASRLeadTimeMs: Int? = null,
        val videoPlayerDisplayMode: VideoPlayerDisplayMode? = null,
```

- [ ] **Step 7: Static-check this config change**

Re-read `Configs.kt` and verify:

```text
- KEY contains VIDEO_PLAYER_ASR_LEAD_TIME_MS exactly once.
- Property is named videoPlayerASRLeadTimeMs exactly.
- Property default is 500.
- fromPartial clamps to 0..10000.
- Partial type is Int?, matching the property type.
- toPartial/fromPartial/Partial use the same field name.
```

Expected: no missing property, no spelling mismatch, no unit mismatch.

- [ ] **Step 8: Commit Task 1**

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt"
git commit -m @'
feat: add ASR subtitle lead time setting

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
'@
```

---

### Task 2: Add ASR settings slider UI

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`
- Modify: `tv/src/main/res/values/strings.xml`
- Modify: `tv/src/main/res/values-en/strings.xml`

- [ ] **Step 1: Add localized strings**

In `tv/src/main/res/values/strings.xml`, near the other ASR strings, add:

```xml
    <string name="ui_player_view_asr_lead_time">领先字幕提前量</string>
    <string name="ui_player_view_asr_lead_time_desc">仅影响实验性领先字幕，设置字幕相对播放进度提前显示的时间</string>
    <string name="ui_player_view_asr_lead_time_value">%d ms</string>
```

In `tv/src/main/res/values-en/strings.xml`, near the other ASR strings, add:

```xml
    <string name="ui_player_view_asr_lead_time">Leading subtitle lead time</string>
    <string name="ui_player_view_asr_lead_time_desc">Only affects experimental leading subtitles; shifts subtitle lookup ahead of playback position</string>
    <string name="ui_player_view_asr_lead_time_value">%d ms</string>
```

- [ ] **Step 2: Add imports to ASR settings screen**

In `SettingsVideoPlayerASRScreen.kt`, add the imports needed for a slider section:

```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import top.yogiczy.mytv.tv.ui.material.Slider
import kotlin.math.roundToInt
```

Do not add duplicate imports if any of these already exist.

- [ ] **Step 3: Extend the composable parameters**

Update `SettingsVideoPlayerASRScreen` parameters to include lead-time provider/callback after ASR mode parameters:

```kotlin
    asrModeProvider: () -> Configs.ASRMode = { Configs.ASRMode.RENDERER_ONLY },
    onASRModeChanged: (Configs.ASRMode) -> Unit = {},
    leadTimeMsProvider: () -> Int = { 500 },
    onLeadTimeMsChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
```

- [ ] **Step 4: Read lead time state at the top of the composable**

After `val asrMode = asrModeProvider()`, add:

```kotlin
    val leadTimeMs = leadTimeMsProvider().coerceIn(0, 10_000)
```

- [ ] **Step 5: Add the slider item below the experimental leading subtitle toggle**

After the existing item whose headline is `"实验性领先字幕（HLS）"`, add this item:

```kotlin
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.ui_player_view_asr_lead_time_value,
                        leadTimeMs,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.ui_player_view_asr_lead_time_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    first = 0f,
                    current = leadTimeMs.toFloat(),
                    last = 10_000f,
                    modifier = Modifier.fillMaxWidth(),
                    onProcessUpdate = { value ->
                        val rounded = (value / 100f).roundToInt() * 100
                        onLeadTimeMsChanged(rounded.coerceIn(0, 10_000))
                    },
                )
            }
        }
```

This follows the existing subtitle settings slider style while keeping the control inside the ASR settings page.

- [ ] **Step 6: Wire the setting in `SettingsScreen.kt`**

In the `SettingsVideoPlayerASRScreen(` call, after `onASRModeChanged = { Configs.videoPlayerASRMode = it },`, add:

```kotlin
                        leadTimeMsProvider = { Configs.videoPlayerASRLeadTimeMs },
                        onLeadTimeMsChanged = { Configs.videoPlayerASRLeadTimeMs = it },
```

- [ ] **Step 7: Static-check UI wiring**

Re-read the modified files and verify:

```text
- SettingsVideoPlayerASRScreen preview still compiles conceptually because new parameters have defaults.
- SettingsScreen passes both leadTimeMsProvider and onLeadTimeMsChanged.
- Slider writes Int milliseconds, not seconds or microseconds.
- The displayed value uses R.string.ui_player_view_asr_lead_time_value.
- No new route or SettingsSubCategories entry was added; this is an inline ASR setting.
- Imports are used and not duplicated.
```

Expected: the setting is visible in the ASR settings page and changing it updates `Configs.videoPlayerASRLeadTimeMs` immediately.

- [ ] **Step 8: Commit Task 2**

```powershell
git add `
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt" `
  "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt" `
  "tv/src/main/res/values/strings.xml" `
  "tv/src/main/res/values-en/strings.xml"
git commit -m @'
feat: add ASR lead time slider

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
'@
```

---

### Task 3: Apply lead time to gated PTS subtitle lookup

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`

- [ ] **Step 1: Inspect the current gated lookup**

Read `VideoPlayer.kt:86-104`. Current logic should look like this:

```kotlin
        val asrText = if (asrUseGatedDisplay) {
            val original = ptsStore.query(currentPosition * 1000L)
            val translation = translationStore.query(currentPosition * 1000L)
            if (original != null && translation != null) "$original\n$translation"
            else original
        } else {
            lastASRText
        }
```

- [ ] **Step 2: Replace lookup position with lead-adjusted PTS**

Replace only the `asrUseGatedDisplay` branch with:

```kotlin
        val asrText = if (asrUseGatedDisplay) {
            val queryPositionMs = currentPosition + Configs.videoPlayerASRLeadTimeMs
            val queryPtsUs = queryPositionMs * 1000L
            val original = ptsStore.query(queryPtsUs)
            val translation = translationStore.query(queryPtsUs)
            if (original != null && translation != null) "$original\n$translation"
            else original
        } else {
            lastASRText
        }
```

`VideoPlayer.kt` already imports `Configs`, so no new import should be needed.

- [ ] **Step 3: Static-check the units and scope**

Re-read `VideoPlayer.kt` and verify:

```text
- currentPosition is still treated as milliseconds.
- videoPlayerASRLeadTimeMs is added before multiplying by 1000L.
- ptsStore and translationStore use the same queryPtsUs.
- The else branch still uses lastASRText unchanged.
- No behavior changes when asrUseGatedDisplay is false.
- If Configs.videoPlayerASRLeadTimeMs is 0, the code is equivalent to the old behavior.
```

Expected: lead time affects only SourceTap/gated display.

- [ ] **Step 4: Commit Task 3**

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt"
git commit -m @'
feat: apply ASR lead time to gated subtitles

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
'@
```

---

### Task 4: Tune streaming ASR endpoint thresholds

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt`

- [ ] **Step 1: Inspect current endpoint config**

Read `SherpaOnnxStreamingASREngine.kt:201-214`. Current endpoint config should use:

```kotlin
                rule1 = EndpointRule(false, 2.0f, 0.0f),
                rule2 = EndpointRule(true, 1.0f, 0.0f),
                rule3 = EndpointRule(false, 0.0f, 15.0f),
```

- [ ] **Step 2: Change only rule1 and rule2**

Replace the endpoint rules with:

```kotlin
            endpointConfig = EndpointConfig(
                // rule1: 静音 N s 立即闭合（说话还没开始也算）
                rule1 = EndpointRule(false, 1.5f, 0.0f),
                // rule2: 检测到语音后，静音 N s 闭合
                rule2 = EndpointRule(true, 0.65f, 0.0f),
                // rule3: 一句话最长 N s 强制闭合
                rule3 = EndpointRule(false, 0.0f, 15.0f),
            ),
```

Do not change `enableEndpoint`, `decodingMethod`, model configs, or thread counts.

- [ ] **Step 3: Static-check endpoint scope**

Re-read the file and verify:

```text
- rule1 is 1.5f.
- rule2 is 0.65f.
- rule3 remains 15.0f.
- Only SherpaOnnxStreamingASREngine.kt changed in this task.
- Offline ASR and VadDetector thresholds remain unchanged.
```

Expected: only streaming OnlineRecognizer endpoint behavior changes.

- [ ] **Step 4: Commit Task 4**

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt"
git commit -m @'
fix: shorten streaming ASR endpoint silence

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
'@
```

---

### Task 5: Final static review and implementation summary

**Files:**
- Review: all files modified by Tasks 1-4.

- [ ] **Step 1: Confirm git diff since the plan started**

Run:

```powershell
git status --short
```

Expected after per-task commits: clean working tree. If there are uncommitted changes, inspect them before proceeding.

- [ ] **Step 2: Re-read modified Kotlin files**

Re-read these files:

```text
tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt
```

Check:

```text
- No missing imports or unused imports introduced by the changes.
- No @Composable context violations.
- Slider callback writes Int milliseconds and clamps to 0..10000.
- Config name matches across KEY/property/toPartial/fromPartial/Partial/UI.
- PTS query uses milliseconds + lead, then converts to microseconds.
- Endpoint threshold comments still match values.
```

Expected: static review passes.

- [ ] **Step 3: Re-read modified string resources**

Re-read:

```text
tv/src/main/res/values/strings.xml
tv/src/main/res/values-en/strings.xml
```

Check:

```text
- The three new string names exist in both files.
- Format placeholder is `%d ms` in both files.
- No duplicate string name exists in the same XML file.
```

Expected: resource names are consistent.

- [ ] **Step 4: Do not compile locally**

Per repository instruction, do not run Gradle or local compile commands. Verification is the static read-through above.

- [ ] **Step 5: Report completion**

Final response should include:

```text
- Endpoint thresholds changed: rule1 2.0s -> 1.5s, rule2 1.0s -> 0.65s, rule3 unchanged.
- New setting: ASR lead time, 0..10000ms, default 500ms, 100ms UI rounding.
- Lead time applies only to asrUseGatedDisplay / experimental SourceTap path.
- Translation strategy unchanged.
- Static checks performed; local compile skipped per project instruction.
- Commit hashes for each implementation commit.
```

If any static check fails, do not claim completion. Fix the issue in a new commit, then repeat Task 5.
