# ASR HLS 无 PDT 连续时间轴修复设计

## 背景

ASR 主动 HLS 解码已经可以生成领先于直播播放位置的字幕，但部分直播源只在少量字幕之间循环。现有实现没有“两段字幕”的数量限制；问题来自无 `EXT-X-PROGRAM-DATE-TIME`（PDT）直播列表的时间轴处理。

每次刷新媒体播放列表时，解析器都会从零计算该窗口内的 `startOffsetUs`。当前无 PDT 映射随后把这个相对窗口重新锚定到当次播放器位置。直播窗口滑动后，同一个连续媒体流因而可能获得比此前更早的 PTS。`PtsSubtitleStore` 以 PTS 为键保存字幕，回退或重复的 PTS 会覆盖旧项，并使显示查询在少量字幕之间反复命中。

正常播放列表刷新只是同一媒体时间线向前滑动，不是 seek，也不是独立分片窗口。修复必须持续管理这一时间线，同时保留主动领先显示。

## 目标

- 无 PDT 直播在连续刷新媒体播放列表时维持稳定、单调的媒体 PTS。
- 保持现有 `playerPosition + leadTime` 的主动领先选择行为。
- 同一媒体分片在同一时间轴世代内只解码一次。
- 正确区分普通滑窗、轮询跨段和真正的 HLS discontinuity/媒体序列重置。
- 状态在长时间直播期间保持有界。

## 非目标

- 不改变 ASR 模型、VAD、句子缓冲或 UI 展示策略。
- 不调整领先时长配置或每轮最多选择的分片数。
- 不重构 PDT 直播路径或媒体分片音频解码器。
- 不以全局 PTS clamp 掩盖错误的时间轴映射。

## 方案选择

### 采用：有状态的无 PDT 连续时间轴跟踪器

新增一个纯 Kotlin 跟踪器，接收连续的媒体播放列表快照并输出统一媒体时间轴上的规范化分片。它是无 PDT 路径中分片起止时间、时间轴世代和去重标识的唯一来源。

该方案是历史 `HlsNoPdtTimelineStabilizer` 思路的扩展。旧实现只在相邻窗口包含重叠 sequence 时稳定偏移；新实现还需处理轮询跨段、明确 discontinuity、媒体序列重置及缺失 sequence。

### 不采用：仅恢复旧稳定器

它能修复有重叠的普通滑窗，但两个轮询快照无重叠时仍会回到新窗口的相对时间，不能保证连续管理。

### 不采用：只恢复 `decodedUntilUs` clamp

把错误映射的帧统一压到旧高水位会生成相同或成片的平台 PTS，继续造成字幕覆盖。单调保护只能作为正确规范化后的安全断言，不能代替时间轴推导。

## 数据模型与解析

扩展 HLS 播放列表模型，保留连续性判断需要的元数据：

- `#EXT-X-MEDIA-SEQUENCE` 是否明确存在，而不是把缺失与合法的 `0` 混为一谈；
- `#EXT-X-DISCONTINUITY-SEQUENCE`；
- 每个分片之前是否出现 `#EXT-X-DISCONTINUITY`，以及对应的 discontinuity ordinal；
- 已解析 URI、byte range、duration 和现有 init-segment map 信息，用于 sequence 不可靠时构造内容标识。

现有相对 `startOffsetUs` 仍可作为单个快照内部的分片间距，但不得直接作为跨刷新媒体 PTS。

## 连续时间轴跟踪

跟踪器的生命周期与一个 `HlsAheadMediaDecoder` 会话一致。播放器重新建源、切台或显式重启解码器会创建新的跟踪器。

它维护：

- 当前时间轴 `epoch`；
- 固定容量窗口中“规范化分片标识 → 规范化 start PTS”的映射；
- 当前时间轴已知末端；
- 最近可靠的媒体序列范围与分片时长；
- 有界的已处理分片标识。

### 首次窗口

首次获取无 PDT 列表时，以播放器目标位置建立一次锚点。目标仍是 `playerPosition + leadTime`。选中分片的规范化时间与该目标对齐，窗口中其余分片通过相对时长向前、向后展开。

此锚点仅在解码会话首次建立或真正的新 epoch 开始时计算，普通刷新不得重新锚定。

### 正常滑窗

若新旧窗口存在相同分片标识：

1. 取该分片已有的规范化 start PTS；
2. 计算新快照相对 offset 到规范化 PTS 的统一偏移；
3. 将偏移应用到新窗口全部分片；
4. 验证其他重叠分片得到的 PTS 一致；
5. 新出现的尾部分片自然接在已知尾端之后。

例如：

```text
旧窗口 100@T, 101@T+4, ..., 104@T+16
新窗口 101@0, 102@4, ..., 105@16
```

规范化后，101–104 保持原 PTS，105 为 `T+20`，而不是重新从当前播放器时刻计算。

### 轮询跨段但 sequence 连续

如果两次轮询之间窗口无重叠，但明确的媒体 sequence 单调增加，则它仍属于同一连续流：

- 从上一已知分片末端向前推进；
- 对曾观察过的缺口分片使用其实际 duration；
- 对未观察到的 sequence 缺口使用当前播放列表的 target duration 估算每个缺失分片；
- 新窗口第一个分片的规范化起点为 `previousEnd + missingCount * targetDuration`，其中 `missingCount = max(0, newFirstSequence - previousLastSequence - 1)`；
- 新窗口起点必须不早于上一已知末端，不能回到零或重新锚定到较早位置；
- 缺失音频只形成字幕覆盖空洞，不创建新的时间轴。

### 真正的 discontinuity

遇到以下证据时创建新 epoch：

- 明确的 `#EXT-X-DISCONTINUITY` / discontinuity sequence 变化；
- 明确 media sequence 倒退或重置，且 URI/byte-range 不能证明仍是同一分片；
- 播放器销毁并重建该 ahead decoder。

新 epoch 的起点设在上一已输出末端之后或当前目标位置，以较晚者为准。这样允许内容中断，同时禁止字幕 PTS 回退。旧 epoch 的已处理标识不得阻止新 epoch 中复用的 sequence。

### 缺失 media sequence

解析器不能再把缺失 tag 的列表当作可靠的 sequence `0..N`：

- 存在 URI/byte-range 重叠时，通过内容标识延续时间轴；
- 无重叠且无可靠 sequence 时，无法从 HLS 元数据证明遗漏区间的长度；此时创建保守的新 epoch，并从 `max(previousEnd, currentTarget)` 继续；
- 不回到零，不复用旧 epoch 的去重状态，也不关闭领先显示。

## 分片标识与状态边界

已处理集合从裸 `Long sequence` 改为 epoch 限定的分片标识：

```text
SegmentIdentity(
  epoch,
  explicitSequence?,
  resolvedUri,
  byteRange,
  discontinuityOrdinal
)
```

当明确 sequence 可靠时，`epoch + sequence` 是主要键；否则使用 `epoch + URI + byteRange`。这样可同时满足：

- 同一窗口刷新不重复解码；
- sequence 重置后可解码新内容；
- 缺失 sequence 时不同 URI 不被误判为旧分片。

跟踪器和已处理集合采用固定容量：每个 epoch 至多保留最近 `max(32, currentPlaylistSize * 4)` 个分片标识和起点映射，并只保留当前 epoch 与前一个 epoch。每次窗口规范化后按时间顺序淘汰更早条目。该范围覆盖至少四个当前播放列表窗口，避免刚滑出又短暂回归的分片被重复处理，同时避免直播数小时后无限增长。

## 解码与字幕数据流

修复后的顺序：

1. 获取并解析媒体播放列表及 continuity 元数据；
2. PDT 列表继续使用现有绝对时间路径；
3. 无 PDT 列表先经连续时间轴跟踪器规范化；
4. selector 在规范化时间轴上选择覆盖 `playerPosition + leadTime` 的未处理分片；
5. 分片帧 PTS 为：

   ```text
   normalizedSegmentStart + (rawPts - firstRawPts)
   ```

6. 成功解码后记录 epoch 限定的分片标识；
7. `decodedUntilUs` 仅从正确映射后的最大 PTS 向前推进；
8. ASR、`SentenceBuffer`、`PtsSubtitleStore` 和 UI PTS gate 保持不变。

重复分片应由 identity 去重，不应靠 PTS clamp 合并。若单个分片内部的原始解码 PTS 非法回退，可在局部添加单调安全保护，但不得修改正常跨分片时间关系。

## 错误处理

- 单次列表抓取或分片解码失败沿用现有重试行为，不清空连续时间轴。
- 一个分片只有成功产出音频后才标记为已处理。
- continuity 元数据矛盾时，不把新窗口映射到已输出 PTS 之前；创建新 epoch 并继续领先解码。
- 不因普通列表刷新、暂时无新分片或一次网络错误重建 epoch。

## 测试设计

所有新增核心测试均为纯 JVM 测试，不依赖 Android 解码器。

### 解析器测试

- 区分明确 `MEDIA-SEQUENCE:0` 与 tag 缺失；
- 解析 discontinuity sequence；
- 把 `EXT-X-DISCONTINUITY` 关联到后继分片；
- 保留 URI、byte range 和 duration 标识字段。

### 连续时间轴测试

- 首次窗口按播放器目标建立一次锚点；
- `[100..104] → [101..105]` 保持重叠分片 PTS，并追加新尾段；
- 两分片滚动窗口连续多次刷新时，每个新分片只出现一次且 PTS 前进；
- `[100..104] → [108..112]` 的轮询跨段继续向前，不重新从零锚定；
- variable duration 在有数据时按实际时长累计；
- explicit discontinuity 创建新 epoch 且 PTS 不回退；
- media sequence 重置允许新 epoch 复用 sequence；
- 缺失 sequence 但 URI 重叠时延续；
- 缺失 sequence 且无重叠时保守重锚但不回退；
- 状态淘汰后普通滑窗仍正确。

### 选择与映射测试

- 规范化窗口仍选择覆盖 `current + leadTime` 的分片；
- 目标超过窗口末端时仍选择最新未处理尾段；
- 同 epoch 重复 identity 被抑制；
- 新 epoch 中复用 sequence 不被旧状态抑制；
- 连续窗口输出帧 PTS 与 `decodedUntilUs` 单调递增。

## 验收标准

- 无 PDT、两分片或多分片滚动直播列表持续刷新时，不再只循环显示少量旧字幕。
- 每个新媒体分片在同一 epoch 只进入 ASR 一次。
- 连续直播期间字幕 PTS 不回退、不因窗口刷新重新锚定。
- 字幕继续按配置的 lead time 提前生成并在播放位置到达时显示。
- PDT 路径及现有 fallback 行为不受影响。
- 修改文件通过仓库要求的静态复读检查：导入、类型、参数连接、协程/Composable 上下文及新增未使用符号均无明显错误。
- 按仓库约束不在本地执行 Gradle 编译或测试。
