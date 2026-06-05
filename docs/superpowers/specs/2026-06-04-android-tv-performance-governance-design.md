# Android TV 全面性能治理设计

## 背景

本项目是 Android TV Kotlin/Jetpack Compose 应用。本轮目标是一次性全面分析并修复会影响表现性能的问题，重点覆盖内存占用、渲染耗时、数据加载峰值内存、资源生命周期和长列表滚动/焦点导航性能。

用户选择“一次性全面重构”。执行上仍按独立子系统拆分，由 Sonnet 子代理承担执行/复核，我负责总体设计、集成、冲突处理和最终静态检查。

## 成功标准

- 修复高置信性能问题：WebView 生命周期释放、Activity Context 泄漏、Lazy key/contentType、网络连接复用、EPG/IPTV 大对象中间拷贝、无界缓存、线性匹配热点。
- 保持现有功能语义：频道切换、EPG、搜索、设置、WebView 播放行为不做产品改版。
- 不引入大型新架构：不改 DI、不迁移导航、不新增性能框架。
- 修改完成后重读所有 Kotlin 修改文件，静态检查导入、类型、Composable 上下文、effect key、生命周期释放、调用链参数和资源关闭。
- 按项目要求不本地编译；自检通过后立即提交。

## 架构与分工

### 1. Compose 渲染域

目标是减少列表/grid 的不必要重组、重测量、分配和焦点导航卡顿。

覆盖点：

- Lazy list/grid 使用稳定唯一 key，避免 `hash * 31 + index` 导致过滤/重排后全部 item 被视为新节点。但要注意某些地方hash可能不唯一，看怎么处理比较好。
- 为同质列表补充 `contentType`，让 Lazy layout 更好复用测量/布局结果。
- 减少 `handleKeyEvents` 等 TV 焦点工具在重组时构建大型对象/Map 的分配。
- 避免每个频道 item 都启动 EPG 轮询或预览抓帧造成并发压力，可以考虑一次性预加载策略，但要注意列表是需要都显示EPG的。
- 避免 layout 回调写入 observable state 造成额外重组。

### 2. 生命周期/内存域

目标是确保重量资源和 Activity 相关对象可及时释放。

覆盖点：

- `AndroidView` 中创建的 WebView/X5 WebView 在离开 composition 时显式停止加载、清空并 `destroy()`。
- VideoPlayer 相关类优先使用 `applicationContext`，避免播放器生命周期异常时持有 Activity。
- ViewModel companion/static instance 在 `onCleared()` 中释放；持有 Context 的地方使用 Application Context。
- 移除或释放 process-scope listener，避免 ViewModel 被单例回调闭包保留。
- 对无界缓存增加上限或过期清理，防止长时间运行的 TV 进程持续增长。

### 3. 网络/IO/缓存域

目标是降低请求开销、峰值内存和大文件加载时的 GC/OOM 风险。

覆盖点：

- 共享 `OkHttpClient`，避免每个请求创建连接池、线程池、DNS、CookieJar。
- 本地 file/content/asset URI 避免不必要的 `readBytes()` 全量读入。
- GZIP EPG 流使用缓冲，并确保底层 `ResponseBody`/stream 生命周期正确关闭。
- EPG 刷新避免 `ByteArrayOutputStream -> toByteArray -> ByteArrayInputStream` 的双份字节数组中转。
- IPTV 刷新尽量从 `encodeToString/decodeFromString` 改为 stream API，减少大频道列表的中间 `String`。

### 4. 索引/状态域

目标是把高频线性扫描和批量状态写入改为低成本路径。

覆盖点：

- EPG 匹配由首次渲染时线性扫描改为加载时构建索引，降低频道列表首次显示和滚动时延迟。
- ChannelAlias 由多轮线性扫描改为标准化字符串索引。
- Settings 批量 refresh 使用单次 snapshot 或单一状态对象更新，减少设置页重组风暴。
- HttpServer 中阻塞 I/O callback 的 `runBlocking` 改为更结构化的异步处理；如库约束不允许，则只做不改变语义的低风险改动。

## 改动原则

- 每个改动必须能直接解释为降低内存占用、减少渲染耗时、减少 GC、减少阻塞或修复资源泄漏。
- 不做无关 UI 改版、主题改版、导航改版或配置重命名。
- 中风险项采用局部接口变更，不扩大到无关调用链。
- 对可能改变加载时机的逻辑保持原行为优先，例如预览仍应在用户停止滚动或聚焦后出现。
- 资源关闭优先使用明确所有权：谁创建谁释放，避免过早关闭调用方仍需读取的 stream。

## 子代理执行策略

- Sonnet 子代理按子系统执行，避免多个代理同时修改同一文件。
- 每个子代理的任务输入必须包含：目标文件/域、允许修改范围、禁止本地编译、返回变更摘要和风险点。
- 我负责合并与二次审查；如果代理建议冲突，以最小行为变更和资源所有权清晰为准。
- 实现后再派独立 Sonnet 做 code review，重点审查资源关闭、Compose key 唯一性、Context 泄漏、缓存边界和调用链兼容性。

## 验证计划

由于项目指令禁止本地编译，验证以静态检查和人工路径说明为主：

1. 重读所有修改后的 Kotlin 文件。
2. 检查导入、类型签名、调用方/被调方参数、未使用变量、Composable 调用上下文。
3. 检查 `LaunchedEffect`/`DisposableEffect` key 是否稳定且不会漏清理。
4. 检查 WebView、ResponseBody、InputStream、Player、listener 和 CoroutineScope 的所有权与释放。
5. 检查 Lazy key 是否稳定唯一，避免 index key 和重复 key 崩溃。
6. 检查 stream 改造不会在调用方消费前关闭底层流。
7. 提交前运行独立 Sonnet code review；只采纳可验证且不扩大范围的问题。

## 风险与缓解

- **流式缓存改造风险：** 可能过早关闭 stream 或破坏原子写入。缓解：保留原 temp-file/atomic rename 语义，明确 stream 所有权。
- **WebView destroy 风险：** attached 状态下 destroy 可能异常。缓解：先停止加载、清空、从父容器移除或捕获已知释放异常。
- **Lazy key 风险：** hash 可能碰撞。缓解：优先使用现有稳定字段；必要时使用复合 primitive/string key。
- **ViewModel static 清理风险：** 过早清空可能导致下一次 composition 重新创建并丢失瞬时状态。缓解：只在 `onCleared()` 清理，并保持原 viewModel scoping。
- **状态拆分风险：** 影响 UI 订阅路径。缓解：只拆有明确性能收益的状态，其他批量更新用 snapshot 包裹。

## 非目标

- 不新增 benchmark 模块或 baseline profile。
- 不做 Material/视觉重设计。
- 不迁移到 Hilt/Koin 或重写导航。
- 不改业务规则、频道源协议或 EPG 匹配语义。
- 不本地编译项目。
