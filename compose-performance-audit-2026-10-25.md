# Compose 性能静态审计

审计日期：2026-10-25。分支：beta。源码基线：becdbc1b。

原始审计结论：优先处理线路探测的无界读取、多屏播放器监听累积、弹窗注册表残留，其后处理主线程读取和解析、节目指南滚动计算，以及通用组件的组合开销。

用户随后授权修复全部已确认问题。下面保留基于 becdbc1b 的原始问题与定位，原行号不代表修改后的文件位置。实现状态见文末，不应将原始问题清单解读为当前仍全部存在。

下文的工作量来自源码和调用链，不是设备性能测量。优先级 P1 表示资源持续增长或明显功能风险，P2 表示确定的主线程工作或状态缺陷，P3 表示可优化但尚未测得用户可感知影响。遵照项目要求，没有本地编译、运行 Android 测试、启动模拟器或推送。

## 范围与构建基础

| 项目 | 核实结果 |
|---|---|
| 自有 Compose 源码 | tv 中 237 个含注解文件，core/designsystem 中 3 个，core/data 中 Logger 1 个，共 241 个 |
| 统计口径 | 文件数包含预览、辅助函数、属性 getter 和仅含 composable lambda 类型的文件，不代表生产可达函数数 |
| 审阅方式 | 主会话审阅共享组件及主要热路径，子任务审阅剩余 199 个 tv 文件与设计系统文件，随后主会话复核报告中的主要调用链 |
| 排除范围 | media 等第三方子模块、生成代码、构建输出、技能文档、网页面板及文档站 |
| Kotlin / Compose | 编译器插件声明 2.4.20；BOM 2026.09.00 的本地缓存 POM 对应 runtime、foundation、ui 1.12.1 |
| Strong Skipping | 按编译器版本默认启用，未发现显式关闭配置。未执行编译器报告验证 |
| 发布压缩 | release 开启 minify 和资源收缩，但共用 ProGuard 文件含全局 -dontoptimize |
| 基线配置 | 已有手写 baseline-prof.txt 与 ProfileInstaller。不能误报为缺失，未核验发布 APK 中的实际安装结果 |

配置依据：[版本目录](gradle/libs.versions.toml:6)、[release 配置](tv/build.gradle.kts:61)、[ProGuard 规则](tv/proguard-rules.pro:46)、[基线文件](tv/src/main/baseline-prof.txt:1)。

全部检查类别均已覆盖：状态与稳定性、布局测量、惰性列表、动画、副作用与线程、绘制与图片、自定义修饰符。

## 需要优先处理的问题

1. **P1：线路延迟检测会读取完整直播响应。**
   打开线路面板且未关闭延迟检测时，每个已组合或预组合线路项启动请求，并读取整个响应为字符串。持续发送的 HTTP 直播流没有正常结束点，会不断积累响应数据，无法及时得到延迟结果。共享客户端未设置整个请求的时限，等待响应头阶段的取消处理也不能保证后续阻塞读取被及时终止。
   应改为有界的首字节或小样本探测，设置整个请求时限，关闭响应，并让取消覆盖读取阶段。不要为了测延迟下载完整流。
   依据：[线路项](tv/src/main/java/com/github/mytv/android/ui/screensold/channelline/components/ChannelLineItem.kt:92)、[逐项启动入口](tv/src/main/java/com/github/mytv/android/ui/screensold/channelline/components/ChannelLineItemList.kt:71)、[请求帮助函数](core/data/src/main/java/com/github/mytv/core/data/network/OkHttpExtensions.kt:174)。

2. **P1：多屏播放器在组合期间重复注册监听。**
   聚焦、静音等状态变化会再次执行组件函数，向同一个播放器追加 ready、buffering、error 监听。监听容器不去重，只在播放器释放时清空。一次错误会执行累积的回调，多次修改可播放记录和线路索引，可能跳过线路，甚至绕回原线路。
   应按播放器实例注册并清理监听，长期回调读取最新参数。不能仅搬进每次重组都执行的 SideEffect。
   依据：[重复注册位置](tv/src/main/java/com/github/mytv/android/ui/screen/multiview/components/MultiViewItem.kt:122)、[监听存储](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/VideoPlayerState.kt:328)、[错误分发](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/VideoPlayerState.kt:394)。

3. **P1：弹窗注册表缺少随组件离开的清理。**
   弹窗可见时直接在组合体中追加记录，不可见时只移除第一个匹配项。节目详情的调用方在关闭时直接移除整个弹窗组件，因此不执行不可见分支，旧记录和捕获的内容仍留在注册表。反复打开会累积记录，同一可见组件再次执行也可能追加同键项。
   应把注册、更新、注销绑定到组件生命周期，并保证同键唯一。宿主还应持有自己的注册表，避免使用共享默认实例承载不同界面。
   依据：[注册表实现](tv/src/main/java/com/github/mytv/android/ui/material/Popup.kt:110)、[横屏条件调用](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/EpgGuideScreen.kt:443)、[竖屏条件调用](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/EpgGuidePortraitScreen.kt:173)。

4. **P2：发布配置全局禁用了 R8 优化。**
   release 虽加载优化版默认规则，项目规则仍含 -dontoptimize。它位于旧 X5 注释段，但作用域不是 X5 包，而是整个应用。因此当前压缩开关不能证明已启用完整代码优化。
   应核对 JNI、反射与浏览器保留规则后移除全局限制，并通过 CI 发布构建验证。不能承诺具体提速，也不应未经验证直接删除所有保留规则。
   依据：[全局限制](tv/proguard-rules.pro:42)、[release 引用](tv/build.gradle.kts:65)。

5. **P2：推送页在主线程周期性全量刷新配置。**
   页面停留期间，即使没有设置变化，也会调用完整 refresh。它刷新全部状态代理，并反序列化收藏、历史、节目源、预约及解码配置等集合。结果相等只避免发布新状态，不避免读取、解析和分配。项目已存在按 key 的本进程与跨进程变更通知。
   应依赖已有通知；若需要进入页面时校准，单次执行即可，不保留无变化时的全量轮询。
   周期：1 秒。
   依据：[轮询](tv/src/main/java/com/github/mytv/android/ui/screen/push/PushScreen.kt:40)、[全量刷新](tv/src/main/java/com/github/mytv/android/ui/screen/settings/SettingsViewModel.kt:272)、[集合解码](tv/src/main/java/com/github/mytv/android/ui/utils/Configs.kt:787)、[通知](core/data/src/main/java/com/github/mytv/core/data/utils/SPBackend.kt:47)。

6. **P2：服务页在主线程读取每个服务的状态文件。**
   Python/PHP 服务页循环直接调用同步刷新函数，每个服务执行文件存在检查、全文读取和 JSON 解析。刷新函数还逐项复制状态 Map。页面所属 Activity 停止后，单靠组合生命周期不会自动停止这段轮询。
   应把完整扫描放入注入的 IO 调度器，构造好结果再发布，并随可见生命周期暂停。保留现有状态轮询功能。
   周期：3 秒。
   依据：[页面轮询](tv/src/main/java/com/github/mytv/android/ui/screen/settings/subcategories/SettingsPythonServiceScreen.kt:87)、[Python 扫描](tv/src/main/java/com/github/mytv/android/python/PythonServiceManager.kt:484)、[PHP 扫描](tv/src/main/java/com/github/mytv/android/php/PhpServiceManager.kt:126)。

7. **P2：日志页第一次取快照仍阻塞组合线程。**
   初始 remember 直接读取 Logger.history。该 getter 在锁内枚举跨进程日志文件、读行、解析、排序和去重。随后协程又立即在 IO 线程读取一次。后续刷新已移到后台，但首次读取没有。
   应从空列表或已有内存快照开始，由后台任务完成首次读取。日期格式化器也可按语言环境复用。
   依据：[初始快照](tv/src/main/java/com/github/mytv/android/ui/screen/settings/categories/SettingsLogScreen.kt:38)、[日志 getter](core/data/src/main/java/com/github/mytv/core/data/utils/Logger.kt:71)、[文件解析](core/data/src/main/java/com/github/mytv/core/data/utils/Logger.kt:129)。

8. **P2：解码器信息页在主线程枚举并查询全部编解码器。**
   LaunchedEffect 内没有切换调度器。帮助函数先为全部编解码器构造详细模型，再过滤编码器。能力查询还对多档分辨率逐个执行。
   应后台完成枚举与模型构造，再一次发布列表，并尽早过滤无需展示的编码器。仅加 LaunchedEffect 不等于后台执行。
   依据：[页面调用](tv/src/main/java/com/github/mytv/android/ui/screen/settings/subcategories/SettingsDecoderInfoScreen.kt:93)、[枚举实现](core/data/src/main/java/com/github/mytv/core/data/utils/CodecUtil.kt:18)、[能力查询](core/data/src/main/java/com/github/mytv/core/data/utils/CodecUtil.kt:152)。

9. **P2：二维码换主题时，新状态没有对应的新初始化和动画任务。**
   二维码状态按 colorScheme 重新创建，但内容初始化只以文本和纠错等级为 key，动画任务只以 Unit 为 key，派生帧状态也记住了旧实例。二维码页面保持打开时切换深浅主题，会得到未初始化的新状态，旧动画仍引用旧状态。部分颜色缓存同样遗漏了颜色输入。
   应让初始化、帧循环和派生状态跟随实际状态实例，或保留状态实例并显式更新配色。保留现有形状与动画。
   依据：[状态创建](core/designsystem/src/main/java/com/github/mytv/core/designsystem/qrcode/MaterialShapeQrState.kt:664)、[初始化和帧循环](core/designsystem/src/main/java/com/github/mytv/core/designsystem/qrcode/MaterialShapeQr.kt:62)、[旧实例捕获](core/designsystem/src/main/java/com/github/mytv/core/designsystem/qrcode/MaterialShapeQr.kt:115)。

10. **P2：二维码初始化把编码和渲染对象构造放在主线程。**
    内容更新同步执行二维码编码，建立嵌套 SnapshotStateList 占用矩阵，反复扫描矩阵并分配渲染器、画笔和颜色过滤器。旧系统还为渲染器复制 Drawable。成本随二维码矩阵大小增长。
    应后台准备编码与形状布局，用普通构造期集合保存占用信息，完成后统一交给 UI。不要让后台任务与绘制线程并发修改同一个 Drawable。
    依据：[同步调用](core/designsystem/src/main/java/com/github/mytv/core/designsystem/qrcode/MaterialShapeQr.kt:62)、[矩阵和多轮扫描](core/designsystem/src/main/java/com/github/mytv/core/designsystem/qrcode/MaterialShapeQrState.kt:199)、[渲染器构造](core/designsystem/src/main/java/com/github/mytv/core/designsystem/qrcode/MaterialShapeRenderer.kt:41)。

11. **P2：普通列表项的派生状态缓存了过期颜色和形状。**
    颜色、形状由普通参数计算，却包装在 derivedStateOf 中，外层 remember 没有包含这些参数。主题变化而聚焦、选中和启用状态不变时，仍使用旧颜色或形状。派生状态还增加了无必要的快照对象。
    应用普通局部计算；需要缓存的形状使用完整输入 key。不要以新增稳定性注解掩盖问题。
    依据：[颜色缓存](tv/src/main/java/com/github/mytv/android/ui/material/ListItem.kt:70)、[形状缓存](tv/src/main/java/com/github/mytv/android/ui/material/ListItem.kt:80)、[内容颜色](tv/src/main/java/com/github/mytv/android/ui/material/ListItem.kt:96)。

12. **P2：节目指南进入时遍历全部节目生成日期。**
    remember 避免普通重组时重算，但首次进入和节目单变化时仍在组合线程遍历整个节目单，对每个节目执行日历归零操作。复用 Calendar 减少了对象数，没有移走全量 CPU 工作。
    应在数据准备阶段计算日期索引，或后台计算后发布。需要保持本地时区和初始回看日期的行为。
    依据：[日期计算](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/EpgGuideScreen.kt:180)。

13. **P2：节目指南横向滚动仍对每行全量扫描节目块。**
    滚动位置变化使派生计算失效。每个已组合频道行遍历当天全部 uiBlocks，重算像素边界，并新建可视块列表、Pair 和 Triple。即使可视范围结果没有变化，计算本身仍执行。
    应在节目或尺寸变化时预计算边界，以二分定位可视范围，避免每次滚动全量重建。保持现有预热区和严格可聚焦区，不直接缩小预热范围来换性能。
    工作量：每次滚动更新约 O(R × B)，R 为已组合行数，B 为每行节目块数；可视块分配约 O(R × V)。
    依据：[滚动派生计算](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:546)。

14. **P2：语音识别模型删除在 UI 回调中同步执行。**
    组件页和语音识别设置页确认删除后直接递归遍历并删除模型目录，完成前 UI 回调无法返回。应后台删除，并在结果返回后更新状态与提示。
    相关的小问题是把全局 revision 拼进每个模型行的 key。任一模型下载结束或删除都会更换所有模型行身份，重新建立焦点与组件状态。应保留模型 ID 作为 key，用独立可观察状态刷新安装状态。
    依据：[组件页删除](tv/src/main/java/com/github/mytv/android/ui/screen/settings/categories/SettingsComponentsScreen.kt:163)、[另一删除入口](tv/src/main/java/com/github/mytv/android/ui/screen/settings/SettingsScreen.kt:973)、[同步删除实现](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/player/ASRModelManager.kt:83)、[全局 revision key](tv/src/main/java/com/github/mytv/android/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt:463)。

## 次要优化、排除项与验证边界

以下项目有源码依据，但不应与持续资源增长同等排序。

- **主题图片。** 自定义大 Base64 图片在组合阶段完整解码，且不走整页背景缓存。主题取色函数还独立完整解码网络或本地背景，没有降采样。选择主题与 Activity 主题响应均可触发取色任务，旧任务没有取消或最终主题校验。应异步、有界解码并合并取色任务，避免旧任务回写新主题。内置 Base64 PNG 已检查，均为 5×5，不能将它们说成大图瓶颈。依据：[组合期解码](tv/src/main/java/com/github/mytv/android/ui/screen/components/AppScreen.kt:541)、[取色任务](tv/src/main/java/com/github/mytv/android/ui/screen/settings/categories/SettingsThemeScreen.kt:250)、[完整解码](tv/src/main/java/com/github/mytv/android/ui/screen/settings/categories/SettingsThemeScreen.kt:304)。

- **通用点击修饰符。** 按键实现已迁移到 Modifier.Node，但默认触摸分支仍调用 composed 版 clickableNoIndication。频道行、设置行等重复挂载点仍承担组合作用域和状态持有成本。可迁移为节点实现，保留单击、双击、长按、最新回调、触觉和遥控语义。依据：[旧实现](tv/src/main/java/com/github/mytv/android/ui/utils/ModifierUtils.kt:529)、[调用分支](tv/src/main/java/com/github/mytv/android/ui/utils/ModifierUtils.kt:770)。

- **经典面板尺寸回写。** 左侧渐变宽度由布局计算，再经尺寸回调写入状态，右下渐变在组合期读取。两片渐变同时存在且宽度变化时，会增加后续组合及遮罩构造。可将宽度读取推迟到绘制，不能改掉渐变交叠处的现有效果。此处未证明存在无限循环，也不能声称整棵界面每帧重组。依据：[布局回写](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/ClassicChannelScreen.kt:685)、[组合期读取](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/ClassicChannelScreen.kt:614)、[遮罩创建](tv/src/main/java/com/github/mytv/android/ui/material/VideoOverlayScrim.kt:115)。

- **竖屏圆角动画。** animatedCorners 在组合期读取各角动画值并返回新 Corners，调用方每帧创建形状。可以让形状或绘制节点延迟读取动画，但必须保留现有形变、裁剪和边框。不能为了优化删除 Expressive 动画。依据：[动画返回值](tv/src/main/java/com/github/mytv/android/ui/screen/components/portrait/PortraitConnectedButtonGroup.kt:94)、[形状消费](tv/src/main/java/com/github/mytv/android/ui/screen/components/portrait/PortraitPressable.kt:122)。

- **不交互 Surface 的额外状态。** 即使不可聚焦且没有外部交互源，也创建交互源、焦点和按下订阅及 transition。低性能路径还为直接取值或常数创建 derivedStateOf。可给确实不交互的路径减少这些对象，不能影响外部交互源和颜色过渡。依据：[共享 Surface](tv/src/main/java/com/github/mytv/android/ui/material/Surface.kt:172)。

- **不使用约束的子组合与过宽监听。** 主题设置的两个 BoxWithConstraints 没有读取约束，普通布局即可。频道卡片的全局坐标回调只为聚焦时取尺寸，可用尺寸回调或按需节点查询；其 ValueRef 不是 Compose State，不能误报成状态回写循环。依据：[主题选项](tv/src/main/java/com/github/mytv/android/ui/screen/settings/categories/SettingsThemeScreen.kt:458)、[频道卡片](tv/src/main/java/com/github/mytv/android/ui/screen/channels/components/ChannelsChannelItem.kt:124)。

- **网页内核重复读静态资源。** 系统内核与 X5 界面在组合函数每次执行时读取并解析同一黑名单 asset。初始进入、加载可见性或显示比例变化会重做这些工作，可缓存解析结果与主机查找。进度文案在子作用域读取，不能声称每个进度回调都会重组整个界面。依据：[系统内核](tv/src/main/java/com/github/mytv/android/ui/screensold/webview/WebViewScreen.kt:94)、[X5](tv/src/main/java/com/github/mytv/android/ui/screensold/webview/WebViewScreen_X5.kt:104)、[资源读取](tv/src/main/java/com/github/mytv/android/ui/screensold/webview/WebViewScreen.kt:452)。

- **重复列表准备。** 搜索已防抖并移到后台，但每个有效查询仍重复隐藏规则处理、正则构造和拼音转换，可按目录及配置缓存搜索索引。播放器收藏和历史 provider 每次调用都复制频道，可按来源变化缓存结果。订阅源项用 indexOf 找索引，可直接使用 itemsIndexed。隐藏分组 provider 每次把 Set 转 List 再查询，可保留 Set。依据：[搜索](tv/src/main/java/com/github/mytv/android/ui/screen/search/SearchScreen.kt:142)、[播放器 provider](tv/src/main/java/com/github/mytv/android/ui/screen/player/PlayerScreen.kt:75)、[订阅源索引](tv/src/main/java/com/github/mytv/android/ui/screen/settings/subcategories/SettingsIptvSourceScreen.kt:157)、[隐藏分组转换](tv/src/main/java/com/github/mytv/android/ui/screen/settings/SettingsScreen.kt:514)。

明确未报告为问题的情况：

- 同构列表的 null contentType 合法且可复用，不代表禁用了复用。
- 普通 List 在 Strong Skipping 下可按引用比较，不建议全量添加稳定性注解或替换成 ImmutableList。
- Channel 与 ChannelGroup 的 hashCode 使用预计算值，不存在取 key 时递归哈希整个频道树的问题。
- 没有发现仍在执行的 SubcomposeAsyncImage 实现，搜索命中为历史注释。
- 内置主题没有 timestamp 占位符，不存在据此推断的内置背景持续刷新。
- 曾怀疑全部频道网格按项映射大收藏列表，但生产调用方没有传入收藏 provider，不能作为当前性能瓶颈报告。
- 现有进度条、旧频道缩放和多处偏移已在绘制或布局阶段读取动画值，不能仅因出现动画 API 就要求重写。
- 小型轨道选择器、轻量内存 StateFlow、预览函数和固定少量标签没有被当作重大热点。
- 备份、服务日志与服务删除中已后台执行的部分没有误报为主线程文件操作。

### 三个页面的定向复查

用户追加指定 ChannelScreen、ClassicChannelScreen、EpgGuideScreen 后，再次沿实际页面、列表、共享台标/节目状态与播放器调用链检查。这里的 ChannelScreen 是关闭经典面板后的新版选台浮层，不是主页 ChannelsScreen。基线仍为 becdbc1b，未修改应用源码，未本地编译或实机测量。

**ChannelScreen**

- **P2，台标没有接入实际滚动门槛。** ChannelItemGroupList、ChannelItemList、ChannelItemGrid 以及上层 MainContent 没有提供 LocalListScrolling。当前卡片走 ChannelLogo，再进入共享台标组件，因此拿到默认 false，只等待一帧和固定延时。只要条目仍留在组合中，列表继续滚动也可能开始请求和解码。应将外层分组和内层频道列表的滚动状态合并传下去，并在最终放行前确认仍处于停止状态。不能把“每个条目都会发网络请求”当作事实，Coil 缓存和条目提前移出组合都会影响实际请求数。依据：[分组列表](tv/src/main/java/com/github/mytv/android/ui/screensold/channel/components/ChannelItemGroupList.kt:97)、[频道横列](tv/src/main/java/com/github/mytv/android/ui/screensold/channel/components/ChannelItemList.kt:73)、[网格](tv/src/main/java/com/github/mytv/android/ui/screensold/channel/components/ChannelItemGrid.kt:93)、[共享台标门槛](tv/src/main/java/com/github/mytv/android/ui/screen/channels/components/ChannelsChannelItem.kt:373)、[默认值](tv/src/main/java/com/github/mytv/android/ui/utils/ListScrolling.kt:11)。

- **P2，频道网格的列表快照不会随外部数据更新。** 列表只按本地 key 记忆，key 只在本地收藏操作时增加。保持面板打开期间，网页面板修改收藏或目录更新不会使该快照失效，可能继续显示已删除的频道。应让数据快照本身成为更新依据，同时保留频道 key、滚动和焦点。依据：[缓存位置](tv/src/main/java/com/github/mytv/android/ui/screensold/channel/components/ChannelItemGrid.kt:62)、[唯一本地刷新](tv/src/main/java/com/github/mytv/android/ui/screensold/channel/components/ChannelItemGrid.kt:122)。

- **P2，共享节目缓存同时存在空转和过期问题。** 列表卡片调用 rememberEpgProgrammeRecent，effect 只按 enabled 启动。冷启动禁用节目单或加载一直失败、节目单列表保持空时，每个仍在组合中的频道项会持续重试，退避后间隔为 1 秒。首次取得非空对象后任务结束，后续节目单版本变化或节目跨界不会重新查询。非空节目单中没有匹配频道时，可能返回内容为空但非空引用的结果，此时会停止，不能笼统说所有无节目频道都无限轮询。应按节目数据版本和频道建立观察，关闭节目单时不启动，并在节目边界更新当前/下一档。依据：[卡片调用](tv/src/main/java/com/github/mytv/android/ui/screensold/channel/components/ChannelItem.kt:79)、[共享缓存](tv/src/main/java/com/github/mytv/android/ui/screen/channels/components/ChannelsChannelItem.kt:566)、[空列表返回](core/data/src/main/java/com/github/mytv/core/data/entities/epg/EpgList.kt:52)、[空结果对象](core/data/src/main/java/com/github/mytv/core/data/entities/epg/Epg.kt:35)。

- **确认正常与待测。** 卡片缩放已在 graphicsLayer 中读取。时钟和网速更新在各自组件内，不据此断言整个面板每秒重组。当前卡片不抓频道视频预览帧，不能套用主页网格的抓帧成本。全屏 haze 在非低性能设备仍启用，但未测量实际图层采样，不能仅凭 SurfaceView 不参与视频采样就承诺移除模糊完全无视觉变化。共享 composed 点击分支仍是较低优先级优化点。

**ClassicChannelScreen**

- **P2，预览源变化会重复去重原目录。** 开启“全部频道”时，allChannelsGroup 的 remember key 包含 previewIptvSource，计算却始终使用原 channelGroupList。源栏实际切换预览目标后，会重新筛选、展平和去重原目录，即使其内容没有变化。应按真正的目录输入、加密过滤和展示开关缓存，不以预览源焦点作为原目录计算的失效条件。这不是普通频道移焦时每次都全量重建。依据：[计算](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/ClassicChannelScreen.kt:173)、[预览源变化](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/ClassicChannelScreen.kt:330)、[去重实现](core/data/src/main/java/com/github/mytv/core/data/entities/channel/ChannelGroupList.kt:59)。

- **P2，未来节目行重复筛选完整预约列表。** 经典面板传入的预约 provider 每次调用都会按当前频道过滤全部预约。未来节目行分别为状态文字和颜色调用它，再查询节目标题，聚焦变化时又会重做。若本次组合有 V 个未来节目行、总预约数为 R，仅频道过滤就约有 2×V×R 次元素检查，并创建过滤结果。可按聚焦频道与预约快照预建标题集合，保持现有按标题匹配的语义。依据：[频道过滤 provider](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/ClassicChannelScreen.kt:569)、[逐行查询](tv/src/main/java/com/github/mytv/android/ui/screensold/epg/components/EpgProgrammeItemList.kt:139)、[文字和颜色重复读取](tv/src/main/java/com/github/mytv/android/ui/screensold/epg/components/EpgProgrammeItem.kt:75)。

- **P2，共享台标和节目状态问题同样存在。** 经典频道列表没有提供真实滚动门槛，频道行也无条件启用共享节目缓存。播放器页的收藏/历史 provider 还会每次调用都复制列表，而经典面板仅为检查是否为空也会调用它们。应缓存转换结果并复用，不需要删除模型稳定性注解。依据：[列表读取](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/ClassicChannelScreen.kt:196)、[播放器 provider](tv/src/main/java/com/github/mytv/android/ui/screen/player/PlayerScreen.kt:75)、[节目缓存调用](tv/src/main/java/com/github/mytv/android/ui/screensold/classicchannel/components/ClassicChannelItemList.kt:307)。

- **修正优先级。** 渐变宽度回写仍成立，但只有右下频道信息实际处于组合中，或其退场动画尚未结束时，相关读取才有影响。该信息默认关闭，不能将这处视为经典面板普遍卡顿根因。频道 FocusRequester 列表在同一目录移焦时复用，目录真实变化才会重新分配，不存在每次移焦全量创建的证据。分组哈希预计算、偏移动画延迟读取和等待面板动画结束后的焦点交接均保持正确，不建议改掉。

**EpgGuideScreen**

- **P1，Media3 预览准备任务没有跟随频道变化取消。** 焦点防抖本身正常，但通过防抖后，页面调用的 prepare 又在播放器作用域启动独立协程，没有保存任务或核验当前播放代数。连续切换频道，前一次地址解析尚未完成时，会累积准备任务；旧解析后完成可能重新设置旧媒体源。应让准备任务可替换、可取消，并在设置媒体源前核对最新目标。此结论限定 Media3，不推广为所有内核的问题。依据：[页面调用](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/EpgGuideScreen.kt:275)、[包装层转发](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/VideoPlayerState.kt:124)、[独立准备协程](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/player/Media3VideoPlayer.kt:889)、[可挂起地址解析](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/player/VideoPlayer.kt:581)。

- **P2，开启后台播放或画中画时可能留下隐藏预览流。** 从 MainScreen 内的节目指南启动 PlayerActivity，不会弹出原指南路由。预览沿用正式播放器的停止策略，后台播放或画中画开关可能使它不暂停，新播放页又启动目标流。应把“页面预览”与“正式播放”的后台策略分开。两个开关均关闭且正常触发停止时已有暂停逻辑；独立 EpgGuideActivity 返回既有 PlayerActivity 并被 CLEAR_TOP 销毁的路径，也不能算作残留。依据：[保留路由的启动入口](tv/src/main/java/com/github/mytv/android/ui/screen/main/MainScreen.kt:134)、[指南调用](tv/src/main/java/com/github/mytv/android/ui/screen/main/MainScreen.kt:435)、[共享后台豁免](tv/src/main/java/com/github/mytv/android/ui/screensold/videoplayer/VideoPlayerState.kt:623)。

- **P2，首屏与滚动仍有可避免的全量工作。** 上文的全节目日期计算和每行随滚动扫描 uiBlocks 均再次确认。网格首次构造匹配表时还会匹配当前分组全部频道，而非只匹配已组合行；外层重新执行时也会再次展平频道列表。可按数据快照缓存展平结果，把日期/匹配索引准备移到后台，并预计算节目边界。不能声称 remember 的匹配表在每次滚动都重建，它与行内滚动派生计算是不同作用域。依据：[日期计算](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/EpgGuideScreen.kt:180)、[展平与匹配表](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:108)、[滚动扫描](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:546)。

- **P2，逐行分组名查找结果根本没有使用。** 每个频道行首次组合或目录变化时遍历频道组寻找分组名，沿参数传到 ChannelNameBlock，但最终不显示也不读取。可以删除这条计算和参数链，不改变画面。依据：[查找](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:269)、[未消费的参数](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:762)。

- **P2，节目状态缓存不会随时间跨界更新。** 节目块的直播/已结束判断只按节目缓存，详情的直播/历史/未来判断也未包含时间。页面保持打开且节目实例不变时，跨过节目起止点不会刷新这些状态，即使因其他状态重组也可能沿用缓存。应采用节目边界或分钟级时间源，仅更新必要状态，并在执行操作时校验当前时间，不引入全网格每帧刷新。依据：[网格状态缓存](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideCombinedGrid.kt:835)、[详情状态缓存](tv/src/main/java/com/github/mytv/android/ui/screen/epgguide/components/EpgGuideProgramDetail.kt:53)。

- **横竖屏与入口边界。** 全目录日期扫描、全频道匹配表、横向块扫描和预览播放器问题属于横屏 Guide。竖屏 Guide 只匹配选中频道并按其节目分组，没有该预览播放器，不能照搬横屏结论。节目详情的 SimplePopup 残留则横竖屏都存在。指南行已有出现后延迟加载台标的门槛，不等于真实滚动停止。快速移焦的防抖已能取消尚未启动的预览，不应误报为每次方向键都立即拉流。正常退出组合时也有播放器释放逻辑。ChannelScreen 和 ClassicChannelScreen 的入口使用 PopupContent，不直接套用 SimplePopup 注册表残留结论。

专项验收状态：代码路径与状态模型已复核；未执行 Android 测试。目录缓存、空节目单重试和预约筛选次数用独立简化模型核对，它们不等同于 Compose 运行验证。未采集实际请求数、掉帧或内存增长数据。

验证记录：已完成参考文档读取、源码全范围审阅、重点调用链复核、内置 PNG 头尺寸检查及工作区差异检查。用独立的小型状态模型核对了弹窗注册表累积和重复错误监听的多次换线结果；这些模型不是 Android 测试。没有运行性能基准，不能据此给出毫秒、帧率或提速百分比。

原始报告生成前，应用源码和构建配置差异为空。用户原有 .claude/settings.json 修改、.claude/launch.json、1.log、LNSS.apk 均未改动。本报告为审计交付文件，不是设备性能基准。

## 授权修复后的实现状态

以下记录对应后续实现，不改变上文对原始缺陷的证据口径。

| 范围 | 已落实的修改 |
|---|---|
| 线路延迟检测 | 只取响应头，设置整个请求超时，先取消再关闭响应；取消不写成失败结果 |
| 多屏与弹窗 | 按播放器实例注册、释放监听；弹窗绑定组合生命周期，宿主隔离注册表并保留调用位置的 CompositionLocal |
| 预览播放 | Media3 准备任务可替换、取消并校验归属；隐藏指南预览停止加载，恢复后仅准备最新目标，不继承正式播放的后台豁免 |
| 设置页后台工作 | 去除推送页全量配置轮询；服务状态扫描、首次日志读取、解码器枚举和模型删除移到后台；服务与日志轮询跟随可见生命周期 |
| 二维码与主题 | 后台编码和构建独立渲染图，整体发布；主题变化不重建二维码状态；Base64 背景走异步尺寸感知解码，取色单独限尺寸并取消过时任务 |
| 选台列表 | 合并内外层滚动门槛，连续静止后才放行图片；收藏网格观察真实数据；节目缓存观察数据更新并在节目边界刷新，空数据不轮询 |
| 经典面板 | 缓存原目录去重结果、收藏/历史转换和频道预约标题；渐变宽度延迟到绘制读取，保留焦点交接与现有视觉 |
| 节目指南 | 后台准备日期、匹配表和节目布局；滚动范围使用预计算边界二分定位，保留原预热区和严格可聚焦区；节目状态随时间刷新；同频道/日期刷新保留原聚焦节点，加载完成更新仍聚焦的频道名详情，换频道/日期不发布过时结果 |
| 通用组件 | 修复 ListItem 颜色/形状旧捕获；简化非交互 Surface；点击修饰符改为可复用节点；圆角动画延迟到绘制阶段读取 |
| 重复准备 | 搜索复用目录/过滤快照索引；WebView 复用静态黑名单；复用格式化器，移除节目指南未消费的分组查找 |
| 构建配置 | 移除全局 -dontoptimize，保留 X5、JNI、JNA、播放器和运行库的定向规则 |

没有新增设置项、改变配置字段或面板接口，因此没有修改网页面板及文档站。

验证边界：完成源码差异、关键调用链、取消路径、参数连接与新增测试的静态复核。本地依赖二进制核对了 keyed SideEffect、Coil 请求构造及指针节点接口。差异格式、编码、重复导入与新增项目内导入目标检查通过。这些检查不能代替 Kotlin 编译或设备运行。

已补单元测试及 Compose/Android 回归测试源码，覆盖延迟探测、监听释放、弹窗清理、准备任务归属、主题切换与图片尺寸、节目缓存和边界、网格二分范围、搜索索引、点击回调和圆角绘制。节目指南另外补齐六项可控调度器测试，覆盖刷新期间焦点保留、加载中/空结果区分、聚焦频道信息更新、空刷新，以及切换日期/频道时取消旧任务。

实现阶段按项目约束未在本地编译 APK，未运行这些测试或执行性能基准。随后经用户授权推送，云端构建与电视模拟器验证结果如下；仍不提供帧率或提速百分比结论。

## 2026-10-25 云端构建与电视模拟器验证

提交 `23d2d203` 已推至配置上游和经授权的 origin，未更改 beta 上游。原上游 CI 因账户付款或额度限制未启动；[origin CI](https://github.com/ldm0206/mytv-android/actions/runs/40172548824) 成功，生成并安装 `3.0.0.2810` x86 original。

电视模拟器验证了隐藏节目表预览停止读流、返回前台恢复、线路探测及时关闭、经典与非经典选台、节目表分组日期及详情焦点、弹窗反复开关、主题和设置页。原配置及系统设置已恢复并逐项核对，没有 myTV fatal crash。循环音频测试源发生过时间戳回退及播放无进展超时，单独记录，不宣称长时播放全部通过。

新增单元和仪器测试仍未执行，同组合异步刷新竞态未通过 release 操作精确复现。完整结果、局限和证据见[模拟器验证报告](build/reports/compose-verify-23d2d203/verification-report.md)。
