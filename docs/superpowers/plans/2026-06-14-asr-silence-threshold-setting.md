# ASR Silence Threshold Setting Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add user-configurable ASR sentence break silence threshold setting (0.1s-2.0s, default 0.65s) affecting both streaming ASR and VAD modes.

**Architecture:** Add a new config item `videoPlayerASRSilenceThresholdMs` stored via SpState, expose it in the ASR settings UI with a slider, and apply it to both `SherpaOnnxStreamingASREngine` (EndpointRule rule2) and `VadDetector` (minSilenceDuration) when they are instantiated.

**Tech Stack:** Kotlin, Jetpack Compose, SharedPreferences (via SpState), Sherpa-ONNX

---

## File Structure

**Modified Files:**
1. `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt` - Add config key, property, and Partial support
2. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt` - Read config in buildRecognizerConfig()
3. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt` - Pass config to VadDetector constructor
4. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt` - Pass config to VadDetector constructor
5. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt` - Pass config to VadDetector constructor
6. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt` - Add UI slider
7. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt` - Wire config to settings screen
8. `tv/src/main/res/values/strings.xml` - Add Chinese strings
9. `tv/src/main/res/values-en/strings.xml` - Add English strings

---

## Task 1: Add Config Key and Property

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

- [ ] **Step 1: Add KEY enum entry**

Open `Configs.kt`, find the `enum class KEY` definition. Locate `VIDEO_PLAYER_ASR_LEAD_TIME_MS` (around line 368) and add the new key right after it:

```kotlin
        VIDEO_PLAYER_ASR_LEAD_TIME_MS,

        /** ASR 断句静音阈值（毫秒） */
        VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS,
```

- [ ] **Step 2: Add property definition**

Find the property `videoPlayerASRLeadTimeMs` (around line 993-997). Add the new property right after it:

```kotlin
    var videoPlayerASRSilenceThresholdMs by SpState.int(
        KEY.VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS.name,
        650
    )
```

- [ ] **Step 3: Verify no compilation errors**

Read the file back and check:
- KEY enum contains exactly one `VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS`
- Property `videoPlayerASRSilenceThresholdMs` is defined with default value 650
- No syntax errors

Run: No build needed (follow project rule), just verify via Read tool.

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
git commit -m "feat(config): add ASR silence threshold setting

Add videoPlayerASRSilenceThresholdMs config (100-2000ms, default 650ms)
for controlling sentence break silence duration in streaming ASR and VAD."
```

---

## Task 2: Add Partial Support for Config Import/Export

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

- [ ] **Step 1: Add field to Partial data class**

Find the `@Serializable @Immutable data class Partial` definition (around line 1550). Locate the `videoPlayerASRLeadTimeMs` field and add the new field right after it:

```kotlin
        val videoPlayerASRLeadTimeMs: Int? = null,
        val videoPlayerASRSilenceThresholdMs: Int? = null,
```

- [ ] **Step 2: Add to update() method**

Find the `update(configs: Partial)` method. Locate where `videoPlayerASRLeadTimeMs` is handled (around line 1428) and add:

```kotlin
        configs.videoPlayerASRSilenceThresholdMs?.let { 
            videoPlayerASRSilenceThresholdMs = it.coerceIn(100, 2_000) 
        }
```

- [ ] **Step 3: Add to partial() method**

Find the `partial()` method that returns a Partial. Locate where `videoPlayerASRLeadTimeMs` is set (around line 1307) and add:

```kotlin
            videoPlayerASRLeadTimeMs = videoPlayerASRLeadTimeMs,
            videoPlayerASRSilenceThresholdMs = videoPlayerASRSilenceThresholdMs,
```

- [ ] **Step 4: Verify via Read**

Read the file and check:
- Partial data class has the new field
- update() method coerces value to 100-2000 range
- partial() method includes the new field

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
git commit -m "feat(config): add Partial support for ASR silence threshold

Enable import/export of videoPlayerASRSilenceThresholdMs with
range validation (100-2000ms)."
```

---

## Task 3: Apply Config to Streaming ASR Engine

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt:124-216`

- [ ] **Step 1: Read config and apply to EndpointRule**

In `buildRecognizerConfig()` method, find the `EndpointConfig` initialization (around line 202-212). Before the `return OnlineRecognizerConfig(` statement, add:

```kotlin
        val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f

        return OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
            modelConfig = modelConfig,
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(false, 1.5f, 0.0f),
                rule2 = EndpointRule(true, silenceThresholdSec, 0.0f),
                rule3 = EndpointRule(false, 0.0f, 15.0f),
            ),
```

Replace the existing `endpointConfig` parameter with the version above that reads from `silenceThresholdSec`.

- [ ] **Step 2: Verify via Read**

Read `SherpaOnnxStreamingASREngine.kt` lines 200-216 and confirm:
- `silenceThresholdSec` is calculated from `Configs.videoPlayerASRSilenceThresholdMs`
- rule2 uses `silenceThresholdSec` instead of hardcoded `0.65f`
- rule1 and rule3 remain unchanged
- Import for `Configs` is present

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt
git commit -m "feat(asr): apply silence threshold config to streaming ASR

Read videoPlayerASRSilenceThresholdMs and apply to EndpointRule rule2,
replacing hardcoded 0.65s with user-configurable value."
```

---

## Task 4: Apply Config to VAD in IjkVideoPlayer

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt:223`

- [ ] **Step 1: Pass config to VadDetector constructor**

Find line 223 where `VadDetector()` is instantiated. Replace:

```kotlin
                val vad = VadDetector()
```

with:

```kotlin
                val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
                val vad = VadDetector(minSilenceDuration = silenceThresholdSec)
```

- [ ] **Step 2: Verify via Read**

Read `IjkVideoPlayer.kt` lines 220-228 and confirm:
- `silenceThresholdSec` is calculated
- `VadDetector` receives `minSilenceDuration` parameter
- Import for `Configs` exists (should already be there)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt
git commit -m "feat(asr): apply silence threshold config to VAD in IjkVideoPlayer

Pass user-configured silence threshold to VadDetector constructor."
```

---

## Task 5: Apply Config to VAD in Media3VideoPlayer

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt:151`

- [ ] **Step 1: Pass config to VadDetector constructor**

Find line 151 where `VadDetector()` is instantiated. Replace:

```kotlin
                                        val vad = VadDetector()
```

with:

```kotlin
                                        val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
                                        val vad = VadDetector(minSilenceDuration = silenceThresholdSec)
```

- [ ] **Step 2: Verify via Read**

Read `Media3VideoPlayer.kt` lines 148-156 and confirm:
- `silenceThresholdSec` calculation is present
- `VadDetector` constructor receives the parameter
- No compilation errors (types match)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt
git commit -m "feat(asr): apply silence threshold config to VAD in Media3VideoPlayer

Pass user-configured silence threshold to VadDetector constructor."
```

---

## Task 6: Apply Config to VAD in VLCVideoPlayer

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt:204`

- [ ] **Step 1: Pass config to VadDetector constructor**

Find line 204 where `VadDetector()` is instantiated. Replace:

```kotlin
                val vad = VadDetector()
```

with:

```kotlin
                val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
                val vad = VadDetector(minSilenceDuration = silenceThresholdSec)
```

- [ ] **Step 2: Verify via Read**

Read `VLCVideoPlayer.kt` lines 201-209 and confirm:
- Config is read and converted to seconds
- Constructor call includes parameter
- No syntax errors

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt
git commit -m "feat(asr): apply silence threshold config to VAD in VLCVideoPlayer

Pass user-configured silence threshold to VadDetector constructor."
```

---

## Task 7: Add Chinese String Resources

**Files:**
- Modify: `tv/src/main/res/values/strings.xml`

- [ ] **Step 1: Add string entries**

Find the ASR-related strings section (search for `ui_player_view_asr`). Add these three entries after the existing ASR strings:

```xml
    <!-- ASR 断句静音阈值 -->
    <string name="ui_player_view_asr_silence_threshold">断句静音阈值</string>
    <string name="ui_player_view_asr_silence_threshold_value">当前值: %.2f 秒</string>
    <string name="ui_player_view_asr_silence_threshold_desc">说话后静音多久触发断句。值越小断句越灵敏，但可能在短停顿时切断；值越大字幕更连贯，但停顿后断句延迟更长。</string>
```

- [ ] **Step 2: Verify via Read**

Read the added section and confirm:
- Three strings added: threshold, threshold_value, threshold_desc
- Format specifier `%.2f` is correct for float formatting
- XML syntax is valid (no unclosed tags)

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/res/values/strings.xml
git commit -m "feat(i18n): add Chinese strings for ASR silence threshold

Add ui_player_view_asr_silence_threshold strings for silence
threshold setting UI."
```

---

## Task 8: Add English String Resources

**Files:**
- Modify: `tv/src/main/res/values-en/strings.xml`

- [ ] **Step 1: Add English translations**

Find the ASR-related strings section. Add these entries:

```xml
    <string name="ui_player_view_asr_silence_threshold">Silence threshold</string>
    <string name="ui_player_view_asr_silence_threshold_value">Current: %.2f sec</string>
    <string name="ui_player_view_asr_silence_threshold_desc">How long of silence triggers sentence break after speech. Lower values make it more sensitive but may break on short pauses; higher values keep subtitles flowing but delay breaks after pauses.</string>
```

- [ ] **Step 2: Verify via Read**

Read the added section and confirm:
- String keys match the Chinese version exactly
- Format specifier `%.2f` is present
- English grammar is correct

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/res/values-en/strings.xml
git commit -m "feat(i18n): add English strings for ASR silence threshold

Add English translations for silence threshold setting UI."
```

---
## Task 9: Add UI Slider to Settings Screen

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt`

- [ ] **Step 1: Add function parameters**

Find the function signature `fun SettingsVideoPlayerASRScreen(` (around line 41-54). Add two new parameters after `onLeadTimeMsChanged`:

```kotlin
    leadTimeMsProvider: () -> Int = { 500 },
    onLeadTimeMsChanged: (Int) -> Unit = {},
    silenceThresholdMsProvider: () -> Int = { 650 },
    onSilenceThresholdMsChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
```

- [ ] **Step 2: Read silenceThresholdMs value**

After the line `val leadTimeMs = leadTimeMsProvider().coerceIn(0, 10_000)` (around line 58), add:

```kotlin
    val silenceThresholdMs = silenceThresholdMsProvider().coerceIn(100, 2_000)
```

- [ ] **Step 3: Add slider UI component**

Find the item block for "领先字幕提前量" (lead time slider, around line 168-203). Right after that entire `item { Column { ... } }` block, add:

```kotlin
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.ui_player_view_asr_silence_threshold),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.ui_player_view_asr_silence_threshold_value,
                        silenceThresholdMs / 1000f,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.ui_player_view_asr_silence_threshold_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    first = 100f,
                    current = silenceThresholdMs.toFloat(),
                    last = 2_000f,
                    modifier = Modifier.fillMaxWidth(),
                    onProcessUpdate = { value ->
                        val rounded = (value / 50f).roundToInt() * 50
                        onSilenceThresholdMsChanged(rounded.coerceIn(100, 2_000))
                    },
                )
            }
        }
```

- [ ] **Step 4: Verify via Read**

Read `SettingsVideoPlayerASRScreen.kt` and confirm:
- Function signature includes the two new parameters
- `silenceThresholdMs` is read from provider
- New slider item is added after the lead time slider
- String resources are referenced correctly
- Slider range is 100-2000, step is 50

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt
git commit -m "feat(ui): add silence threshold slider to ASR settings

Add UI slider for configuring ASR silence threshold (100-2000ms,
step 50ms) with formatted display and description text."
```

---

## Task 10: Wire Config to Settings Screen

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`

- [ ] **Step 1: Add config callbacks to SettingsVideoPlayerASRScreen call**

Find the `composable(SettingsSubCategories.VIDEO_PLAYER_ASR.name)` block (around line 684-716). Locate the line with `onLeadTimeMsChanged = { Configs.videoPlayerASRLeadTimeMs = it },` (around line 715) and add right after it:

```kotlin
                        leadTimeMsProvider = { Configs.videoPlayerASRLeadTimeMs },
                        onLeadTimeMsChanged = { Configs.videoPlayerASRLeadTimeMs = it },
                        silenceThresholdMsProvider = { Configs.videoPlayerASRSilenceThresholdMs },
                        onSilenceThresholdMsChanged = { Configs.videoPlayerASRSilenceThresholdMs = it },
                        onBackPressed = onBackPressedFromSubScreen,
```

- [ ] **Step 2: Verify via Read**

Read `SettingsScreen.kt` lines 710-720 and confirm:
- Both new provider and changed callbacks are added
- They read/write to `Configs.videoPlayerASRSilenceThresholdMs`
- Parameter order matches the function signature in SettingsVideoPlayerASRScreen

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt
git commit -m "feat(settings): wire silence threshold config to settings UI

Connect Configs.videoPlayerASRSilenceThresholdMs to the ASR
settings screen slider."
```

---

## Task 11: Static Error Check

**Files:**
- Read: All modified files

- [ ] **Step 1: Check Configs.kt**

Read `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt` and verify:
- `KEY` enum contains exactly one `VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS`
- Property `videoPlayerASRSilenceThresholdMs` is defined with default 650
- `Partial` data class has `videoPlayerASRSilenceThresholdMs: Int? = null`
- `update()` method includes coerceIn(100, 2_000) validation
- `partial()` method includes the field

Expected: All checks pass, no compilation errors.

- [ ] **Step 2: Check SherpaOnnxStreamingASREngine.kt**

Read `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt` lines 200-216 and verify:
- `silenceThresholdSec` is calculated as `Configs.videoPlayerASRSilenceThresholdMs / 1000f`
- rule2 uses `silenceThresholdSec`
- rule1 = `EndpointRule(false, 1.5f, 0.0f)` (unchanged)
- rule3 = `EndpointRule(false, 0.0f, 15.0f)` (unchanged)
- Import statement `import top.yogiczy.mytv.tv.ui.utils.Configs` exists

Expected: Config is correctly read and applied.

- [ ] **Step 3: Check VadDetector usage in player files**

Read these three files and verify each has the config applied:
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt` line 223
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt` line 151
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt` line 204

Each should have:
```kotlin
val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
val vad = VadDetector(minSilenceDuration = silenceThresholdSec)
```

Expected: All three files pass config to VadDetector.

- [ ] **Step 4: Check string resources**

Read `tv/src/main/res/values/strings.xml` and `tv/src/main/res/values-en/strings.xml`, verify:
- Both have `ui_player_view_asr_silence_threshold` (label)
- Both have `ui_player_view_asr_silence_threshold_value` with `%.2f` format specifier
- Both have `ui_player_view_asr_silence_threshold_desc` (description)
- String keys match exactly between Chinese and English

Expected: All strings present, format specifiers correct.

- [ ] **Step 5: Check UI integration**

Read `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt` and verify:
- Function signature has `silenceThresholdMsProvider` and `onSilenceThresholdMsChanged` parameters
- `silenceThresholdMs` value is read and coerced to 100-2000 range
- Slider component exists with correct range (100-2000), step (50)
- String resources are referenced correctly
- `onProcessUpdate` rounds to nearest 50 and coerces to range

Read `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt` and verify:
- Config callbacks are passed to SettingsVideoPlayerASRScreen
- Both provider and onChange callbacks reference `Configs.videoPlayerASRSilenceThresholdMs`

Expected: UI is correctly wired to config.

- [ ] **Step 6: Final consistency check**

Verify no mismatches:
- Config property is named `videoPlayerASRSilenceThresholdMs` everywhere (no typos)
- Unit conversion is always `/ 1000f` (milliseconds to seconds)
- Range is always 100-2000 ms
- Step is always 50 ms
- Default is always 650 ms

Expected: All references consistent.

---

## Task 12: Final Commit

**Files:**
- All previously modified files

- [ ] **Step 1: Review all changes**

Run `git status` to see all modified files.

Expected output should include:
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/SherpaOnnxStreamingASREngine.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`
- `tv/src/main/res/values/strings.xml`
- `tv/src/main/res/values-en/strings.xml`
- `docs/superpowers/specs/2026-06-14-asr-silence-threshold-setting-design.md`
- `docs/superpowers/plans/2026-06-14-asr-silence-threshold-setting.md`

- [ ] **Step 2: Verify all commits are done**

Run `git log --oneline -15` to see recent commits.

Expected: You should see individual commits for each task (config, streaming ASR, VAD in each player, strings, UI, wiring).

If any changes are uncommitted, commit them now with appropriate messages.

---

## Plan Complete

All tasks are defined with exact code, file paths, and verification steps. The implementation adds a user-configurable ASR silence threshold setting that applies to both streaming ASR (EndpointRule rule2) and VAD mode (minSilenceDuration), with a settings UI slider for adjustment.

**Next:** Choose execution approach (subagent-driven or inline execution).
