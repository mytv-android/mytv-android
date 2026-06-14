# ASR 断句静音阈值设置设计

## 背景

当前自动字幕（ASR）的断句行为由硬编码参数控制：

- **流式ASR**：`EndpointRule` 的 rule2 参数固定为 0.65 秒
- **VAD模式**：`VadDetector` 的 `minSilenceDuration` 固定为 0.35 秒

这些参数决定了"说话后静音多久触发断句"。不同说话习惯、节目类型（新闻/访谈/综艺）对断句灵敏度的需求差异很大。用户反馈希望能调整断句间隔，避免短停顿时字幕一直累积不断句。

## 成功标准

- 新增"ASR 断句静音阈值"设置项，范围 0.1s ~ 2.0s，步进 0.05s，默认 0.65s
- 设置项同时影响流式ASR和VAD模式的断句行为
- 设置页使用滑块控件，显示格式化的秒数值（如"0.65秒"）
- 调整后立即生效（下次启动ASR时应用新配置）
- 不影响固定分块模式（`CHUNK_DURATION_MS`）
- 按项目要求不本地编译；实现后重读所有修改文件做静态错误检查并提交

## 设计

### 1. 配置项定义

在 `Configs` 中新增设置项：

```kotlin
enum class KEY {
    // ... 现有 KEY ...
    VIDEO_PLAYER_ASR_LEAD_TIME_MS,
    
    /** ASR 断句静音阈值（毫秒） */
    VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS,
}

// 属性定义
var videoPlayerASRSilenceThresholdMs by SpState.int(
    KEY.VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS.name,
    650  // 默认 0.65 秒
)
```

**约束：**
- 最小值：100ms (0.1秒)
- 最大值：2000ms (2.0秒)
- UI 步进：50ms (0.05秒)
- 默认值：650ms (0.65秒，保持当前流式ASR的默认行为)

### 2. 流式ASR应用

修改 `SherpaOnnxStreamingASREngine.buildRecognizerConfig()`：

**当前代码：**
```kotlin
endpointConfig = EndpointConfig(
    rule1 = EndpointRule(false, 1.5f, 0.0f),
    rule2 = EndpointRule(true, 0.65f, 0.0f),  // 硬编码
    rule3 = EndpointRule(false, 0.0f, 15.0f),
),
```

**修改为：**
```kotlin
val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f

endpointConfig = EndpointConfig(
    rule1 = EndpointRule(false, 1.5f, 0.0f),
    rule2 = EndpointRule(true, silenceThresholdSec, 0.0f),  // 从配置读取
    rule3 = EndpointRule(false, 0.0f, 15.0f),
),
```

**Why：** rule1（未检测到语音时的静音）和 rule3（最长句子时长）保持固定，只调整 rule2（检测到语音后的静音断句），这是最常用的断句控制点。

### 3. VAD模式应用

修改 `VadDetector` 的构造和初始化：

**当前代码：**
```kotlin
class VadDetector(
    private val threshold: Float = 0.5f,
    private val minSilenceDuration: Float = 0.35f,  // 硬编码
    private val minSpeechDuration: Float = 0.25f,
    private val maxSpeechDuration: Float = 3.0f,
)
```

**修改策略：**

由于 VAD 的 `minSilenceDuration` 默认值（0.35s）比流式ASR的 rule2（0.65s）更激进，为了保持两种模式的一致性，VAD 应该使用相同的配置值。

在创建 `VadDetector` 的地方（`Media3VideoPlayer`, `IjkVideoPlayer`, `VLCVideoPlayer`），传入从配置读取的值：

```kotlin
val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
val vadDetector = VadDetector(minSilenceDuration = silenceThresholdSec)
```

**How to apply：** 查找所有 `VadDetector()` 的实例化位置，添加 `minSilenceDuration` 参数。

### 4. UI设置页

在 `SettingsVideoPlayerASRScreen` 中添加设置项，放在"领先字幕提前量"下方：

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

**函数签名添加：**
```kotlin
fun SettingsVideoPlayerASRScreen(
    // ... 现有参数 ...
    silenceThresholdMsProvider: () -> Int = { 650 },
    onSilenceThresholdMsChanged: (Int) -> Unit = {},
)
```

在 `SettingsScreen.kt` 的调用处传入：
```kotlin
silenceThresholdMsProvider = { Configs.videoPlayerASRSilenceThresholdMs },
onSilenceThresholdMsChanged = { Configs.videoPlayerASRSilenceThresholdMs = it },
```

### 5. 字符串资源

需要在 `tv/src/main/res/values/strings.xml` 和对应的多语言文件中添加：

```xml
<!-- ASR 断句静音阈值 -->
<string name="ui_player_view_asr_silence_threshold">断句静音阈值</string>
<string name="ui_player_view_asr_silence_threshold_value">当前值: %.2f 秒</string>
<string name="ui_player_view_asr_silence_threshold_desc">说话后静音多久触发断句。值越小断句越灵敏，但可能在短停顿时切断；值越大字幕更连贯，但停顿后断句延迟更长。</string>
```

英文版（`values-en/strings.xml`）：
```xml
<string name="ui_player_view_asr_silence_threshold">Silence threshold</string>
<string name="ui_player_view_asr_silence_threshold_value">Current: %.2f sec</string>
<string name="ui_player_view_asr_silence_threshold_desc">How long of silence triggers sentence break after speech. Lower values make it more sensitive but may break on short pauses; higher values keep subtitles flowing but delay breaks after pauses.</string>
```

### 6. Configs Partial 数据同步

在 `Configs.Partial` 中添加字段以支持配置导入导出：

```kotlin
@Serializable
@Immutable
data class Partial(
    // ... 现有字段 ...
    val videoPlayerASRLeadTimeMs: Int? = null,
    val videoPlayerASRSilenceThresholdMs: Int? = null,
)
```

在 `update()` 方法中添加：
```kotlin
configs.videoPlayerASRSilenceThresholdMs?.let { 
    videoPlayerASRSilenceThresholdMs = it.coerceIn(100, 2_000) 
}
```

在 `partial()` 方法中添加：
```kotlin
videoPlayerASRSilenceThresholdMs = videoPlayerASRSilenceThresholdMs,
```

## 数据流

1. 用户在设置页调整滑块 → `onSilenceThresholdMsChanged` 回调 → 写入 `Configs.videoPlayerASRSilenceThresholdMs` → 自动持久化到 SharedPreferences
2. 启动播放器时：
   - 流式ASR路径：`Media3VideoPlayer` 创建 `SherpaOnnxStreamingASREngine` → `buildRecognizerConfig()` 读取配置 → 设置 `EndpointRule` 的 rule2
   - VAD路径：播放器创建 `VadDetector` → 构造时读取配置 → 设置 `minSilenceDuration`
3. ASR引擎运行时使用新配置进行断句判定

## 风险与权衡

**保守选择 0.65s 作为默认值**
- 这是流式ASR当前的默认值，已经过调优
- 用户可以根据需要调小（更灵敏）或调大（更保守）

**VAD和流式ASR使用统一阈值**
- 优点：用户体验一致，设置项更简单
- 缺点：VAD原本的默认值（0.35s）比流式ASR（0.65s）更激进，统一后VAD会变得不那么灵敏
- 取舍：优先保证用户体验一致性；如果后续用户反馈VAD模式需要独立配置，再拆分

**不调整 rule1 和 rule3**
- rule1（未说话时的静音阈值 1.5s）和 rule3（最长句子 15s）保持固定
- 这两个参数调整需求较低，避免设置页过于复杂
- 如有需要可以后续再添加

**范围 0.1s ~ 2.0s**
- 0.1s 非常激进，可能在正常说话的短停顿（如换气）时断句
- 2.0s 非常保守，适合说话节奏很慢或停顿很长的场景
- 覆盖了从"极度灵敏"到"极度保守"的全范围需求

**步进 50ms**
- 保持与现有 leadTimeMs（步进 100ms）相近的精度
- 0.05秒的差异在实际使用中可感知但不过于细碎

## 静态检查要求

实现后需要重读修改文件并检查：

1. **Configs.kt**
   - `KEY` 枚举中新增 `VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS` 恰好一次
   - 属性 `videoPlayerASRSilenceThresholdMs` 定义完整且默认值为 650
   - `Partial` 数据类包含对应字段
   - `update()` 和 `partial()` 方法正确处理新字段

2. **SherpaOnnxStreamingASREngine.kt**
   - `buildRecognizerConfig()` 中读取配置并转换为秒（除以 1000f）
   - rule2 使用配置值，rule1 和 rule3 保持不变

3. **VadDetector.kt**
   - 构造函数签名保持默认值 `minSilenceDuration: Float = 0.35f`（向后兼容）
   - 但创建实例时会传入新的配置值

4. **播放器文件**（Media3VideoPlayer.kt, IjkVideoPlayer.kt, VLCVideoPlayer.kt）
   - 所有创建 `VadDetector` 的地方添加 `minSilenceDuration` 参数传递

5. **SettingsVideoPlayerASRScreen.kt**
   - 函数签名新增 `silenceThresholdMsProvider` 和 `onSilenceThresholdMsChanged` 参数
   - Slider 组件正确实现：范围 100~2000，步进 50，显示格式化的秒数
   - 无编译错误（import、类型匹配）

6. **SettingsScreen.kt**
   - `SettingsVideoPlayerASRScreen` 调用处传入配置读写回调

7. **strings.xml**
   - 中文和英文字符串资源完整添加
   - 格式化占位符（`%.2f`）正确使用

8. **无未使用的 import**
   - 新增的 import（如 `Configs`）确实被使用

9. **单位转换正确**
   - 毫秒转秒：`/ 1000f` 或 `/ 1000.0f`
   - Slider value 到毫秒：步进对齐（`/ 50f * 50`）
