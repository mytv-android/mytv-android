# ASR 字幕延迟与断句调优设计

## 背景

自动字幕的“实验性领先（HLS）”路径当前通过 `Media3SourceTapAudioTap` 提前拦截并解码媒体分片，再把 ASR 结果按 PTS 存入 `PtsSubtitleStore`，播放进度到对应 PTS 时显示。这个路径比标准渲染器音频路径更早拿到音频，但仍受 HLS 分片、ASR endpoint 静音阈值和 PTS 门控显示影响。

当前体验问题有两个：

- 流式 ASR final 需要较长静音，短句或短停顿不容易断开。
- 实验性领先字幕仍按当前播放位置查询字幕，缺少用户可调的显示提前量。

## 成功标准

- 流式 ASR 对短停顿更敏感：检测到语音后的静音闭合阈值由 1.0s 调整到约 0.65s。
- 未检测到语音时的静音闭合阈值由 2.0s 调整到约 1.5s；最长单句 15s 保持不变。
- 新增“ASR 领先字幕显示提前量”设置，范围 0–10000ms，步进 100ms，默认 500ms。
- 提前量只影响 `SOURCE_TAP_PREFERRED` / `asrUseGatedDisplay` 的实验性领先字幕路径；标准渲染器路径不变。
- 翻译仍只在 final 结果后触发，不对 partial 文本翻译。
- 不重构 ASR 管线、不改模型列表、不改翻译引擎。
- 按项目要求不本地编译；实现后重读所有修改文件做静态错误检查并提交。

## 设计

### 1. 流式 endpoint 参数

在 `SherpaOnnxStreamingASREngine` 的 `OnlineRecognizerConfig.endpointConfig` 中调整现有规则：

- `rule1 = EndpointRule(false, 1.5f, 0.0f)`：无语音状态下 1.5 秒静音闭合。
- `rule2 = EndpointRule(true, 0.65f, 0.0f)`：检测到语音后 0.65 秒静音闭合。
- `rule3 = EndpointRule(false, 0.0f, 15.0f)`：最长 15 秒强制闭合，保持现状。

这样只改变流式模型的句尾判定，不影响离线 VAD 管线。

### 2. 可配置显示提前量

在 `Configs` 增加一个整数设置项，例如 `VIDEO_PLAYER_ASR_LEAD_TIME_MS` / `videoPlayerASRLeadTimeMs`。

约束：

- 默认值：500ms。
- 最小值：0ms。
- 最大值：10000ms。
- UI 步进：100ms。

设置页放在现有 ASR 设置页面中，作为自动字幕相关设置的一项，文案表达为“领先字幕提前量”。由于这是 TV 应用，设置项继续沿用现有设置页的遥控器交互模式，不引入新的输入控件体系。

### 3. PTS 门控显示查询

在 `VideoPlayer.triggerCues()` 中，仅当 `asrUseGatedDisplay == true` 时应用提前量：

- 当前查询位置从 `currentPosition * 1000L` 改为 `(currentPosition + leadMs) * 1000L`。
- `ptsStore` 与 `translationStore` 使用同一个提前后的查询 PTS。
- 如果提前量为 0，行为与当前实现一致。

该逻辑只影响 SourceTap 领先路径，因为标准渲染器路径使用 `lastASRText` 直接显示，不查 PTS store。

### 4. 翻译策略

保持现有策略：`VideoPlayer.onSentenceComplete()` 只在 `isFinal == true` 时调用翻译。这样可以避免 partial 文本频繁触发外部翻译请求，也避免字幕在 partial 更新时出现翻译闪动。

## 数据流

1. SourceTap 路径从媒体分片中解码 PCM，生成带 PTS 的 `AudioFrame`。
2. `AsrPipeline` 将流式 partial/final 结果发给 `VideoPlayer`。
3. `SentenceBuffer` 对 partial 直接透传，对 final 按标点拆分。
4. `VideoPlayer` 把句子按起始 PTS 存入 `PtsSubtitleStore`。
5. UI 更新 cues 时，实验性领先路径使用 `播放位置 + 提前量` 查询原文和翻译字幕。

## 风险与取舍

- 静音阈值降低后，极短停顿可能被切成两句；选择 0.65s 是为了避免 0.45–0.55s 那类更激进配置带来的碎句风险。
- 提前量过大可能让字幕早于声音出现；因此默认 500ms，并允许用户调到 0 关闭领先显示。
- 10000ms 最大值满足用户调试需求，但实际使用中过大值可能显示明显超前，UI 文案应让用户理解这是实验性调节。
- 不把 endpoint 阈值也做成设置项，避免设置页过度复杂；如果后续用户反馈频道差异很大，再单独设计。

## 静态检查要求

实现后需要重读修改文件并检查：

- 新增 `Configs.KEY`、属性、Partial 同步字段是否完整。
- 设置页新控件的回调是否正确写入 `Configs.videoPlayerASRLeadTimeMs`。
- `currentPosition + leadMs` 的单位转换是否正确，避免毫秒/微秒混用。
- 新增 imports 是否必要且无未使用项。
- 没有在非 SourceTap 路径引入行为变化。
