# ASR HLS 分片序列 PTS 修复设计

## 问题

ASR 主动 HLS 解码可以提前识别字幕，但无 `EXT-X-PROGRAM-DATE-TIME` 的滚动直播列表会让少量字幕循环显示。

当前解析器已经按 `EXT-X-MEDIA-SEQUENCE + 列表索引` 给每个分片分配 `sequence`，解码器也使用 sequence 去重。然而，每次刷新列表时，分片 `startOffsetUs` 都会从零重新计算。无 PDT 时间映射随后根据当次窗口重新锚定，导致新分片 PTS 回退或重复。`PtsSubtitleStore` 以 PTS 为键，重复 PTS 会覆盖旧字幕。

## 修复

保留现有主动下载和解码流程，仅让无 PDT 分片使用稳定的“sequence 起始 PTS + 分片内 PTS”映射。

### 状态

`HlsAheadMediaDecoder` 持有一个小型纯 Kotlin `HlsSequencePtsTracker`：

- `sequenceStartPtsUs: Map<Long, Long>`：每个已观察 sequence 的稳定起始 PTS；
- `sequenceDurationUs: Map<Long, Long>`：对应分片时长；
- 最近已知 sequence 范围。

状态随 decoder 创建，切台、seek 或 close 时清空。

### 首次锚定

第一次处理无 PDT 窗口时，仅建立一次基准：选中目标分片的起始 PTS 对齐 `playerPosition + leadTime`，同一窗口中其他 sequence 根据列表内 duration 向前或向后推导。

### 滚动列表

后续窗口按 sequence 处理：

- sequence 已存在：直接复用之前保存的起始 PTS；
- 新 sequence 紧接已知 sequence：起始 PTS 等于前一 sequence 的起始 PTS 加其 duration；
- 两次轮询跨过一个或多个 sequence：按 `EXT-X-TARGETDURATION` 补齐未观察到的 sequence 间隔，再映射新窗口；
- 普通列表刷新不得再次根据播放器当前位置锚定。

例如每段四秒：

```text
第一次：[100, 101] => 100@T, 101@T+4s
第二次：[101, 102] => 101@T+4s, 102@T+8s
第三次：[102, 103] => 102@T+8s, 103@T+12s
```

### 帧 PTS

每个分片独立解码时记录该分片第一帧原始 PTS：

```text
framePtsUs = sequenceStartPtsUs + (rawPtsUs - firstRawPtsUs)
```

`decodedUntilUs` 只向前更新。重复分片继续由现有 `processedSequences` 抑制，不使用全局 clamp 把多个分片压到相同时间点。

### 重置与非标准列表

- media sequence 明显倒退且当前窗口与已知 sequence 无重叠时，清空 sequence 映射并以当前目标重新锚定；
- 对缺少 `EXT-X-MEDIA-SEQUENCE`、导致每次都生成 `0..N` 的非标准滚动列表，本次不扩展复杂身份模型；检测到相同 sequence 对应不同 URL 时，使用 URL 变化确认窗口已滚动，并重新锚定到不早于 `decodedUntilUs` 的位置；
- PDT 路径保持现有绝对时间映射，不经过 sequence tracker。

## 代码范围

- 新增纯 Kotlin `HlsSequencePtsTracker`；
- `HlsAheadMediaDecoder` 在无 PDT 路径中调用 tracker，并在 seek/close 时重置；
- 现有 parser、selector、ASR pipeline、字幕 store 和 UI 门控逻辑保持不变；
- 不增加 epoch、discontinuity 模型或新的分片身份体系。

## 测试

纯 JVM 测试覆盖：

1. 首次窗口只锚定一次；
2. `[100, 101] → [101, 102] → [102, 103]` 时重叠 sequence PTS 不变，新 sequence 连续前进；
3. 两分片滚动窗口不会重复生成旧 sequence；
4. 无重叠但 sequence 连续增长时按 target duration 前进；
5. sequence 倒退时重置；
6. 同一 sequence 对应 URL 变化时不复用旧映射；
7. 帧 PTS 按分片起始 PTS 加分片内相对 PTS 计算；
8. PDT 现有测试保持不变。

## 验收标准

- 无 PDT 的两分片或多分片滚动直播列表持续产生递增字幕，不再循环少量旧字幕；
- 同一 sequence 不重复解码；
- 新 sequence 的帧 PTS 不因播放列表刷新回退；
- 主动 ASR 仍按 `playerPosition + leadTime` 提前获取音频；
- PDT 和 fallback 路径行为不变；
- 按仓库要求只执行静态检查，不在本地编译。
