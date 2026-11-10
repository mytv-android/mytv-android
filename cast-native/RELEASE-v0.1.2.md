# Cast AirPlay native runtime 0.1.2

Gitee release tag:

```text
cast-airplay-v0.1.2
```

Upload these four assets to that release (已汇总在 `dist/cast-airplay-v0.1.2/` 目录，整目录直接上传即可).
The application has no runtime manifest; the URLs and SHA-256 values are compiled into
`CastAirPlayRuntimeManager.kt`, which downloads `libcastairplay-<abi>.so` directly (bare `.so`, no
archive) into `filesDir/cast-airplay/<abi>/`.

最低 Android 7.0（API 24）：libcrypto 3.5.5 以 `__ANDROID_API__=24` 档静态链入（复用
php_wrapper 的 OpenSSL 前缀），libcastairplay.so 运行期 NEEDED 仅系统库（libc/libm/libdl/liblog），
构建期已按白名单校验；静态库符号经 `-Wl,--exclude-libs,ALL` 本地化（同 php_wrapper），
.dynsym 仅导出 libplay/JNI/dnssd 自身符号，不与同进程 VLC/IJK/PHP 组件的 TLS 栈符号串味。

| ABI | Asset | Size | SHA-256 |
|---|---|---|---|
| armeabi-v7a | `libcastairplay-armeabi-v7a.so` | 3,374,640 B (3.2 MB) | `3e53fde73383e79df89acc23b365e17c0ddae9fe150792532b7e96743012968e` |
| arm64-v8a | `libcastairplay-arm64-v8a.so` | 5,123,888 B (4.9 MB) | `9e5f408af56a9be9403f4d03db075fba2ab110022c7b5a73533dcdcf368d3c2e` |
| x86 | `libcastairplay-x86.so` | 4,686,248 B (4.5 MB) | `8d7f3325178755de2151db800d3c152ec2d4deb4e187ac00de23309e2b9bd0e1` |
| x86_64 | `libcastairplay-x86_64.so` | 5,507,680 B (5.3 MB) | `22092fbaf387847fdf2b0fee9b0719ef900b3d7cbb66e29f48a39137206cbcfd` |

## 上传指引（GitHub mytv-lib）

1. 本机构建：`bash cast-native/build.sh`（四 ABI 全量，结尾打印与上表一致的 SHA-256）。
2. 在 `mytv-android/mytv-lib` 仓库创建 tag `cast-airplay-v0.1.2` 并发布 release
   （旧 tag `cast-airplay-v0.1.0/v0.1.1` 保持不动；需同步改
   `CastAirPlayRuntimeManager.VERSION` 与 `SHA256_BY_ABI`，本版已完成）。
3. 上传 `cast-native/dist/<abi>/libcastairplay-<abi>.so` 四个文件，保持文件名不变。
4. 验证：应用内「设置 → 组件下载 → AirPlay 投屏组件」下载安装后，重开投屏接收开关，
   logcat 出现 `AirPlayNative: loaded castairplay from component dir`。

## 0.1.2 变更（三项增强）

- **AirPlay 视频推送控制（scrub/rate/playback_info/EOS）**：
  - `on_video_scrub` / `on_video_rate`（http_handlers.h 的 POST /scrub?position=、/rate?value=）
    原样上抛为 `AirPlayNative.Listener.onVideoScrub/onVideoRate`；CastReceiverService 经与播放
    请求同一条 Activity Intent 通道（`PlayerActivity.EXTRA_AIRPLAY_COMMAND`，SINGLE_TOP 走
    onNewIntent 不重建）转发进 PlayerActivity，落到 VideoPlayerState 的 pause/play/seekTo。
    无活跃推送会话时记日志忽略。
  - `on_video_acquire_playback_info` 回填会话状态：position = 锚点（start_position/scrub/rate
    时刻的已知位置）按最近 rate 线性外推，rate = 最近一次 /rate 值；时长无法获知（libplay 不
    解析 HLS）恒 0 占位。无活跃会话时保持原占位值。
  - 新增 `AirPlayNative.notifyEos()`（JNI `raop_handle_eos`，uxplay video_eos_watch_callback
    同款触发点）：用户退出播放页（MainActivity.onResume → CastReceiver.start 的既有调用点）
    时结束推送会话，iPhone 端正确收尾。g_hls_session_active 守卫，不影响镜像会话。
- **h265 镜像支持**：dnssd features bit42（SupportsScreenMultiCodec）置 1（uxplay `-h265`
  同款开关；uxplay.cpp 实证无 raop_set_plist("h265") 项，编码协商走 video_set_codec 回调）。
  `video_set_codec` 对 H265 放行（返回 0），`video_process` 不再丢弃 h265 帧；首帧参数集按
  HEVC NAL type（VPS=32/SPS=33/PPS=34）扫出整块作 csd-0（MediaCodec HEVC 约定），
  `onVideoStart` 增加 isH265 参数，CastMirrorActivity 按协商编码选 "video/avc" / "video/hevc"
  建 MediaCodec。解码器缺失仍降级为该流黑屏 + 日志，不崩（Miracast 不受影响，仍 AVC）。
- **A/V NTP 音画对齐**：libplay 回调本就携带 `ntp_time_local`（raop_ntp.c 换算到本机
  CLOCK_REALTIME 的采集时刻，音视频同源，无需给 libplay 打补丁）。视频帧 PTS 上抛
  （`onVideoData(data, ptsUs)`），Kotlin 渲染层换算到 System.nanoTime 单调时钟后叠加
  AudioTrack 缓冲时延补偿（音频走 write 堵写自然节奏、恒定滞后缓冲时长，隐式主时钟），
  经解码器透传在 `releaseOutputBuffer(index, ptsNs)` 按 vsync 定时呈现，视频不再随到达
  时刻自由跑。PTS 不可用（NTP 未同步）时退化为到达时刻（旧行为）。
- JNI Listener 签名变更：`onVideoStart(+isH265)`、`onVideoData(+ptsUs)`、
  `onPlay(+startPositionSec)`，新增 `onVideoScrub/onVideoRate` 与 `notifyEos()`。
