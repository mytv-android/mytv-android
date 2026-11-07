# 高性能计算下沉 Rust（JNI 桥接）方案

日期：2026-11-07。分支：beta。源码基线：bc4cfacc（下文 `EpgParser.kt` 行号为本方案同一提交改动后的位置）。

下文的收益判断来自源码中的工作量（分配、遍历、复制次数），不是设备实测。具体倍数以第一期的模拟器 A/B 数据为准。

## 结论

- 本仓库只有一处明确值得下沉：**XMLTV 节目单解析**。它是唯一同时满足"输入大、纯 CPU、产出可压成紧凑数据"的路径。Rust 的独有收益是解析期零 Java 分配（不触发 GC、不和 `:player` 播放线程抢 CPU），以及按字节做词法分析。
- JNI 只调一次：Rust 读 XML 文件 → 写二进制缓存 `.epgb` → 返回两个计数。native 侧不创建 Java 对象、不回调、调用之间不保留状态。
- 读缓存留在 Kotlin（含第二期 mmap 懒加载）。读路径轻，又要在主进程和 `:player` 两个进程里共享，跨 JNI 换不来收益。
- 产物沿用仓库已有模式：本机交叉编译四 ABI，`.so` 预编译后提交进 jniLibs（仓库已提交 79 个 `.so`），CI 不改。加载失败或运行出错自动回退现有 Kotlin 解析。
- 播放列表解析、音频 DSP 先测再定；视频解码/增强、网络、哈希、拼音搜索、EPG 匹配不下沉。

## 已定事项

1. **title/desc 按 `lang` 选择**（原实现读的是名为 `zh` 的属性，XMLTV 的语言属性叫 `lang`，语言优先从未生效）。规则：
   - 首选语言 = App 语言；未设置 App 语言时取系统语言。
   - 只比较语言子标签：界面语言是 `zh-Hans`，节目单常写 `lang="zh"` / `"zh-CN"` / `"zh_CN"`，都算匹配（下划线先换成连字符）。整 Locale 比较永远不相等。
   - 同一节目内，第一个匹配首选语言的 title/desc 胜出；没有匹配时取第一个 title、第一个非空白 desc。
   - **Kotlin 路径已在本提交按此实现**（`EpgParser.kt:74-84`、`:143-163`），Rust 实现以它为对齐基准。
2. **Kotlin 回退路径的时间解析**：原来每个时间串新建一个 SimpleDateFormat（每个节目两次），本提交改为每份节目单各建一个带时区、一个不带时区的实例（`EpgParser.kt:21-38`）。解析语义不变。

## 一、热点盘点

| 候选 | 现状 | 下沉价值 |
|---|---|---|
| XMLTV 解析 | 节目对象 copy 1~2 次（`EpgParser.kt:148/159`），`groupBy`、`sortedBy`、`map` 再遍历三遍（`:191`）；KXmlParser 经 Reader 逐字符解码 | **高** |
| EPG 缓存往返 | 刷新后整份编码成 JSON 临时文件（`EpgRepository.kt:72-90`），再 `readBytes` → 整串 `String` → `decodeFromString`（`:157`）。峰值堆 = 解析对象 + JSON 字节 + JSON 字符串 + 解码对象；主进程（`MainViewModel.kt:313`）和 `:player`（`PlayerViewModel.kt:331`）各解一份 | 高（换格式本身 Kotlin 也能做） |
| M3U/TXT 解析 | 每条 `#EXTINF` 跑 8 个正则（`M3uIptvParser.kt:310-317`）；分组配置逻辑多且有单测 | 中，先测 |
| 音频 DSP | 响度均衡逐样本循环（`LoudnessBalanceAudioProcessor.kt:106/129/215`）；16k 重采样写了三份（`AsrPipeline.kt:348`、`VadDetector.kt:316`、`SherpaOnnxASREngine.kt:394`） | 低到中，可能只在 32 位盒子上有感 |
| gzip / SHA-256 | `XmlGzEpgFetcher.kt:21` 的 GZIPInputStream 底层是 native zlib；MessageDigest 由 BoringSSL 实现 | 无 |
| 频道搜索 / EPG 匹配 | `ChannelSearchIndex` 每个目录建一次；`EpgList.kt:35` 已是哈希索引 + LRU | 无 |
| 解码、渲染、超分 | 已在 IJK、VLC、Media3、ncnn Vulkan | 已是 native |

## 二、架构

```
rust-core/                       ← 与 cast-native/、php_wrapper/ 同级
  Cargo.toml                     workspace
  .cargo/config.toml             各 target 链接参数（16KB 页对齐、build-id）
  crates/mytv-core/              纯 Rust：xmltv 解析、.epgb 写入；不依赖 jni，Windows 主机直接 cargo test
  crates/mytv-jni/               cdylib → libmytv_core.so：JNI_OnLoad、RegisterNatives、catch_unwind
  fixtures/                      测试样本 + 大样本生成脚本
  build.ps1                      四 ABI 编译 → 校验 → strip → 拷入 jniLibs
core/data/src/main/jniLibs/<abi>/libmytv_core.so    ← 预编译提交
core/data/.../data/rust/RustCore.kt                 ← 加载、ABI 版本校验、external 声明
core/data/.../repositories/epg/EpgBinary.kt         ← .epgb 读取（第二期改 mmap 懒加载）
```

不新建 Gradle 模块：调用方都在 core:data，tv 本来就依赖它。

选型取舍：

- **手写 JNI（jni crate），不用 UniFFI**：UniFFI 走 JNA，要额外依赖和生成代码，而接口一共只有 2 个函数。
- **不用 rust-android-gradle 插件**：要求 CI 装 Rust，违背"不改 CI"。
- **选 Rust 不选 C++**：节目单来自任意网络源，是不可信输入。C/C++ 解析器的内存错误可能被远程利用，安全 Rust 没有这个问题。

## 三、JNI 边界规则

1. 粗粒度：一次调用完成整件事，循环里不跨 JNI。
2. 大输入传文件路径或 DirectByteBuffer，不先读进 Java 堆。
3. native 不创建 Java 对象、不回调 Java。R8 只需保留 `RustCore` 一个类。
4. 第一期不使用 handle，不存在释放时机问题。
5. 每个入口 `catch_unwind`，错误抛 `java.lang.IllegalStateException`（系统类，不需 keep 规则）；Kotlin 捕获后写 App 自己的 Logger（logcat 里的 Rust 日志进不了设置页日志）。因此 `panic = "unwind"`。
6. 取消：Kotlin 传 1 字节 DirectByteBuffer 作取消标志，协程取消时写 1；Rust 每约 4K 条节目检查一次后返回。
7. `RegisterNatives` 注册，`.so` 只导出 `JNI_OnLoad`，不和同进程 IJK/VLC/PHP/AirPlay 符号冲突。另设 `nativeAbiVersion()`：与 Kotlin 常量不一致即视为不可用并回退，防止"签名改了、`.so` 没重编"（Vulkan 运行库 0.1.1 踩过）。
8. Rust 内部不开线程；调用方在注入的 dispatcher 上执行。

## 四、第一期：XMLTV → `.epgb`

```
缓存的 xml 文件
 └ RustCore.xmltvToEpgb(xmlPath, tmpPath, tzTable, preferredLanguage, cancelFlag) → [频道数, 节目数]
     quick-xml 按字节解析 → 手写时间解析 → 每频道内按 start 稳定排序 → 字符串去重 → 写 tmp
 └ Kotlin rename(tmp → <source>.epgb)        原子替换，另一进程不会读到半个文件
 └ EpgBinary.read → 现有 EpgList 对象（对外 API 不变）
     频道标准名（ChannelAlias.standardChannelName）在这一步补，别名表只在 Kotlin 维护一份
失败或库不可用 → 原 EpgParser.fromXml + JSON 缓存
```

只切换 XML / XML.gz 源；DIYP、JSON 模板、Stalker 源保持 JSON 缓存。

### 与 Kotlin 行为逐条对齐

- **时间**：去空白后不足 14 位或非法 → 0；含空格或长于 14 位按 `yyyyMMddHHmmss Z` 解析，否则按设备时区解析 `yyyyMMddHHmmss`。设备时区由 Kotlin 用 `TimeZone.getOffset` 采样前后 30 天的分段表传入，Rust 不带时区数据库。`source.timeZoneOffset` 在解析时直接加上，省掉 `shiftTimeZone` 的整份复制。非 `±HHMM` 的时区写法（如 `GMT+08:00`）以设备影子对比结果为准。
- **title/desc**：按"已定事项 1"的规则；首选语言由 Kotlin 传入（与 Kotlin 路径取值一致）。
- **频道过滤**：只收在 `<channel>` 中出现过且有 display-name 的频道的节目；出现在频道定义之前的节目被丢弃；programme 的 `channel` 属性先按原值查表、命中后再 trim。重复的频道 id 各自保留并共用同一份节目。
- **编码**：强制 UTF-8，非法字节替换为 U+FFFD；实体、数字字符引用、CDATA 解码。
- 现在任一处抛异常整份失败；Rust 更宽松时允许多解出内容，不允许少解。

### `.epgb` v1 格式（小端）

| 段 | 内容 |
|---|---|
| 头部 | magic `MYTVEPG\0`、版本号、频道数、节目数、各段偏移、payload xxh64 |
| 频道 | idStr、logoStr（无 = 0xFFFFFFFF）、nameStart、nameCount、progStart、progCount（均 u32） |
| 名称 | u32 字符串引用 |
| 节目 | startAt i64、endAt i64、title u32、desc u32，每条 24 字节；同频道连续存放，频道内按 start 有序 |
| 字符串池 | 偏移表 + UTF-8 字节，去重（同一节目名每天重复出现） |

校验失败删缓存重拉；不认识的版本号按过期处理。

### Kotlin 接入草图

```kotlin
object RustCore : Loggable("RustCore") {
    private const val ABI_VERSION = 1
    val isAvailable by lazy {
        runCatching { System.loadLibrary("mytv_core"); nativeAbiVersion() == ABI_VERSION }
            .onFailure { log.w("Rust 核心库不可用，回退 Kotlin", it) }.getOrDefault(false)
    }
    @JvmStatic private external fun nativeAbiVersion(): Int
    /** @return [channelCount, programmeCount]；失败抛 IllegalStateException */
    @JvmStatic external fun xmltvToEpgb(
        xmlPath: String, outPath: String, tzTable: LongArray, preferredLanguage: String, cancelFlag: ByteBuffer,
    ): LongArray
}

// 取消桥接，只用协程公开 API
suspend fun convert(...) = coroutineScope {
    val flag = ByteBuffer.allocateDirect(1)
    val watcher = launch { try { awaitCancellation() } finally { flag.put(0, 1) } }
    try {
        withContext(ioDispatcher) { RustCore.xmltvToEpgb(xml, tmp, tz, lang, flag) }
    } finally {
        watcher.cancel()
    }
}
```

### 收益（工作量口径）

- 解析期 Java 分配从"每节目若干中间对象 + 字符串"降到 0。
- 刷新和冷启动都不再有 JSON 的整文件 byte[] 与整串 String，堆峰值下降。
- 最终对象数不变（第一期 API 不变）；字符串去重让重复节目名共享一个 String。

## 五、第二期：mmap 懒加载（按第一期数据决定）

目标：EPG 不再整份常驻 Java 堆，主进程和 `:player` 共享同一份物理页（页缓存，可回收）。

- 纯 Kotlin，无新增 JNI：`FileChannel.map(READ_ONLY)`。`EpgProgrammeList` 本身是 `data class EpgProgrammeList(val value: List<EpgProgramme>) : List<EpgProgramme> by value`（`EpgProgrammeList.kt:11`），把 `value` 换成按下标从映射区解码的 `AbstractList`，51 个使用 EpgList 的文件不用改。
- 需排查：`Epg` / `EpgProgrammeList` 是 data class，`equals` / `hashCode` 会遍历整表；查对 EpgList 做 `==`、`distinctUntilChanged` 或作 remember key 的地方。
- 其他源补 Kotlin 版 `.epgb` 写入器，两个写入器用同一组 `fixtures/*.epgb` 金样对齐。
- 硬约束：被映射的文件不能原地截断或覆盖（会 SIGBUS），只能写新文件再 rename；删除缓存（unlink）没问题。
- 进入条件：第一期后大源（如 5k 频道 / 10 万节目）的 EPG Java 堆占用在 2GB 盒子上仍构成压力。

## 六、第三期候选（测出问题才做）

- **音频 DSP**：DirectByteBuffer 零拷贝、每缓冲区一次调用，顺带合并三份 16k 重采样。32 位要用 `thumbv7neon-linux-androideabi` 才有 NEON（默认 `armv7-linux-androideabi` 不开）。先用 simpleperf 看音频线程 CPU 占比。
- **播放列表**：更划算的是先在 Kotlin 把 8 个正则合成一次属性扫描，仍慢再考虑 Rust。

## 七、构建与交付

- **工具链（本机一次性）**：rustup stable + `aarch64-linux-android`、`armv7-linux-androideabi`、`i686-linux-android`、`x86_64-linux-android`；cargo-ndk 4.1.2；NDK 与 cast-native 相同（29.0.14206865）。Rust 支持 NDK 支持的全部 API 级别，minSdk 23 可用。
- **依赖（2026-11 当前稳定版，动手时锁定）**：jni 0.22.4（相对 0.21 改动大，按 0.22 文档写）、quick-xml 0.42、xxhash-rust。
- **release profile**：`opt-level = 3`、`lto = "fat"`、`codegen-units = 1`、`panic = "unwind"`、`debug = "line-tables-only"`。未 strip 的 `.so` 按版本另存（不入库），供 ndk-stack 反查；build.ps1 用 `llvm-strip` 后再拷入 jniLibs。
- **链接参数**：`-Wl,-z,max-page-size=16384`（64 位必须）、`-Wl,--build-id`。
- **编译**：`cargo ndk -t armeabi-v7a -t arm64-v8a -t x86 -t x86_64 -P 23 -o <staging> build --release -p mytv-jni`
- **build.ps1 校验**（照 cast-native）：
  - `llvm-readelf -d`：NEEDED 只允许 libc、libm、libdl、liblog
  - `llvm-readelf -l`：64 位 LOAD 段按 0x4000 对齐
  - `llvm-nm -D --defined-only`：只导出 `JNI_OnLoad`
  - 打印每个 ABI 的大小与 SHA-256，写入 `rust-core/BUILD-INFO.md`（含 rust-core 源码树 git 哈希）
- **提交**：Rust 源码、四个 `.so`、Kotlin 接入在 beta 上同一个提交，避免 `.so` 与签名错位；ProGuard 加 `-keep class com.github.mytv.core.data.rust.RustCore { native <methods>; }`。APK 仍由 CI 构建。
- 不新增设置项，不涉及网页面板与文档站同步。
- 体积：universal APK 带四份，单 ABI 包带一份；单份大小以首次构建为准。

## 八、验证

1. **主机测试**：Windows 上对 mytv-core 跑 `cargo test`。样本覆盖全部对齐条款，外加截断文件、非法 UTF-8、无时区、重复频道 id、多语言 title/desc（含 `zh`、`zh-CN`、`zh_CN`、`en`、无 `lang`）。
2. **设备影子对比**：debuggable 构建在刷新时额外跑一遍 Kotlin 解析，比较频道数、节目数与内容摘要，不一致写 Logger。稳定两个版本后删除。
3. **模拟器 A/B**：OOM 实验室 AVD；宿主机 http.server 提供大样本 XMLTV，经 `/api/configs` 设源；对比刷新期 `dumpsys meminfo` Java 堆峰值、logcat GC 次数、"节目单xml解析完成"耗时日志，主进程与 `:player` 各测一遍。
4. **真机**：32 位系统盒子（armeabi-v7a）验证加载与解析；Android 6.0.1 验证 `.epgb` 读取的 UTF-8 解码，只走 `String(bytes, off, len, UTF_8)` 堆数组路径（6.0.1 的 CharsetDecoder 对切片有坑）。
5. **回退演练**：删掉某 ABI 的 `.so` 或改 ABI 版本号，确认走 Kotlin 路径且功能完整。

## 九、风险

| 风险 | 对策 |
|---|---|
| 行为与 Kotlin 不一致 | 对齐条款 + fixtures + 设备影子对比 |
| `.so` 与 Kotlin 签名错位 | ABI 版本校验后自动回退；同一提交 |
| native 崩溃拖垮进程 | catch_unwind；解析逻辑全为安全 Rust，unsafe 只在取 DirectByteBuffer 地址处 |
| 符号冲突 | 只导出 `JNI_OnLoad` |
| mmap 文件被覆盖导致 SIGBUS（第二期） | 只写新文件 + rename |

## 十、顺序与工作量

| 步骤 | 内容 | 估时 |
|---|---|---|
| 0 | 装工具链、搭 workspace、build.ps1、RustCore 加载与版本校验 | 0.5~1 天 |
| 1 | XMLTV→`.epgb`、Kotlin 读取、XML 源切换、回退、fixtures、影子对比 | 3~5 天 |
| 1.5 | 模拟器 A/B + 真机验证，出数据 | 1 天 |
| 2 | mmap 懒加载 + Kotlin 写入器（按数据决定） | 3~5 天 |
| 3 | DSP / 播放列表（按数据决定） | 视情况 |
