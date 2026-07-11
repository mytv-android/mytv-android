# ASR HLS Ahead 顺序解码与跳转重定位设计

## 问题

Media3 HLS Ahead 解码器当前每次刷新播放列表都会重新计算 `playerPositionUs + leadTimeUs`，再从该目标位置选择最多五个未处理分片。它没有明确区分正常连续播放和播放位置大幅跳转。

这会让正常播放期间的解码选择持续受当前位置和领先偏移影响，且单轮可快速消费多个未来分片。离线 ASR 在积压时只保留最新任务，因此当前播放附近的音频可能不断被更远的未来任务替换，PTS 门控字幕无法及时命中当前播放位置。

## 时间语义

连续性判断和重定位使用两个不同的时间：

- `playerPositionUs`：选择需要解码的起始分片，并判断播放器当前是否仍位于连续已解码覆盖范围内；
- `playerPositionUs + leadTimeUs`：仅在初次启动或大幅跳转时作为优先覆盖终点。

`leadTimeUs` 不用于选择跳过当前位置的未来起始分片，也不参与正常播放连续性判断。

## 状态

`HlsAheadMediaDecoder` 维护：

- 当前已解码分片的播放时间范围 `decodedSegmentStartUs .. decodedSegmentEndUs`；
- 当前分片 sequence；
- 下一个期望顺序解码的 sequence；
- 现有 sequence PTS tracker 和已处理 sequence 集合。

范围使用已经映射到播放器时间轴的分片起止 PTS，而不是每次刷新后从零开始的播放列表局部 offset。

## 解码状态机

### 初次启动

尚无已解码分片范围时：

1. 定位覆盖 `playerPositionUs` 的起始分片；
2. 计算优先覆盖终点 `priorityEndUs = playerPositionUs + leadTimeUs`；
3. 从起始分片按 sequence 顺序解码，直到连续已解码覆盖到达 `priorityEndUs`；
4. 初始优先覆盖完成后，保持相同 sequence 顺序继续解码，不再重复应用领先偏移。

启动优先阶段可以在同一轮解码覆盖该时间窗所需的多个连续分片，但不能跳过中间 sequence。

### 正常连续播放

当 `playerPositionUs` 落在连续已解码覆盖范围内时，说明播放器当前及接下来的音频仍属于已经顺序解码的时间线：

1. 不重新应用 `leadTimeUs`；
2. 当前分片之后只选择下一个 sequence；
3. 下一个 sequence 尚未出现在滚动列表时等待下一次刷新，不跳到更远分片；
4. 成功解码后更新当前范围和下一个期望 sequence。

### 大幅位置变化

当已有有效连续覆盖、但 `playerPositionUs` 不在该范围内时，说明新的播放位置不属于已经解码的音频，视为大幅跳转：

1. 清空旧的连续覆盖和顺序游标；
2. 定位覆盖 `playerPositionUs` 的起始分片；
3. 计算新的优先覆盖终点 `priorityEndUs = playerPositionUs + leadTimeUs`；
4. 从起始分片按 sequence 顺序解码到该优先终点；
5. 随后保持同一 sequence 顺序继续解码。

只有初次启动和大幅跳转会建立新的领先优先覆盖窗。

### 边界

分片范围使用左闭右开区间：

```text
decodedSegmentStartUs <= playerPositionUs < decodedSegmentEndUs
```

当播放位置恰好到达当前分片末尾时，视为进入下一分片。如果下一 sequence 已经成功解码，其范围应成为当前连续覆盖；否则允许顺序解码该分片，而不是立即跳到更远位置。

为避免“解码速度快于播放速度”时只保留最后一个分片范围造成误判，实现应保留连续已解码覆盖，而不是只保留最后一次解码的单个范围。连续覆盖可由相邻 sequence 的映射范围合并；遇到重定位或时间线重置时清空并重新建立。

## 选择规则

将选择行为明确分成两种：

- `relocate(...)`：根据原始 `playerPositionUs` 找到连续解码的起始分片，并用 `playerPositionUs + leadTimeUs` 决定启动/跳转时优先解码到哪里；
- `selectNext(...)`：根据下一个期望 sequence 选择顺序分片。

初次启动或重定位时，一轮可以选择覆盖优先时间窗所需的多个**连续**分片；进入正常顺序阶段后，每轮只选择下一个 sequence。无论哪种阶段都不能因为目标时间变化跳过中间 sequence。

现有 `processedSequences` 继续负责去重，但不能代替下一个期望 sequence 的顺序状态。

## 重置

以下情况清空覆盖范围和顺序状态，下轮重新定位：

- 新播放源创建 decoder；
- seek；
- close；
- sequence 明确倒退；
- 同一 sequence 对应 URL 冲突，表明播放列表时间线重启。

普通滚动播放列表刷新不得清空状态或重新应用领先偏移。

## 代码范围

- 修改 `HlsAheadSegmentSelector`：增加纯 Kotlin 的重定位和顺序选择逻辑；
- 修改 `HlsAheadMediaDecoder`：维护连续覆盖范围及下一 sequence，按状态机选择启动优先窗口或单个后续分片；
- 扩展现有 selector/decoder JVM 测试；
- 保持 `AsrPipeline`、字幕 store、UI 门控、PDT 映射及 sequence PTS tracker 的职责不变。

## 测试

纯 JVM 测试覆盖：

1. 初次启动根据原始 `playerPositionUs` 选择起始分片；
2. 初次启动按 sequence 连续解码到 `playerPositionUs + leadTimeUs`；
3. 正常播放的连续性判断只使用 `playerPositionUs`；
4. `playerPositionUs` 在已解码连续覆盖内时选择下一 sequence；
5. 正常顺序阶段修改 lead time 不改变下一分片选择；
6. 下一个 sequence 尚未出现时返回空，不选择更远分片；
7. `playerPositionUs` 脱离已解码覆盖时，从覆盖新 `playerPositionUs` 的分片重定位，并优先扩展到 `playerPositionUs + leadTimeUs`；
8. 相邻分片扩大连续覆盖，避免只检查最后一个分片；
9. 启动优先阶段和后续阶段都不能跳过中间 sequence；
10. seek、sequence 倒退和 URL 冲突后恢复初次重定位；
11. 现有无 PDT sequence PTS 连续性与 PDT 映射测试保持不变。

## 验收标准

- 初次启动或大幅跳转时，从覆盖原始 `playerPositionUs` 的分片开始，并优先顺序解码到 `playerPositionUs + leadTimeUs`；
- 正常播放时不重复应用领先偏移，按 sequence 顺序解码；
- 是否发生大幅偏移仅根据原始 `playerPositionUs` 是否处于已解码连续覆盖判断；
- 不因播放列表刷新或目标时间变化跳过尚未出现的下一 sequence；
- Ahead 输入始终保持媒体 sequence 顺序；
- 测试源开启领先字幕后能持续产生与播放 PTS 对齐的字幕；
- 按仓库要求不在本地编译，只完成静态检查。
