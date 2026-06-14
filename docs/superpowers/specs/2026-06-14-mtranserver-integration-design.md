# MTranServer 翻译引擎集成设计

## 概述

为字幕翻译功能添加 MTranServer 支持。MTranServer 是一个自托管的离线翻译服务，响应速度极快（平均 50ms），无 QPS 限制，适合实时字幕翻译场景。

**项目地址：** https://github.com/xxnuo/MTranServer

## 背景

当前应用支持两种云端翻译服务（腾讯云、百度翻译），但都存在以下限制：
- 需要网络连接
- 有 QPS 限制
- 需要注册云服务并获取密钥
- 可能产生费用

MTranServer 作为自托管方案，可以解决这些问题：
- 本地部署，低延迟（局域网内）
- 无 QPS 限制
- 完全免费
- 离线可用

## 架构设计

### 1. 组件架构

```
TranslationEngine (interface)
    ├── TencentTranslationEngine
    ├── BaiduTranslationEngine
    └── MTranServerTranslationEngine (new)
```

新增 `MTranServerTranslationEngine` 类，实现现有的 `TranslationEngine` 接口：

```kotlin
interface TranslationEngine {
    suspend fun translate(text: String, sourceLang: String, targetLang: String): String?
}
```

### 2. API 集成

**Endpoint:** `{serverUrl}/translate`

**请求格式：**
```json
POST {serverUrl}/translate
Headers:
  Content-Type: application/json
  Authorization: Bearer {token}  // 可选

Body:
{
  "from": "zh-Hans",
  "to": "en",
  "text": "待翻译文本",
  "html": false
}
```

**响应格式：**
```json
{
  "result": "Translated text"
}
```

**认证方式：**
- 如果配置了 Token，使用 `Authorization: Bearer {token}` header
- 如果未配置 Token，不发送 Authorization header

### 3. 语言代码映射

MTranServer 使用更精确的 BCP 47 语言代码格式，需要进行映射：

| 应用代码 | MTranServer 代码 | 说明 |
|---------|------------------|------|
| zh      | zh-Hans          | 简体中文 |
| en      | en               | 英语 |
| ja      | ja               | 日语 |
| ko      | ko               | 韩语 |
| yue     | zh-Hant          | 粤语/繁体中文 |
| fr      | fr               | 法语 |
| de      | de               | 德语 |
| es      | es               | 西班牙语 |
| ru      | ru               | 俄语 |
| pt      | pt               | 葡萄牙语 |
| it      | it               | 意大利语 |
| ar      | ar               | 阿拉伯语 |
| th      | th               | 泰语 |
| vi      | vi               | 越南语 |
| id      | id               | 印尼语 |
| ms      | ms               | 马来语 |

实现一个 `mapLanguageCode(appCode: String): String` 方法处理映射。

### 4. 配置管理

**新增配置项（`Configs.kt`）：**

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

**配置验证：**
- URL 非空检查
- URL 格式自动修正（如果没有 `http://` 或 `https://` 前缀，自动添加 `http://`）
- Token 允许为空（表示无认证服务器）

### 5. 设置界面设计

**引擎选择界面（`SettingsVideoPlayerTranslationEngineScreen.kt`）：**

添加新选项到 `translationEngineOptions`：
```kotlin
TranslationEngineOption("mtranserver", R.string.ui_player_view_asr_translation_engine_mtranserver)
```

**配置界面（`SettingsVideoPlayerTranslationScreen.kt`）：**

当 `engine == "mtranserver"` 时，显示两个配置项：

1. **服务器地址**
   - 标题：`R.string.ui_player_view_asr_translation_mtranserver_url`
   - 描述：`R.string.ui_player_view_asr_translation_mtranserver_url_desc`
   - 示例：`http://192.168.1.100:8989`
   - 输入类型：文本输入
   - `remoteConfig = true`（通过 Web Panel 配置）

2. **API Token**
   - 标题：`R.string.ui_player_view_asr_translation_mtranserver_token`
   - 描述：`R.string.ui_player_view_asr_translation_mtranserver_token_desc`
   - 提示：可选，留空表示无认证
   - 输入类型：文本输入（密码样式）
   - `remoteConfig = true`

### 6. 错误处理

**网络错误：**
- 连接超时：10 秒
- 读取超时：10 秒
- 所有网络异常捕获并 Log，返回 `null`

**API 错误：**
- HTTP 非 200：Log 错误码，返回 `null`
- 401 Unauthorized：Log "认证失败"，返回 `null`
- 响应无 `result` 字段：Log "无效响应"，返回 `null`

**配置错误：**
- URL 为空：`ensureTranslationEngine()` 返回 `null`
- URL 格式错误：尝试自动修正，如果仍然无效则 Log 并返回 `null`

所有错误都不会中断字幕流，只是该句字幕无翻译。

### 7. 性能考虑

**优势：**
- MTranServer 响应极快（官方数据：平均 50ms）
- 本地部署，网络延迟低（局域网内通常 <5ms）
- 无 QPS 限制

**RateLimiter 策略：**
- 初期保留现有的 `RateLimiter`（1 秒间隔）
- 原因：用户自建服务器性能不确定，保守策略更安全
- 未来可考虑：
  - MTranServer 引擎使用更短的间隔（如 200ms）
  - 或者完全移除 RateLimiter，由 MTranServer 自己处理并发

**Why:** 保留 RateLimiter 是为了保护低性能部署（如树莓派），避免过载。MTranServer 本身支持高并发，但用户部署环境差异大。

### 8. 实现清单

**新建文件：**
1. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/translation/MTranServerTranslationEngine.kt`

**修改文件：**
1. `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
   - 添加 `videoPlayerASRTranslationMTranServerUrl`
   - 添加 `videoPlayerASRTranslationMTranServerToken`
   - 在 `KEY` enum 中添加对应键

2. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`
   - 在 `ensureTranslationEngine()` 中添加 `"mtranserver"` 分支

3. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationEngineScreen.kt`
   - 在 `translationEngineOptions` 中添加 MTranServer 选项

4. `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerTranslationScreen.kt`
   - 添加 `mtranserverUrlProvider`、`onMTranServerUrlChanged` 参数
   - 添加 `mtranserverTokenProvider`、`onMTranServerTokenChanged` 参数
   - 在 `when (engine)` 中添加 `"mtranserver"` 分支

5. `tv/src/main/res/values/strings.xml`（中文）
   - `ui_player_view_asr_translation_engine_mtranserver`
   - `ui_player_view_asr_translation_mtranserver_url`
   - `ui_player_view_asr_translation_mtranserver_url_desc`
   - `ui_player_view_asr_translation_mtranserver_token`
   - `ui_player_view_asr_translation_mtranserver_token_desc`

6. `tv/src/main/res/values-en/strings.xml`（英文）
   - 同上，英文版本

### 9. 测试验证

**功能测试：**
1. ✓ 设置界面显示 MTranServer 选项
2. ✓ 选择 MTranServer 后显示 URL 和 Token 配置项
3. ✓ 配置保存和读取正常
4. ✓ URL 格式自动修正（添加 http:// 前缀）
5. ✓ 无 Token 场景：翻译正常工作
6. ✓ 有 Token 场景：翻译正常工作
7. ✓ 实时字幕翻译功能正常

**错误场景测试：**
1. ✓ 服务器地址无效：优雅失败，不中断字幕
2. ✓ 服务器不可达：超时后优雅失败
3. ✓ Token 错误：401 错误优雅处理
4. ✓ 网络异常：捕获异常，不崩溃

**性能测试：**
1. ✓ 翻译响应时间（预期 <100ms，包含网络延迟）
2. ✓ 连续翻译稳定性

## 实现细节

### MTranServerTranslationEngine 类结构

```kotlin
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
        // 实现翻译逻辑
    }
    
    private fun mapLanguageCode(appCode: String): String {
        // 语言代码映射
    }
}
```

### VideoPlayer 集成

```kotlin
private fun ensureTranslationEngine(): TranslationEngine? {
    val engine = when (Configs.videoPlayerASRTranslationEngine) {
        "tencent" -> { /* 现有代码 */ }
        "baidu" -> { /* 现有代码 */ }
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

## 字符串资源

### 中文（`values/strings.xml`）

```xml
<string name="ui_player_view_asr_translation_engine_mtranserver">MTranServer（自托管）</string>
<string name="ui_player_view_asr_translation_mtranserver_url">服务器地址</string>
<string name="ui_player_view_asr_translation_mtranserver_url_desc">MTranServer 服务地址，如：http://192.168.1.100:8989</string>
<string name="ui_player_view_asr_translation_mtranserver_token">API Token</string>
<string name="ui_player_view_asr_translation_mtranserver_token_desc">可选，留空表示无认证服务器</string>
```

### 英文（`values-en/strings.xml`）

```xml
<string name="ui_player_view_asr_translation_engine_mtranserver">MTranServer (Self-hosted)</string>
<string name="ui_player_view_asr_translation_mtranserver_url">Server URL</string>
<string name="ui_player_view_asr_translation_mtranserver_url_desc">MTranServer address, e.g.: http://192.168.1.100:8989</string>
<string name="ui_player_view_asr_translation_mtranserver_token">API Token</string>
<string name="ui_player_view_asr_translation_mtranserver_token_desc">Optional, leave blank for no authentication</string>
```

## 未来优化

1. **批量翻译支持**
   - MTranServer 提供 `/translate/batch` 接口
   - 可以累积多句字幕一次性翻译，提高效率
   - 需要权衡延迟和吞吐量

2. **连接池**
   - 当前使用 `HttpURLConnection`，每次请求新建连接
   - 可以考虑使用 OkHttp 或其他 HTTP 客户端实现连接复用

3. **健康检查**
   - 添加服务器健康检查功能（`/health` 接口）
   - 在设置界面显示服务器状态（在线/离线）

4. **语言列表动态获取**
   - MTranServer 提供 `/languages` 接口
   - 可以动态获取服务器支持的语言对，而不是硬编码

5. **可配置的 RateLimiter**
   - 允许用户在设置中调整请求间隔
   - 或者根据服务器响应时间自动调整

## 总结

本设计遵循现有的翻译引擎架构模式，最小化代码改动，保持与腾讯/百度翻译一致的用户体验。MTranServer 的集成将为用户提供一个免费、快速、本地化的翻译方案，特别适合家庭局域网环境使用。
