# ASR 实时字幕方案对比:本仓库 vs mytv-android-tv-1.16.3-arm64-v8a-sdk23-original.apk

> 反编译日期:2026-07-07
> 工具:jadx 1.5.5 + apktool 2.11.1(JBR 21)
> 产物:`C:\PythonProject\_decomp\out-apktool\`(smali+资源+manifest)
> 说明:jadx 全量反编译两次均卡在加载阶段(7657 类),改用 apktool smali + 字符串/字段/调用图分析得出结论。Java 伪代码未落地,但 smali 已足够回答全部四个焦点问题。

## 0. 总体结论(先看这条)

**两个 APK 是同源不同分支**。外部 APK 的 `Application`/`MainActivity` 类名(`top.yogiczy.mytv.tv.MyTVApplication` / `MainActivity`)与本仓库完全一致,仅 applicationId 改为 `top.yogiczy.slcs.tv`。但 **ASR 实现是两套完全独立的代码**:

| 维度 | 本仓库(dev) | 外部 1.16.3 |
|---|---|---|
| ASR 引擎 | sherpa-onnx **双引擎**:OfflineRecognizer + **OnlineRecognizer 流式** | sherpa-onnx **仅 OfflineRecognizer**(binding 里 Online 类被裁掉) |
| 引擎类名 | `SherpaOnnxASREngine` / `SherpaOnnxStreamingASREngine` | `SherpaVadAsrEngine`(混淆为 `F6/o`) |
| 切句 | Silero VAD + SentenceBuffer + 流式 endpoint | Silero VAD + **SpokenLanguageIdentification 语种识别** |
| 音频 tap | **三路**:IJK native PCM hook / Media3 TeeDataSource+MediaCodec / VLC(占位) | **未发现任何 tap 实现**(无 TeeDataSource / BaseAudioProcessor / AudioRecord / IJK native hook) |
| 字幕精度 | 句子级 PTS,**按字符占比线性插值** | **token 级时间戳**(`getTokens()`+`getTimestamps()`),词级对齐 |
| 模型策略 | 单模型,运行时下载,40+ 可选 | **四模型**:manual / primary / fallback / detector,带兜底切换 |
| 翻译 | 百度 / 腾讯云 / MTranServer(官方 API + 签名) | **有道词典 webtranslate**(`dict.youdao.com/webtranslate`,web 端接口) |
| 线程模型 | Kotlin 协程 `Dispatchers.Default` + Channel | **单线程 ExecutorService** + 协程 Channel |
| .so / 模型分发 | .so 与模型全部运行时下载,反射注入 ClassLoader native path | 同(未深入对比) |
| 设置 UI | `SettingsVideoPlayerASRScreen` 暴露一堆开关(leadTime/silenceThreshold/引擎/模型列表) | strings.xml 无 ASR 相关字符串,入口极简或隐藏 |

**一句话**:本仓库走「流式 + 多路 tap + PTS 门控渲染」追求**低延迟抢先字幕**;外部 1.16.3 走「离线分段 + token 时间戳 + 多模型兜底 + 语种识别」追求**识别准确度和词级字幕精度**。两条路线哲学不同。

---

## 1. ASR 引擎与流式架构

### 本仓库(基线,来自 Explore agent 精读)
- **双引擎按 `isStreaming` 分发**(`ASRModel.kt:38`):
  - 离线 `SherpaOnnxASREngine`(`SherpaOnnxASREngine.kt:26`)封装 `OfflineRecognizer`,`recognize()` 整段送入段尾出结果。
  - 流式 `SherpaOnnxStreamingASREngine`(`SherpaOnnxStreamingASREngine.kt:31`)封装 `OnlineRecognizer` + 长驻 `OnlineStream`,`acceptWaveform` 内循环 `isReady→decode→isEndpoint`,`pollResult` 取增量文本,endpoint 后 `reset(stream)` 开新句。
- **流式 endpoint 三规则**(`:208-216`):rule1 静音 1.5s、rule2 检测到语音后静音 `silenceThresholdMs`(默认 650ms 可调)、rule3 单句最长 15s。
- **驱动**:`AsrPipeline`(`AsrPipeline.kt:81`)在 `Dispatchers.Default` 起 collector,`processStreaming`/`processWithVad`/`accumulateFixed` 三选一。
- **延迟优化(commit 2cc931aa / be1a491c)**:worker 取 task 前 `tryReceive` drain 只识别最新段丢弃积压(`:94-99`);`<200ms` 段不送;VAD 连续语音 ≥2.2s 主动 flush 强切;`playerPositionUsProvider` 改读主线程 500ms 快照避免 IO 线程触 ExoPlayer 单线程契约。

### 外部 1.16.3(反编译)
- **只有 `OfflineRecognizer`,完全没有 `OnlineRecognizer`**。证据:smali `com/k2fsa/sherpa/onnx/` 目录下只有 `Offline*` 系列 + `Vad`/`SileroVadModelConfig`/`TenVadModelConfig`/`SpokenLanguageIdentification`,**无任何 `Online*` 类**。而本仓库的 `sherpa-onnx-v1.13.3.aar` 解包后含完整 `OnlineRecognizer`/`OnlineStream`/`OnlineRecognizerConfig` 等。说明对方的 sherpa binding 被裁剪(R8 keep 规则或定制 aar),业务上**不具备流式增量能力**。
- **引擎类 `F6/o`(日志名 `"SherpaVadAsrEngine"`)**:构造函数 `<init>(scope, modelManager, manualModel, primaryModel, fallbackModel, detectorModel, int)` —— 接收 **4 个模型配置**。
- **多模型策略**:字段名直接揭示 `manualModel` / `primaryModel` / `fallbackModel` / `detectorModel`,具备主/备/检测器兜底切换。本仓库是单模型。
- **初始化协程 `F6/o.a()`** 建立:`Vad`、`SileroVadModelConfig`、`VadModelConfig`、`OfflineRecognizer`、`OfflineRecognizerConfig`、`FeatureConfig(IIFII)`、`SpokenLanguageIdentification`、`F6/c`(识别器封装)、`F6/p`(recognizer wrapper)。
- **`SpokenLanguageIdentification`** —— 本仓库没有。对方先做语种识别再选模型/字典,这是多语言频道的实用设计。
- **VAD 出段处理协程 `F6/o.c()`**:调 `SpeechSegment.getSamples()` 取每段 PCM float[],送 `OfflineRecognizer` 识别。结果经 `LL3/n0` Channel 输出。
- **线程**:`recognizerExecutor = Executors.newSingleThreadExecutor()`(单线程,串行识别),包成 `LI4/S`(协程 Dispatcher)。本仓库用 `Dispatchers.Default` 多线程。
- **VAD 常量**(构造函数里出现的浮点):`5.0f`/`3.0f`/`4.0f`/`2.2f`/`1000`/`256` —— 疑似 maxSpeechDuration=5s、maxSpeech=3s 等,与Silero VAD 标准参数量级吻合。本仓库 maxSpeechDuration=3.0s、windowSize=512。

### 差异要点
- 本仓库**有流式**,对方**没有**。流式是低延迟字幕的关键(增量出字),对方只能等 VAD 切段后整段识别,延迟下限更高。
- 对方**多模型 + 语种识别**,本仓库**单模型**。对方在多语言混播场景下准确度可能更高。
- 本仓库延迟优化做得更细(worker drain、PTS 快照、强切)。

---

## 2. 音频 tap 方案

### 本仓库(基线)
三路 tap,接口 `AudioTap` 暴露 `frames: SharedFlow<AudioFrame>`:
1. **`IjkNativePcmTap`** —— 依赖 **patched ijkplayer .so** 注册 `OnNativeAudioFrameListener`,native 侧已重采样到 16k/mono/s16le,约 50ms(20Hz)回调。HLS demux 比 audio output 领先 5-30s,是 ASR 抢先窗口。背压 `DROP_OLDEST`。
2. **`Media3SourceTapAudioTap`** —— 实现 `DataSource.Factory` 返回 `TeeDataSource`,`read()` 时 side-copy 字节,`close()` 时整段回调;`decodeJob` 在 `Dispatchers.IO` 用 `MediaExtractor`+`MediaCodec` 解码 segment(支持 TS 0x47 / fMP4 moof)。**PTS rebase**:首帧学习 offset,后续 `rebasedPts = rawPts - offset` 对齐播放器时钟。仅 `ASRMode == SOURCE_TAP_PREFERRED` 且 HLS/HTTP 流启用。
3. **`VlcAudioOutputTap`** —— libVLC 3.x 无公开 PCM 回调,当前 **no-op 占位**,等 libVLC 4.x。
4. **renderer 兜底**:`RealTimeASRProcessor` 继承 `BaseAudioProcessor`,在 ExoPlayer 音频管线 `queueInput` 复制 PCM 喂 pipeline,PTS 用 `chunkStartPtsUs + elapsed` 估算。
- 线程:tap 回调在 native audio thread / IO,`tryEmit` 到 `MutableSharedFlow(extraBufferCapacity=64)`,`AsrPipeline` 在 `Dispatchers.Default` collect。

### 外部 1.16.3(反编译)
- **未发现任何 tap 实现**。全工程 smali 中:
  - 无 `TeeDataSource` 子类 / `DataSource.Factory` 实现被业务层引用(Media3 DataSource 仅在 `HlsMediaSource$Factory` 内部使用,非 tap)。
  - 无 `BaseAudioProcessor` / `AudioProcessor` 子类。
  - 无 `AudioRecord`(系统录音)。
  - IJK 的 `IjkMediaPlayer.smali` 里**没有任何 `native`/`Native` 方法名** —— 说明对方 IJK 是**未打补丁的原版**,不具备 `OnNativeAudioFrameListener` 能力。本仓库的 `IjkNativePcmTap` 在对方根本不存在。
  - `MediaCodec`/`MediaExtractor` 的使用集中在 `d2.1/*`(实为 `LoudnessCodecController` 响度管理,API 34+)和视频解码路径,与 PCM tap 无关。
- **PCM 来源未完全定位**。`F6/o`(SherpaVadAsrEngine)持有两个 `LK4/f`(Channel) `r` 和 `s`,`c()` 协程从某处收 PCM 喂 VAD。生产者不在 `J6/l`(VideoPlayer,无 audio/pcm/tap 字段)也不在 `E6/j`。最可能是 ExoPlayer 某个被混淆的回调(如 `AudioSink.Listener` 或 `AnalyticsListener.onAudioPositionDiscontinuity`)往 Channel 发数据,但 smali 层未能定位到明确的 `trySend`/`send` 调用点。
- **架构推断**:对方可能根本不 tap 播放器实时 PCM,而是**离线/延迟识别**——等一段音频缓冲好后整段送 VAD。这与「无 OnlineRecognizer + 离线分段」一致:对方不追求「抢先字幕」,而是「分段准确识别」。

### 差异要点
- 本仓库 tap 是**核心特色**(三路 + renderer 兜底 + PTS rebase),对方**几乎不存在 tap 设施**。
- 这直接导致:本仓库能做 PTS 门控抢先渲染,对方做不到(或不需要)。
- 对方 PCM 入口是本次反编译**唯一未完全闭合**的环节,建议后续用 jadx Java 伪代码或动态 frida hook 进一步确认。

---

## 3. 字幕与翻译链路

### 本仓库(基线)
- **PTS 对齐**:`PtsSubtitleStore`(`TreeMap<Long,String>` + `synchronized`,`floorEntry(ptsUs)` 查询,MAX=200,过期 30s)。`VadDetector` 用 `pendingStartPtsQueue: ArrayDeque<Long>` 把语音段起始 PTS 与段配对,续段修复把 `endPts` 补入空队列。
- **SentenceBuffer**:segmentMode 按标点 `。！？.!?…` 拆子句,按字符占比线性分配 PTS;流式 partial 不拆句直接 emit 同 PTS 让 store 覆盖。
- **PTS 门控渲染**(`VideoPlayer.kt:92-120`):`asrUseGatedDisplay=true` 时 `triggerCues` 用 `currentPosition + leadTimeMs` 查 store 拼双语。**门控降级**:若 `floorEntry.key` 比查询点旧超 5s,回退 `lastASRText` 直显,避免新结果被门控压住时持续显旧句。门控仅 SourceTap 路径开。
- **翻译**:三引擎全云端 HTTP——百度(`BaiduTranslationEngine`,OAuth token 缓存)、腾讯云 TMT(`TencentTranslationEngine`,TC3-HMAC-SHA256 签名)、MTranServer(自建,`zh→zh-Hans, yue→zh-Hant` 映射)。每引擎 `RateLimiter` Mutex 保证 ≥1s 间隔。仅对 `isFinal=true` 终态句翻译,partial 不烧 API。

### 外部 1.16.3(反编译)
- **token 级时间戳**:`F6/c`(离线识别器封装)在识别完成后读 `OfflineRecognizerResult.getTokens()[String]` 和 `getTimestamps()[float]`,构造 `F6/b`(`(String,String,String,List<String> tokens, float[] timestamps)`)。这是**词级时间戳**,可做词级字幕卡拉OK式对齐。本仓库只取 `text`,不取 timestamps。
- **结果事件 `E6/l`**:`(startPts:J, endPts:J, text:String, lang:String, ?, ?, tokens:List, timestamps:float[])` —— 完整 PTS 时段 + token 时间戳包,对外发射。
- **字幕 cue `E6/c`**:`(start:J, end:J, text:String)` 标准时段,`E6/j.c(String,J,J,J,J,Z)` 做时间区间裁剪(`coerceIn` + 减 200ms 偏移)生成 cue。
- **字幕渲染**:`a3.1/*` 一堆 `StaticLayout`/`Rect` 类是自建字幕文本布局(非 Android 系统字幕)。但 `a3.1/j` 不直接引用 ASR 类,说明 ASR 文本经 `E6/c` cue 进入**通用字幕管线**,与渲染解耦。
- **翻译走有道 webtranslate**:全工程唯一翻译 API 域名是 `https://dict.youdao.com/webtranslate` + `https://dict.youdao.com/webtranslate/key` + `https://fanyi.youdao.com`。**没有**百度 fanyi-api、腾讯 tencentyun、TC3-HMAC 签名、MTranServer 的任何痕迹。这是有道词典**网页版接口**(非官方付费 API),可能依赖 cookie/mtrace 反爬,稳定性和合规性弱于本仓库的官方 API。
- **未发现 PTS 门控渲染**:`J6/l`(VideoPlayer)smali 中无 `gated`/`leadTime`/`pts` 相关方法或字段。对方不做门控抢先,字幕按 cue 时段正常显示即可。

### 差异要点
- 本仓库**句子级 PTS 线性插值 + 门控抢先渲染**;对方**token 级时间戳,词级对齐,无门控**。前者重「快」,后者重「准」。
- 翻译:本仓库**官方 API(百度/腾讯/MTranServer)+ 限速 + 仅终态句**;对方**有道 web 端接口**。本仓库更工程化、更合规。
- 对方 token 时间戳是**本仓库可借鉴的能力**——`SherpaOnnxASREngine` 目前丢弃了 `getResult().timestamps`,若启用可做词级高亮/更精细 PTS。

---

## 4. 模型加载与 native 库

### 本仓库(基线)
- **sherpa-onnx v1.13.3**,.so 通过 `packaging.jniLibs.excludes` 从 APK 排除,运行时按 ABI 从 Gitee releases 下载 `sherpa-onnx-runtime-v1.13.3-<abi>.tar.bz2` 到 `filesDir/sherpa_libs/<abi>/`,SHA256 校验。`SherpaNativeLoader.ensureLoaded()` 顺序 load `libonnxruntime.so` → `libsherpa-onnx-jni.so`。**关键技巧** `addNativeLibraryDir`:反射注入 `PathClassLoader.pathList` 的 `nativeLibraryDirectories`(API≤26)/ `nativeLibraryPathElements`(API≥27),让 sherpa Java 类 companion 里的 `System.loadLibrary("sherpa-onnx-jni")` 找到下载目录下的 .so。
- **模型**:`ASRModel`(`id/name/language/size/downloadUrl/modelType/modelDir/isStreaming/category`),`ASRModels.available` 列 **40+ 模型**,从 GitHub releases 下载 tar.bz2 解压到 `filesDir/asr_models/`。`ASRModelManager.getModelDir` 解析路径。
- **build.gradle**:`implementation(libs.sherpa.onnx)`(`tv/build.gradle.kts:226`)引入 AAR(.so 被 excludes)。VLC/IJK .so 同样 excludes 运行时下载。

### 外部 1.16.3(反编译)
- **native 库清单**(APK `lib/arm64-v8a/`,单 ABI):
  - `libsherpa-onnx-jni.so`(22MB)—— sherpa-onnx JNI,版本未直接标注,但 binding 类集合(含 `TenVadModelConfig`、`SpokenLanguageIdentification`、`OfflineQwen3AsrModelConfig`、`OfflineFireRedAsr*`、`OfflineDolphin*`、`OfflineMoonshine*` 等)比本仓库 aar 更新或同代。本仓库 aar 也含 `TenVadModelConfig`,基本同源。
  - `libijkffmpeg.so`(6.4MB)+ `libijkplayer.so`+`libijksdl.so` —— IJK 播放器(但 **未打 PCM hook 补丁**)。
  - `libmpv.so`(5.5MB) —— mpv 播放器(本仓库未用 mpv)。
  - `libavcodec/libavformat/libavfilter/...` —— 完整 ffmpeg(被 ijk/mpv 共用)。
  - `libav3a_binaural_render.so`(2.1MB) —— 音频 3D 双耳渲染(本仓库无)。
  - `libproot.so`+`libloader.so`+`libtermux-exec.so` —— **反常组合**,疑似 termux/proot 容器能力(本仓库无),可能与某些高级功能有关。
  - `libsentry.so`+`libsentry-android.so` —— Sentry 崩溃监控(本仓库无)。
- **assets 里无任何模型文件**(无 `.onnx`/`.tflite`/`paraformer`/`zipformer` 等)。仅 `assets/remote-configs/index.html` + `dexopt/baseline.prof`。说明模型也是运行时下载,与本仓库一致。
- **模型管理 `G6/k`**(modelManager):字段 `(logger, file:File, ...)` + 静态 `c:G6/e`/`d:G6/d`/`e:Set`,方法 `c/d/e/f`。`LG6/d`(单个模型配置)字段含 `f:String`(modelDir 或 url)。`LG6/k` 被 `F6/o` 和 `E6/j` 持有。
- **模型加载细节**未深入(同源,本仓库基线已覆盖 `.so` 反射注入机制,对方大概率一致)。

### 差异要点
- native 库:对方多 **mpv + av3a 双耳渲染 + proot/termux + sentry**;本仓库更精简(IJK + Media3 + VLC,无 mpv/proot/sentry)。
- sherpa-onnx .so 与模型均运行时下载,双方一致。
- 模型策略:对方**四模型(manual/primary/fallback/detector)**,本仓库**单模型**——对方更适合不稳定网络/多语种场景。

---

## 5. 可借鉴点(按价值排序)

1. **token 级时间戳**(对方 `F6/c` 读 `getTokens()`+`getTimestamps()`):本仓库 `SherpaOnnxASREngine` 当前丢弃该信息。启用后可做词级 PTS 对齐 / 卡拉OK式高亮,提升字幕精度。**低成本高收益**。
2. **多模型 fallback**(对方 primary/fallback/detector):本仓库单模型,网络或模型异常时无兜底。可引入「主模型失败→fallback 模型」策略。
3. **SpokenLanguageIdentification 语种识别**:多语言频道场景下,先识别语种再选模型/字典,提升准确度。本仓库目前靠用户手选模型。
4. **单线程串行识别 ExecutorService**(对方 `recognizerExecutor`):本仓库用 `Dispatchers.Default` 多线程,识别任务可能并发抢占 CPU 导致抖动。对方单线程串行更稳定(但吞吐低)。可作为一个可选模式。
5. **TenVad**(新一代 VAD):本仓库 aar 已含 `TenVadModelConfig`,但 `VadDetector` 仍用 Silero。可评估 TenVad 准确度。

## 6. 本仓库相对优势(保持)

1. **流式 OnlineRecognizer** —— 增量出字,延迟下限远低于对方离线分段。
2. **三路音频 tap + PTS rebase + 门控渲染** —— 抢先字幕能力是对方没有的。
3. **延迟优化细节** —— worker drain 旧段、主线程 PTS 快照、VAD 强切续段修复、门控过时回退。
4. **翻译链路工程化** —— 官方 API + 限速 + 仅终态句,比对方有道 web 端接口合规且稳定。
5. **设置 UI 完备** —— leadTime/silenceThreshold/模型列表全暴露给用户调优;对方设置入口极简。

---

## 附录:反编译产物位置与混淆类映射

- APK:`C:\PythonProject\mytv-android-tv-1.16.3-arm64-v8a-sdk23-original.apk`(88MB)
- apktool 产物:`C:\PythonProject\_decomp\out-apktool\`(smali + res + manifest + lib)
- jadx 产物:**未生成**(两次全量反编译均卡在加载阶段,smali 已足够)
- 关键混淆类映射:
  - `F6/o` = `SherpaVadAsrEngine`(VAD+离线识别调度器,日志名直出)
  - `F6/c` = 离线识别器封装(读 tokens/timestamps,setConfig)
  - `F6/p` = OfflineRecognizer wrapper(持 recognizer + String)
  - `F6/b` = 识别结果中间 DTO`(String,String,String,List<String>,float[])`
  - `F6/f` = PCM 段描述`(int,double,double,float,boolean)` + static `float[]`
  - `F6/n` = `F6/o` 的协程 lambda(持 Vad + Channel)
  - `E6/j` = ASR 顶层管理器(创建 F6/o,时间裁剪,字段 j=F6/o, n=Job)
  - `E6/l` = ASR 结果事件`(startPts,endPts,text,lang,?,?,tokens,timestamps)`
  - `E6/c` = 字幕 cue`(start,end,text)`
  - `J6/l` = VideoPlayer(Media3 ExoPlayer,DASH/HLS/RTSP,持 E6/j)
  - `G6/k` = modelManager,`G6/d` = 单模型配置
  - `a3.1/*` = 字幕文本布局(StaticLayout/Rect,与 ASR 解耦)
- 翻译:有道 webtranslate(`dict.youdao.com/webtranslate` + `/key`)
- 包名:`top.yogiczy.slcs.tv`(本仓库 `top.yogiczy.mytv.tv`),Application/MainActivity 类名一致 → 同源不同分支
