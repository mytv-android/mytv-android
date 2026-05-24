# Voice Control Multi-Activity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make XiaJie voice control switch channels seamlessly in PlayerActivity without Activity restart, using SP-based keyword delivery.

**Architecture:** SharJeckOpenService writes voice keyword to SP instead of always launching MainActivity. PlayerActivity reads it in onResume and passes it through PlayerScreen → MainContent, which calls changeCurrentChannel() for seamless switching. MainActivity also reads SP in onResume as secondary source. Fallback to current intent-based launch when no Activity is foreground.

**Tech Stack:** Kotlin, Jetpack Compose, cross-process SharedPreferences (existing ContentProvider mechanism)

---

### Task 1: Add `voiceKeyword` SP property to Configs

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

- [ ] **Step 1: Add the property**

Add after the `classicPanelLastSelectedGroupName` property (around line 1068):

```kotlin
    /** 语音控制关键词（跨进程传递，用于夏杰语音切台） */
    var voiceKeyword: String?
        get() = SP.getString("voice_keyword", null)
        set(value) { if (value != null) SP.putString("voice_keyword", value) else SP.remove("voice_keyword") }
```

- [ ] **Step 2: Verify no compile errors**

Re-read the file around the insertion point to confirm correct placement and syntax.

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
git commit -m "feat: add voiceKeyword SP property for cross-process voice control"
```

---

### Task 2: Modify SharJeckOpenService to use SP-based delivery

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/SharJeckOpen.kt`

- [ ] **Step 1: Add foreground Activity detection to SharJeckOpenUtils**

Add this function inside `object SharJeckOpenUtils`, after `startAISpeech`:

```kotlin
    fun getForegroundActivityClass(context: Context): Class<*>? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val topActivity = am?.appTasks?.firstOrNull()?.taskInfo?.topActivity
        return when (topActivity?.className) {
            PlayerActivity::class.java.name -> PlayerActivity::class.java
            MainActivity::class.java.name -> MainActivity::class.java
            else -> null
        }
    }
```

Also add the missing imports at the top of the file (after existing imports):

```kotlin
import android.app.ActivityManager
import top.yogiczy.mytv.tv.ui.utils.Configs
```

- [ ] **Step 2: Rewrite the voice command handler in SharJeckOpenService.onStartCommand**

Replace the block inside `SharJeckOpenConstant.AI_OPEN_ACTION_LIVE -> { ... }` (lines 127-138) with:

```kotlin
                        SharJeckOpenConstant.AI_OPEN_ACTION_LIVE -> {
                            if (data != null) {
                                val command = data.getString("common")
                                val keyword = data.getString("keyword")

                                Log.i("receive : $command, $keyword")
                                if (!TextUtils.isEmpty(command) && !TextUtils.isEmpty(keyword)) {
                                    Configs.voiceKeyword = keyword

                                    val fgClass = SharJeckOpenUtils.getForegroundActivityClass(applicationContext)
                                    if (fgClass == null) {
                                        // No app Activity in foreground — launch MainActivity as fallback
                                        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                            putExtra("voice_keyword", keyword)
                                        }
                                        startActivity(launchIntent)
                                    }
                                    // If PlayerActivity or MainActivity is foreground, they will
                                    // read voiceKeyword from SP in their onResume() triggered
                                    // by the Service's lifecycle.
                                }
                            }
                        }
```

- [ ] **Step 3: Verify no compile errors**

Re-read the file. Check:
- `ActivityManager` and `Configs` imports are present
- `PlayerActivity` and `MainActivity` are referenced (they're in the same package, no import needed)
- All braces match

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/SharJeckOpen.kt
git commit -m "feat: SharJeckOpenService delivers voice keyword via SP with foreground detection"
```

---

### Task 3: Add voice keyword handling to PlayerActivity

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt`

- [ ] **Step 1: Add voiceKeywordState field and import**

Add import at the top (with existing imports):

```kotlin
import androidx.compose.runtime.mutableStateOf
```

Add field inside `class PlayerActivity`, after the class declaration (line 46):

```kotlin
    private val voiceKeywordState = mutableStateOf<String?>(null)
```

- [ ] **Step 2: Read voice keyword in onResume**

Replace the existing `onResume()` method (lines 140-144):

```kotlin
    override fun onResume() {
        super.onResume()
        SP.invalidateRemoteCache()
        SettingsViewModel.instance?.refresh()
        Configs.voiceKeyword?.let {
            voiceKeywordState.value = it
            Configs.voiceKeyword = null
        }
    }
```

- [ ] **Step 3: Pass voice keyword to PlayerScreen**

Replace the `PlayerScreen(` call in `setContent` (lines 87-100). The new call passes the voice keyword parameters:

```kotlin
                    PlayerScreen(
                        voiceKeyword = voiceKeywordState.value,
                        onVoiceKeywordConsumed = { voiceKeywordState.value = null },
                        onExitToHome = { target ->
```

- [ ] **Step 4: Add Configs import**

Add this import at the top if not already present:

```kotlin
import top.yogiczy.mytv.tv.ui.utils.Configs
```

- [ ] **Step 5: Verify no compile errors**

Re-read the entire file. Check:
- `mutableStateOf` import
- `Configs` import
- `voiceKeywordState` is declared as a field
- `onResume()` reads and clears the keyword
- `PlayerScreen` call receives `voiceKeyword` and `onVoiceKeywordConsumed`

- [ ] **Step 6: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/PlayerActivity.kt
git commit -m "feat: PlayerActivity reads voice keyword from SP for seamless channel switching"
```

---

### Task 4: Forward voice keyword through PlayerScreen to MainContent

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt`

- [ ] **Step 1: Add parameters to PlayerScreen**

Add these two parameters to `PlayerScreen` function signature (after `onExitToHome`, around line 42):

```kotlin
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
```

- [ ] **Step 2: Pass them to MainContent**

Find the `MainContent(` call (around line 84) and add these two parameters:

```kotlin
        voiceKeyword = voiceKeyword,
        onVoiceKeywordConsumed = onVoiceKeywordConsumed,
```

Add them after the existing `modifier = Modifier.fillMaxSize(),` line.

- [ ] **Step 3: Verify no compile errors**

Re-read the file. Check that both the function signature and the `MainContent` call have the new parameters.

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/player/PlayerScreen.kt
git commit -m "feat: forward voice keyword through PlayerScreen to MainContent"
```

---

### Task 5: Handle voice keyword in MainContent

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContent.kt`

- [ ] **Step 1: Add SnackbarType import**

Add after the existing `import top.yogiczy.mytv.tv.ui.material.Snackbar` (line 41):

```kotlin
import top.yogiczy.mytv.tv.ui.material.SnackbarType
```

- [ ] **Step 2: Add parameters to MainContent**

Add these two parameters to the `MainContent` function signature (after `onBackPressed`, around line 100):

```kotlin
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
```

- [ ] **Step 3: Add LaunchedEffect for voice keyword matching**

Add this `LaunchedEffect` block right after the `LaunchedEffect(uiState)` block that loads the initial channel (after line 167, before `val channelNumberSelectState = ...`):

```kotlin
    LaunchedEffect(voiceKeyword, uiState) {
        if (voiceKeyword != null && uiState is MainUiState.Ready) {
            val channelList = filteredChannelGroupListProvider().channelList
            if (channelList.isNotEmpty()) {
                val matchChannel = channelList.firstOrNull {
                    it.name.equals(voiceKeyword, ignoreCase = true) ||
                    it.standardName.equals(voiceKeyword, ignoreCase = true)
                } ?: channelList.firstOrNull {
                    it.name.contains(voiceKeyword, ignoreCase = true) ||
                    it.standardName.contains(voiceKeyword, ignoreCase = true)
                }

                if (matchChannel != null) {
                    mainContentState.changeCurrentChannel(matchChannel)
                    Snackbar.show("已为您切换至：${matchChannel.name}")
                } else {
                    Snackbar.show("未找到频道：$voiceKeyword", type = SnackbarType.ERROR)
                }
                onVoiceKeywordConsumed()
            }
        }
    }
```

- [ ] **Step 4: Verify no compile errors**

Re-read the file around the changes. Check:
- `SnackbarType` import present
- Parameters added to function signature
- `LaunchedEffect` uses `mainContentState` (declared earlier at line 122) and `filteredChannelGroupListProvider` (parameter)
- All braces balanced

- [ ] **Step 5: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/main/components/MainContent.kt
git commit -m "feat: MainContent handles voice keyword for seamless channel switching"
```

---

### Task 6: Add SP-based keyword delivery to MainActivity

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt`

- [ ] **Step 1: Add Configs import**

Add import (if not already present):

```kotlin
import top.yogiczy.mytv.tv.ui.utils.Configs
```

- [ ] **Step 2: Read voice keyword from SP in onResume**

Replace the existing `onResume()` method (lines 176-182):

```kotlin
    override fun onResume() {
        super.onResume()
        HttpServer.startService(applicationContext)
        sharJeckOpenService?.let{
            startService(it)
        }
        Configs.voiceKeyword?.let {
            voiceKeywordState.value = it
            Configs.voiceKeyword = null
        }
    }
```

- [ ] **Step 3: Verify no compile errors**

Re-read the file. Check:
- `Configs` import present
- `voiceKeywordState` already exists (line 34)
- `onResume()` reads keyword after existing service restart logic

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/MainActivity.kt
git commit -m "feat: MainActivity reads voice keyword from SP in onResume"
```

---

### Task 7: Static error check

**Files:**
- All modified files from Tasks 1-6

- [ ] **Step 1: Re-read all modified files and verify**

Read each file in full and check:
- `Configs.kt`: `voiceKeyword` property with getter/setter, `SP` import exists
- `SharJeckOpen.kt`: `ActivityManager` import, `Configs` import, `getForegroundActivityClass()` method, modified `AI_OPEN_ACTION_LIVE` handler
- `PlayerActivity.kt`: `mutableStateOf` import, `Configs` import, `voiceKeywordState` field, `onResume()` reads keyword, `PlayerScreen` call passes keyword
- `PlayerScreen.kt`: `voiceKeyword` + `onVoiceKeywordConsumed` params, passes to `MainContent`
- `MainContent.kt`: `SnackbarType` import, `voiceKeyword` + `onVoiceKeywordConsumed` params, `LaunchedEffect` block
- `MainActivity.kt`: `Configs` import, `onResume()` reads keyword

- [ ] **Step 2: Commit final state if any fixes were needed**

```bash
git add -A
git commit -m "fix: resolve static errors in voice control multi-activity changes"
```
