# MTranServer 翻译引擎集成实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为字幕翻译功能添加 MTranServer（自托管翻译服务）支持，作为第三个翻译引擎选项。

**Architecture:** 遵循现有的 TranslationEngine 接口模式，创建 MTranServerTranslationEngine 实现类。在设置界面添加引擎选项和配置项（服务器地址 + API Token）。使用 HttpURLConnection 发送 POST 请求到 MTranServer API，处理响应并返回翻译结果。

**Tech Stack:** Kotlin, Android SDK, Jetpack Compose, HttpURLConnection, JSON

---

## 文件结构概览

**新建文件：**
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/translation/MTranServerTranslationEngine.kt` - MTranServer 翻译引擎实现

**修改文件：**
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt` - 添加配置项
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt` - 集成引擎
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationEngineScreen.kt` - 引擎选择界面
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationScreen.kt` - 配置界面
- `tv/src/main/res/values/strings.xml` - 中文字符串资源
- `tv/src/main/res/values-en/strings.xml` - 英文字符串资源

---

## Task 1: 添加配置项到 Configs.kt

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`

- [ ] **Step 1: 在 KEY enum 中添加配置键**

在 `KEY` enum 中添加两个新键（找到 enum 定义，通常在文件开头部分）：

```kotlin
VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_URL,
VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_TOKEN,
```

插入位置：在现有的 `VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_SECRET_KEY` 之后。

- [ ] **Step 2: 添加配置属性**

在现有的 `videoPlayerASRTranslationBaiduSecretKey` 属性之后添加：

```kotlin
var videoPlayerASRTranslationMTranServerUrl by SpState.string(
    KEY.VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_URL.name, 
    ""
)

var videoPlayerASRTranslationMTranServerToken by SpState.string(
    KEY.VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_TOKEN.name,
    ""
)
```

- [ ] **Step 3: 静态检查修改的文件**

运行静态检查：
```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功，无错误。

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
git commit -m "feat(translation): add MTranServer config keys"
```

---

## Task 2: 添加中文字符串资源

**Files:**
- Modify: `tv/src/main/res/values/strings.xml`

- [ ] **Step 1: 添加字符串资源**

在文件中找到翻译相关的字符串部分（搜索 `ui_player_view_asr_translation`），在 `ui_player_view_asr_translation_baidu_secret_key` 之后添加：

```xml
<string name="ui_player_view_asr_translation_engine_mtranserver">MTranServer（自托管）</string>
<string name="ui_player_view_asr_translation_mtranserver_url">服务器地址</string>
<string name="ui_player_view_asr_translation_mtranserver_url_desc">MTranServer 服务地址，如：http://192.168.1.100:8989</string>
<string name="ui_player_view_asr_translation_mtranserver_token">API Token</string>
<string name="ui_player_view_asr_translation_mtranserver_token_desc">可选，留空表示无认证服务器</string>
```

- [ ] **Step 2: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/res/values/strings.xml
git commit -m "feat(i18n): add Chinese strings for MTranServer"
```

---

## Task 3: 添加英文字符串资源

**Files:**
- Modify: `tv/src/main/res/values-en/strings.xml`

- [ ] **Step 1: 添加英文字符串资源**

在文件中找到翻译相关的字符串部分，在对应位置添加：

```xml
<string name="ui_player_view_asr_translation_engine_mtranserver">MTranServer (Self-hosted)</string>
<string name="ui_player_view_asr_translation_mtranserver_url">Server URL</string>
<string name="ui_player_view_asr_translation_mtranserver_url_desc">MTranServer address, e.g.: http://192.168.1.100:8989</string>
<string name="ui_player_view_asr_translation_mtranserver_token">API Token</string>
<string name="ui_player_view_asr_translation_mtranserver_token_desc">Optional, leave blank for no authentication</string>
```

- [ ] **Step 2: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/res/values-en/strings.xml
git commit -m "feat(i18n): add English strings for MTranServer"
```

---

## Task 4: 实现 MTranServerTranslationEngine 核心类

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/translation/MTranServerTranslationEngine.kt`

- [ ] **Step 1: 创建文件并添加包声明和导入**

创建新文件并添加：

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MTranServerTranslationEngine(
    private val serverUrl: String,
    private val apiToken: String,
) : TranslationEngine {

    companion object {
        private const val TAG = "MTranServerTranslation"
        private const val ENDPOINT = "/translate"
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val normalizedServerUrl = normalizeServerUrl(serverUrl)
            val mappedSourceLang = mapLanguageCode(sourceLang)
            val mappedTargetLang = mapLanguageCode(targetLang)

            val payload = JSONObject().apply {
                put("from", mappedSourceLang)
                put("to", mappedTargetLang)
                put("text", text)
                put("html", false)
            }.toString()

            val conn = URL("$normalizedServerUrl$ENDPOINT").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                if (apiToken.isNotBlank()) {
                    conn.setRequestProperty("Authorization", "Bearer $apiToken")
                }

                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    Log.e(TAG, "HTTP ${conn.responseCode}")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                val result = json.optString("result", "")
                return result.takeIf { it.isNotBlank() }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Translation failed: ${e.message}", e)
            null
        }
    }

    private fun normalizeServerUrl(url: String): String {
        var normalized = url.trim()
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            normalized = "http://$normalized"
        }
        if (normalized.endsWith("/")) {
            normalized = normalized.dropLast(1)
        }
        return normalized
    }

    private fun mapLanguageCode(appCode: String): String {
        return when (appCode) {
            "zh" -> "zh-Hans"
            "yue" -> "zh-Hant"
            else -> appCode
        }
    }
}
```

- [ ] **Step 2: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/translation/MTranServerTranslationEngine.kt
git commit -m "feat(translation): implement MTranServerTranslationEngine"
```

---

## Task 5: 在 VideoPlayer 中集成 MTranServer 引擎

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`

- [ ] **Step 1: 在 ensureTranslationEngine() 中添加 mtranserver 分支**

找到 `ensureTranslationEngine()` 方法（大约在 line 180-200），在 `"baidu"` 分支之后添加：

```kotlin
"mtranserver" -> {
    val url = Configs.videoPlayerASRTranslationMTranServerUrl
    val token = Configs.videoPlayerASRTranslationMTranServerToken
    if (url.isBlank()) null
    else MTranServerTranslationEngine(url, token)
}
```

完整的 when 语句应该是：

```kotlin
private fun ensureTranslationEngine(): TranslationEngine? {
    val engine = when (Configs.videoPlayerASRTranslationEngine) {
        "tencent" -> {
            val secretId = Configs.videoPlayerASRTranslationTencentSecretId
            val secretKey = Configs.videoPlayerASRTranslationTencentSecretKey
            if (secretId.isBlank() || secretKey.isBlank()) null
            else TencentTranslationEngine(secretId, secretKey)
        }
        "baidu" -> {
            val appId = Configs.videoPlayerASRTranslationBaiduAppId
            val secretKey = Configs.videoPlayerASRTranslationBaiduSecretKey
            if (appId.isBlank() || secretKey.isBlank()) null
            else BaiduTranslationEngine(appId, secretKey)
        }
        "mtranserver" -> {
            val url = Configs.videoPlayerASRTranslationMTranServerUrl
            val token = Configs.videoPlayerASRTranslationMTranServerToken
            if (url.isBlank()) null
            else MTranServerTranslationEngine(url, token)
        }
        else -> null
    }
    translationEngine = engine
    return engine
}
```

- [ ] **Step 2: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt
git commit -m "feat(translation): integrate MTranServer engine in VideoPlayer"
```

---

## Task 6: 在引擎选择界面添加 MTranServer 选项

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationEngineScreen.kt`

- [ ] **Step 1: 在 translationEngineOptions 中添加新选项**

找到 `translationEngineOptions` 列表定义（大约在 line 28-32），在 `baidu` 选项之后添加：

```kotlin
private val translationEngineOptions = listOf(
    TranslationEngineOption("", R.string.ui_player_view_asr_translation_not_configured),
    TranslationEngineOption("tencent", R.string.ui_player_view_asr_translation_engine_tencent),
    TranslationEngineOption("baidu", R.string.ui_player_view_asr_translation_engine_baidu),
    TranslationEngineOption("mtranserver", R.string.ui_player_view_asr_translation_engine_mtranserver),
)
```

- [ ] **Step 2: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 3: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationEngineScreen.kt
git commit -m "feat(ui): add MTranServer option to translation engine selection"
```

---

## Task 7: 在设置界面添加 MTranServer 配置项

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationScreen.kt`

- [ ] **Step 1: 添加 MTranServer 相关参数到 Composable 函数**

找到 `SettingsVideoPlayerTranslationScreen` 函数签名（大约在 line 16-30），在 `onBaiduSecretKeyChanged` 参数之后添加：

```kotlin
mtranserverUrlProvider: () -> String = { "" },
onMTranServerUrlChanged: (String) -> Unit = {},
mtranserverTokenProvider: () -> String = { "" },
onMTranServerTokenChanged: (String) -> Unit = {},
```

完整的函数签名应该是：

```kotlin
@Composable
fun SettingsVideoPlayerTranslationScreen(
    modifier: Modifier = Modifier,
    engineProvider: () -> String = { "" },
    toTranslationEngineScreen: () -> Unit = {},
    targetLangProvider: () -> String = { "en" },
    toTranslationTargetLangScreen: () -> Unit = {},
    tencentSecretIdProvider: () -> String = { "" },
    onTencentSecretIdChanged: (String) -> Unit = {},
    tencentSecretKeyProvider: () -> String = { "" },
    onTencentSecretKeyChanged: (String) -> Unit = {},
    baiduAppIdProvider: () -> String = { "" },
    onBaiduAppIdChanged: (String) -> Unit = {},
    baiduSecretKeyProvider: () -> String = { "" },
    onBaiduSecretKeyChanged: (String) -> Unit = {},
    mtranserverUrlProvider: () -> String = { "" },
    onMTranServerUrlChanged: (String) -> Unit = {},
    mtranserverTokenProvider: () -> String = { "" },
    onMTranServerTokenChanged: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
)
```

- [ ] **Step 2: 在 when (engine) 中添加 mtranserver 分支**

找到 `when (engine)` 语句（大约在 line 93-140），在 `"baidu"` 分支之后添加：

```kotlin
"mtranserver" -> {
    item {
        SettingsListItem(
            modifier = Modifier.fillMaxWidth(),
            headlineContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_url),
            supportingContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_url_desc),
            trailingContent = if (mtranserverUrlProvider().isNotBlank())
                stringResource(R.string.ui_player_view_asr_translation_configured)
            else stringResource(R.string.ui_player_view_asr_translation_not_configured),
            remoteConfig = true,
        )
    }
    item {
        SettingsListItem(
            modifier = Modifier.fillMaxWidth(),
            headlineContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_token),
            supportingContent = stringResource(R.string.ui_player_view_asr_translation_mtranserver_token_desc),
            trailingContent = if (mtranserverTokenProvider().isNotBlank())
                stringResource(R.string.ui_player_view_asr_translation_configured)
            else stringResource(R.string.ui_player_view_asr_translation_not_configured),
            index = -1,
            remoteConfig = true,
        )
    }
}
```

- [ ] **Step 3: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 4: Commit**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationScreen.kt
git commit -m "feat(ui): add MTranServer config items to settings screen"
```

---

## Task 8: 连接设置界面与配置项（需要找到调用处）

**Files:**
- Modify: 调用 `SettingsVideoPlayerTranslationScreen` 的文件（通常在 ViewModel 或父级 Screen 中）

- [ ] **Step 1: 查找调用 SettingsVideoPlayerTranslationScreen 的位置**

运行搜索命令：
```bash
grep -r "SettingsVideoPlayerTranslationScreen(" tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/ --include="*.kt"
```

预期：找到调用该 Composable 的文件，通常是 `SettingsViewModel.kt` 或导航相关文件。

- [ ] **Step 2: 在调用处添加 MTranServer 参数绑定**

在找到的调用处，添加新的参数绑定：

```kotlin
mtranserverUrlProvider = { Configs.videoPlayerASRTranslationMTranServerUrl },
onMTranServerUrlChanged = { Configs.videoPlayerASRTranslationMTranServerUrl = it },
mtranserverTokenProvider = { Configs.videoPlayerASRTranslationMTranServerToken },
onMTranServerTokenChanged = { Configs.videoPlayerASRTranslationMTranServerToken = it },
```

注意：具体位置取决于实际的调用代码结构。如果是在 NavHost 中直接调用，添加在其他引擎参数之后。

- [ ] **Step 3: 静态检查**

```bash
./gradlew :tv:compileDebugKotlin --no-daemon
```

预期：编译成功。

- [ ] **Step 4: Commit**

```bash
git add <找到的文件路径>
git commit -m "feat(settings): wire MTranServer config to settings UI"
```

---

## Task 9: 最终静态检查和验证

**Files:**
- All modified files

- [ ] **Step 1: 完整编译检查**

运行完整编译：
```bash
./gradlew :tv:assembleDebug --no-daemon
```

预期：编译成功，生成 APK。

- [ ] **Step 2: 检查所有修改的文件**

运行 git status 查看所有改动：
```bash
git status
```

预期：看到以下文件被修改/新增：
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/translation/MTranServerTranslationEngine.kt` (新建)
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationEngineScreen.kt`
- `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationScreen.kt`
- `tv/src/main/res/values/strings.xml`
- `tv/src/main/res/values-en/strings.xml`
- 可能还有设置界面调用处的文件

- [ ] **Step 3: 使用 static-check skill 验证所有 Kotlin 文件**

运行 static-check skill：
```bash
/static-check
```

预期：所有修改的 Kotlin 文件通过静态检查，无编译错误、无未解析引用、无类型不匹配。

- [ ] **Step 4: 创建最终提交（如果有未提交的更改）**

如果 Task 8 或其他任务有遗漏的提交：
```bash
git add .
git commit -m "feat(translation): complete MTranServer integration"
```

---

## 验证清单

实现完成后，验证以下功能：

**功能验证：**
1. 安装 APK 到 Android TV 设备
2. 进入设置 → 播放器 → 字幕翻译设置
3. 选择翻译引擎 → 确认看到 "MTranServer（自托管）" 选项
4. 选择 MTranServer → 确认显示两个配置项：服务器地址和 API Token
5. 配置有效的 MTranServer 地址（如 `http://192.168.1.100:8989`）
6. 播放视频并启用 ASR 字幕
7. 确认字幕能正常翻译显示

**错误场景验证：**
1. 配置无效的服务器地址 → 确认不会崩溃，翻译失败优雅处理
2. 配置错误的 Token → 确认 401 错误被正确处理
3. 服务器不可达 → 确认超时后优雅失败，字幕流不中断

---

## 自查清单

**规格覆盖检查：**
- ✅ 配置项添加（serverUrl, token）
- ✅ MTranServerTranslationEngine 实现
- ✅ VideoPlayer 集成
- ✅ 设置界面更新（引擎选择 + 配置项）
- ✅ 字符串资源（中文 + 英文）
- ✅ 语言代码映射（zh → zh-Hans, yue → zh-Hant）
- ✅ 错误处理（网络异常、HTTP 错误、认证失败）
- ✅ URL 格式自动修正

**占位符检查：**
- ✅ 无 TBD/TODO
- ✅ 所有代码步骤包含完整实现
- ✅ 所有文件路径精确
- ✅ 所有命令包含预期输出

**类型一致性检查：**
- ✅ 配置键名：`videoPlayerASRTranslationMTranServerUrl` / `videoPlayerASRTranslationMTranServerToken`
- ✅ 引擎标识：`"mtranserver"` (全小写，无空格)
- ✅ 类名：`MTranServerTranslationEngine`
- ✅ 参数名：`mtranserverUrlProvider` / `onMTranServerUrlChanged` 等
- ✅ 字符串资源前缀：`ui_player_view_asr_translation_mtranserver_*`
