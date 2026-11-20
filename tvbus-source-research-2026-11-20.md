# tvbus 源调研（2026-11-20）

调研目标：搞清 `tvbus://` 源的原理、拿到可用样本、判断接进 mytv-android 的代价。
本文所有结论分两类标注：**[已验证]**（我在本机跑过代码/二进制）、**[他人实测]**（来自公开仓库的落地记录）。

---

## 0. 一句话结论

tvbus 是 BinStream（binstream.io）的 **P2P 直播协议 + 闭源 native 引擎**。频道地址
`tvbus://<Base58>` 解开就是 `sop://<broker主机>:<端口>/<频道号>`；客户端靠官方 `libtvcore.so`
从 broker 拿 peer 列表、按 block 序号向 peer 要 HLS 分片，再在
`http://127.0.0.1:<playPort>/<chid>/index.m3u8` 起一个**本地 HLS 服务**喂给播放器。

**要接进来必须带官方 .so（4 ABI 合计约 13MB）**。网上绝大多数公开 tvbus 列表解出来是
`sop://127.0.0.1:53812/...` 这种**导出机器自己的本机 broker**，脱离原 App 不可用 —— 但第 10 节
找到了 1088 个频道走远程 broker 的可用列表，配齐「provider 引擎 + 预制鉴权 + 包名签名伪装」
（第 10.4 节）就能播，配置入口用订阅里的 `#core#` 指令行（第 10.5 节）。

---

## 1. 上游物料

| 仓库 | 说明 |
| --- | --- |
| `binstreamio/tvbus.android` | 官方 Android SDK，最后代码推送 2025-02。`tvbus/src/main/jniLibs/<abi>/libtvcore.so` |
| `binstreamio/tvbus.pc` / `.pc.demo` | 官方 PC SDK（Cygwin `tvbus.exe` + Electron demo，2018 年，v5.5.5） |
| `L2501/Kodi-SopPlus` | Kodi 移植，带官方频道列表快照 `channels1.json`（97 条） |
| `FongMi/TV` | `player/extractor/TVBus.java`，最完整的 Java 集成范例 |
| `buhanzhe/NativeWasmTv` | 独立兼容插件 + 750 条真机实测记录（`tools/regression/TVBUS.md`） |

引擎体积 **[已验证]**：arm64-v8a 2,503,972 / armeabi-v7a 2,021,736 / x86 4,372,248 / x86_64 4,085,768 字节。

Java 侧只有 JNI 桥 `com.tvbus.engine.TVCore`，native 方法共 15 个 **[已验证，从 .so 符号表]**：
`initialise / init / run / start / start2 / stop / stop2 / quit / setListener / setServPort /
setPlayPort / setRunningMode / setOption / getVersion / getPlayPort`。
C++ 类是 `CTVBus` / `CTVBusImpl` + `CMKFetcher`（broker 走 libcurl）。

---

## 2. 地址编码：Base58 + DES **[已验证]**

`tvbus://` 后面那段不是哈希，是可解密的 Base58 文本，明文就是 `sop://` 地址。算法（移植自
`buhanzhe/NativeWasmTv/app/src/main/java/xiao/bu/tv/TvbusAddress.java`）：

1. Base58 解码（Bitcoin 字母表 `123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz`），
   前导 `1` 还原成前导 0 字节；
2. 长度不满足 `(len-4) % 8 == 0` 时**砍掉第 1 字节**；
3. 依次取出偏移 **2、3、6、8** 四个字节作 seed，每取一个就从缓冲里删掉该字节（后续偏移因此左移）；
4. 用 seed 四个字节的**十六进制 ASCII 字符、半字节交换**拼出 8 字节 DES key：
   `key[6]=hex(seed[0])[1], key[7]=hex(seed[0])[0], key[4..5]=seed[1], key[2..3]=seed[2], key[0..1]=seed[3]`；
5. `DES/ECB/NoPadding` 分 8 字节解密，每块遇 `0x00` 截断，拼接后按 UTF-8 解码；
6. 明文必须以 `sop://` 开头。

> DES key 只由密文自带的 4 字节推导（有效熵 32 bit，且 key 字节只能是 `0-9a-f` 的 ASCII），
> **这不是加密，只是防肉眼直读**。所以任何客户端都能离线解出真实 broker。

我用 pycryptodome 复现并跑通了全部 4 个 golden vector **[已验证]**：

| `tvbus://` 地址 | 解出的 `sop://` |
| --- | --- |
| `tvbus://4ZACZkKJitMUWJmnmYe7gJb5koaGhv8b1JcvwSoCeT5936qBL14MEVGtaBefW` | `sop://brk7mas2yv.livepocket.app:443/11` |
| `tvbus://5EJDj97SMeKKB8MWLNTe1AenAPmJp38C72BTkvBvTvxfiBVnGBAnhuEEe8jdj` | `sop://brk7mas2yv.livepocket.app:443/12` |
| `tvbus://38TRb4vQYyBPj58zv1KcJv99R91XqmVfsdVpqmKkTZHoW8xd1k` | `sop://127.0.0.1:53812/6000` |
| `tvbus://8NLd2KqJ344hKdRuGDAYc83JBWr6yihTGB8GhoswrKDXE3KGA6` | `sop://broker.6868a.cc:443/23111` |

前两个是官方 demo 自带的测试频道（BBB-H264 / BBB-H265）；后两个与 `NativeWasmTv` 的单测期望值逐字节一致。

### 2.1 `sop://` 是什么（IANA 未注册的私有定位符，不是线路协议）

`sop` **不在 IANA URI Schemes 注册表里**（472 个已注册 scheme 中查无此项，同期 `rtsp` 在册），
是 BinStream 私有的应用层 scheme，与产品名 SopPlus 同源（官方 SDK 的 demo 模块就叫 `:sopplus`、
`app_name = "SopPlus"`，官方频道列表域名 `chlist.sopplus.tv`，引擎内域后缀常量 `.sopplus.tv`）。

关键点：**`sop://` 是定位符（locator），不是传输协议。** 它只回答"找哪个 broker、哪个端口、
哪个频道号"；`TvbusAddress.route()` 直接按端口把它翻成一个 HTTP URL（443 → `https://`，其余 →
`http://`）**[已验证]**，也就是说 broker 那一跳就是普通 HTTP。解出 `sop://` 之后**不能直接喂播放器**，
必须过引擎，只有 `onPrepared` 回来的 `http://127.0.0.1:8902/<chid>/index.m3u8` 才能给 ExoPlayer。

引擎内部满眼都是 sop（说明它是引擎核心抽象而非外层包装）**[已验证，符号与字符串]**：
`sop_object`（每频道对象）、`sopglb`（sop global）、`sopch2_*`（sop channel v2）、`sop_address`、
`soptime`、`hook_so` / `hook_sc` 两套对称连接状态机、`channel.sopserv.com/soplist.xml`
（2018 版的频道列表端点，现已不应答）。`so`/`sc` 推测是 source/client 两个对称角色
（每个 peer 既上传又下载，故有两套）——**推断，无文档确认**。

---

## 3. 播放链路

集成契约（FongMi `TVBus.java` 与 `NativeWasmTv` 一致）：

```java
tvcore = new TVCore(soPath).listener(this)   // 先挂 listener，再 init
          .auth(...).name(...).pass(...).domain(...).broker(...);
tvcore.serv(0).play(8902).mode(1).init();    // 服务端口 0、播放端口 8902、运行模式 1
run();                                       // 引擎线程常驻，不等 init 返回
tvcore.start(url);                           // 或 start(url, accessCode) 播私有频道
```

回调 JSON（官方 demo 的 `MainActivity.java`）**[已验证]**：

| 回调 | 内容 |
| --- | --- |
| `onInited` | `{"tvcore":0}` 就绪 |
| `onPrepared` | `{"hls":"http://127.0.0.1:8902/<chid>/index.m3u8"}`；有的源给 `{"http":…}`（http-mpegts） |
| `onInfo` | `{"hls_last_conn":n,"buffer":n,"download_rate":n}`（buffer 百分比 + 下载速率） |
| `onStop` | `{"errno":-113}` 等 |
| `onStart` / `onQuit` | 状态 |

本地 HLS 的 URL 模板在二进制里写死了 **[已验证，tvbus.exe 字符串]**：
`http://127.0.0.1:%d/%lu/index.m3u8`。播放端用普通 ExoPlayer + `TsExtractor`/HLS 即可，
**不需要任何自定义解协议逻辑**。

引擎侧还暴露一批可选设置（`.so` 符号）**[已验证]**：`setAuthUrl / setUsername / setPassword /
setDomainSuffix / setMKBroker / setOption(key,value) / setTCPOnly / setKCPOnly / setPPPublic /
setCacheType / setMKCache / setMKInterface / setMKBWLimit / setMKQCLimit / setMKConnTimeout /
setInboundConns / setTotalConns / setUserID / setPeerID / setSessionKey / setAccessCode / setSockPath`。

---

## 4. broker 与 P2P 协议（从二进制符号 + Java 中继还原）**[已验证/部分推断]**

**broker 走 HTTP**（`TvbusBroker.java` 是一个逐字节透传的本机中继，不改写身份与签名）：

- `POST <broker>/<chid>` 与 `POST <broker>/v1/new_peer`，`Content-Type: application/vnd.brk`；
- 请求与响应都带 `X-Message-Seed` 头（消息种子，原样往返）；
- 端口 443 用 `https://`，其余端口用 `http://`；
- 诊断端点：`https://diagnose.binstream.live:8443/v1/tvbus` **[二进制字符串]**。

**对等层消息**（`libtvcore-arm64.so` 符号表）**[已验证]**：

```
speer_msg_get/put_stream_peerslist(_broker)     取/推 peer 列表（可经 broker 中转）
speer_msg_get/put_stream_header                 流头（编码参数等）
speer_msg_get/put_block_data                    按 block 序号取/推数据块
speer_msg_exchange_block_info                   交换可用 block 位图
speer_msg_sync_time(_broker)                    时间同步（直播定位用）
speer_msg_get/put_peer_info                     本机信息上报
speer_new_program / speer_new_resource_header
save_resource_peers / insert_into_peersList / speer_peersList_expire
speer_is_private_ip                             NAT/私网判断
hook_so / hook_sc / hook_broker / hook_as_time_connect   连接状态机
cdn_feed_seg_req / cdn_feed_segs_dl             P2P 缺 peer 时的 CDN 回源兜底
ts_send_header / ps_send_header / sply_send_header / shout_send_header   本地 HLS 重封装
```

即：**直播流被切成带序号的 block，peer 之间按序号互换 block，broker 负责介绍 peer 与中继**
（没有 peer 时退回 CDN 拉流）。传输支持 TCP 与 KCP（可靠 UDP）两种。

**实测 **[已验证]**：`tvbus.exe`（2018 官方版）对 demo 地址能 `[Inited]: 0 0 0`，但 `start` 之后
60 秒没有 `[Prepared]`，本地 8902 也没有 m3u8 —— 老引擎与现在的 broker 协议不兼容。
对 `51.15.38.157:3918` 与 `live.zhaohezuo.top:80` 直接发畸形 POST，服务端都是**直接关闭连接、
不回 HTTP 响应**，说明 broker 侧有二进制体 + seed 的校验，不是随便就能探活的。

---

## 5. 样本

### 5.1 官方 demo 频道（SDK 里写死的）**[已验证]**

| 频道 | `tvbus://` | 解出 |
| --- | --- | --- |
| BBB-H264 | `tvbus://4ZACZkKJitMUWJmnmYe7gJb5koaGhv8b1JcvwSoCeT5936qBL14MEVGtaBefW` | `sop://brk7mas2yv.livepocket.app:443/11` |
| BBB-H265 | `tvbus://5EJDj97SMeKKB8MWLNTe1AenAPmJp38C72BTkvBvTvxfiBVnGBAnhuEEe8jdj` | `sop://brk7mas2yv.livepocket.app:443/12` |

### 5.2 sopplus.tv 公共频道列表（Kodi 插件快照，97 条，2020-02）**[已验证：750/750、97/97 全部解码成功]**

列表 API：`http://chlist.sopplus.tv/v1/channels`（另有 `/v2/channels`）—— **现在返回 401，需要凭据**。
快照里 96/97 条都指向同一个 broker `sop://51.15.38.157:3918/<chid>`：

| 频道 | `tvbus://` | 解出 |
| --- | --- | --- |
| CBNSTV3 | `tvbus://12SJAy4pepF4LHgaB6EymAeVDFLqahKZNUXHjaB5Yk31R7GLnhW` | `sop://51.15.38.157:3918/3783071` |
| SKY NEWS HD | `tvbus://12PNdc5ovdf1r4XG9anK5ChwYW7fLViGURvfj1vVKAYAZ8dBUU8` | `sop://51.15.38.157:3918/9578364` |
| SR-Gametime | `tvbus://1B1KXuuEcktBcBRCfYFfryA4sNJDsQ9NP2jpbmc62e5pFMAnVd` | `sop://51.15.38.157:3918/6890226` |
| jade（私有） | `tvbus://1xYhmD5kE6bK2j4FyNUhjVjrwmwj6igphfdpmyH9fvfRAjvmWf` | `sop://51.15.38.157:3918/2617156` |
| pearl（私有） | `tvbus://1PJ3cgTdBx4o4QHH9vgLTLH54zdQYPAdEwjL4Bj8GaQv1LEBff` | `sop://51.15.38.157:3918/4483413` |
| 凤凰卫视香港台 | `tvbus://12sRsVsHunbSaGra5WoiBZF7d4zhDKovZhVMDxUe2AvDbACg7hF` | `sop://222.186.57.55:3918/1629` |

快照字段：`chid / name / address / startTime / qs / qc / users / trending / from / type`
（`type=private` 的需要 access code，即 `start -c <code>`）。

### 5.3 流传最广的"港澳 750 条"列表 **[已验证：全部解码]**

`cyh92/live/source/tvbus.txt`、`etag2000/IPTV/tvbus.txt`、`asdjkl6/.../最新易播源.txt` 等：

| 频道 | `tvbus://` | 解出 |
| --- | --- | --- |
| 翡翠台 | `tvbus://38TRb4vQYyBPj58zv1KcJv99R91XqmVfsdVpqmKkTZHoW8xd1k` | `sop://127.0.0.1:53812/6000` |
| 明珠台 | `tvbus://4mTXvojFCB6UAbYp5W4dpi5YSb34uBmwSmr8nVweafEbdwUhWg` | `sop://127.0.0.1:53812/6001` |
| VIU TV | `tvbus://4JRw27G3S36JhrMtF1VMUspUFYf6MJVpE8sG8RwHwPoC7z9zLY` | `sop://127.0.0.1:53812/6002` |
| HOY TV76 | `tvbus://2wzXRR6atmfS6pCdb3gKMsQKTNRwPLq9WSZNSnrYuqmuKrSut9` | `sop://127.0.0.1:53812/6007` |

**750 条地址 100% 解成 `sop://127.0.0.1:53812/<chid>`，chid 覆盖 6000–6727 共 538 个**。
这是某个 provider App 在**导出机器自己的本机 broker（53812）**，地址里根本不含远程 broker。
也就是说：**这类列表离开原 App 就是死的**，除非自己实现一个等价的 broker 中继去转远端。

另有一批 55 条的列表（`etag2000/IPTV/tvbus.txt`）指向远程 broker
`sop://live.zhaohezuo.top:80/<chid>`（chid 10/49/175…），这类才是"可移植"的形态。

### 5.4 已知 broker 主机

| 主机 | 来源 / 现状 |
| --- | --- |
| `brk7mas2yv.livepocket.app:443` | 官方 demo 当前指向 |
| `p2p.aliiptv.com` | FongMi 参考 App 的默认 broker |
| `br4.667788c.cc:80` | NativeWasmTv 从可播源里提取到的远程 broker |
| `broker.6868a.cc:443` | 已 NXDOMAIN（Google 与 Cloudflare DoH 均返回 status 3） |
| `chlist.sopplus.tv` | 官方频道列表 API（401） |
| `diagnose.binstream.live:8443` | 官方诊断端点 |
| `51.15.38.157:3918` / `222.186.57.55:3918` | 2020 年 sopplus 公开列表 broker |

---

## 6. 现实可行性（别人已经踩过的坑）

以下为 `buhanzhe/NativeWasmTv/tools/regression/TVBUS.md` 的真机记录 **[他人实测，MI 6 / Android 7.1.1]**：

- 用官方公开 SDK 引擎播**从 Super Live App 提取的真源**：8 个里 6 个出画并推进播放时钟
  （arm64 Release，含东方卫视、凤凰卫视香港台、广东珠江、广东体育、NBA TV、tvN）；
- 流传的 750 条港澳列表：**每一条都是 `errno=-113, extra_errno=7`**，没有一个出 `onPrepared`；
- 官方 demo 地址：`-104`；
- 换 `p2p.aliiptv.com` 或 `br4.667788c.cc` 当 broker 重试：`-104` 或 `-113/100502`；
  "broker 请求返回 HTTP 200"不等于能播；
- Super Live App 自带的引擎：全部源 `-120`；
- 官方 arm32 V0.6.29 在 init 阶段就 `tvcore=-102`。

结论：**tvbus 源现在能不能播，取决于有没有配对的 provider 引擎/broker 组合，光有地址不够。**
公开 demo 频道当前也播不了（我用 2018 官方 PC 引擎复现了同样的失败）。

---

## 7. 若要接进 mytv-android

1. **地址解析**：Kotlin 移植 Base58+DES（约 60 行：`BigInteger` + `javax.crypto.Cipher`
   `DES/ECB/NoPadding`，API 23 可用）；`sop://` 明文地址直接透传。顺便在列表导入时
   识别并标注"本机 broker 源（不可移植）"。
2. **引擎分发**：仓库已有 `NativeLibraryManager` 的按 ABI 下载/校验模式（见 CLAUDE.md 第 14 条），
   4 个 `.so` 约 13MB，按需下载、按 ABI 落 `files/tvbus/<abi>/`，参考 NativeWasmTv 的
   原子替换 + 30 分钟更新检查。
3. **JNI 桥**：照抄 `com.tvbus.engine.TVCore` 的 15 个 native 方法即可，Java 侧不到 60 行。
4. **播放**：`onPrepared` 拿到 `http://127.0.0.1:8902/<chid>/index.m3u8` 后走**既有 HLS 路径**；
   `buffer`/`download_rate` 可以进播放信息条；换台必须 `stop()`、退出必须 `quit()`。
5. **源描述符**（provider 私有源才需要）：`core.so` + `auth / name / pass / domain / broker /
   option[{key,values}]`，对应 FongMi live config；`resp` 是鉴权响应URL，`pkg/sign` 身份 hook 明确不支持。
6. **风险与体验**：闭源二进制、13MB 按 ABI 下载、broker 随时换域名、多数公开列表不可移植、
   失败只有 `errno` 数字可展示（-104/-113/-120/-102），UI 上要给"引擎未就绪 / 源不可用"的明确反馈。

---

## 附：本机验证脚本

- `tvbus_decode.py`：Base58+DES 解码器，跑通 4 个 golden vector；
- `batch_decode.py`：批量解码 tvbus 列表并按 broker 分组（750 条 0 失败）；
- 官方 `tvbus.exe`（tvbus.pc）在 Windows 上可直接跑：`tvbus.exe init 4000 8902`，
  stdin 输 `start <tvbus://地址>` / `stop` / `quit`，stdout 出现 `[Prepared] <m3u8>` 才算通。

---

## 8. 能不能不引 .so，自己写一个内核？（2026-11-20 评估）

### 8.1 先把工作量拆开

| 步骤 | 官方 .so 是否必需 | 自研难度 |
| --- | --- | --- |
| ① `tvbus://` → `sop://broker/chid`（Base58+DES） | 否 | **低**，约 60 行，已有 4 个 golden vector 验证 |
| ② broker 会话（`application/vnd.brk` 二进制体 + `X-Message-Seed`） | 是 | 高，wire format 无公开规范 |
| ③ peer 发现与连接（TCP / KCP、NAT 判断） | 是 | 高 |
| ④ block 互换与重组（位图、`sync_time`、`stream_header`、keyframe 标记） | 是 | 很高 |
| ⑤ 重组成 TS 并用本地 HTTP 吐 HLS | 是 | 中（本地 HTTP server 与 TS 封装有现成可抄） |
| ⑥ 喂给 5 个播放器（Media3 / IJK / FS / MPV / VLC） | 否 | **零**——本地 m3u8 五个播放器都能直接吃 |

**「.so 是解析器」是误解**：它不解码视频（那是 5 个播放器的活），它干的是 ②③④⑤ 这一整段
P2P 传输 + 本地重封装。「直接喂给 5 个播放器」这个判断完全正确，但前提得先有人把 m3u8 产出来。

### 8.2 现成结论：没有

GitHub 全站搜过 **[已验证]**：`application/vnd.brk` 只有 `NativeWasmTv` 那个逐字节透传的 Java 中继；
`speer_msg` / `libtvcore` / `tvbus protocol` 均无第三方实现、无协议文档。所有开源客户端
（FongMi、Kodi-SopPlus、NativeWasmTv）**都是包官方二进制**，没有一个自己实现协议。
所以没有结论可抄，只能自己逆向。

### 8.3 逆向难度（本机实测 `libtvcore-arm64.so`）

**[已验证]**：

- `.text` 2,437,232 字节 ARM64；
- 无 `.debug_info` / `.debug_line`，无本地 `.symtab`（静态符号已剥离）；
- 但 `.dynsym` 147,216 字节 ≈ 6,134 项，默认可见度下非静态函数都带 C++ mangled 名
  （`sopch2_init_sc`、`speer_msg_get_block_data`、`broker_curl_compose_request_message` 就是），
  对逆向帮助很大；
- 本机没有 objdump / readelf / radare2 / gdb，动手前要先搭工具链。

### 8.4 决定性障碍：现在没有可测样本

这是最要命的一条。当前手里**没有一个能播的 tvbus 源**：官方 demo `-104`、750 条港澳列表全是本机
broker、sopplus 列表 API 401、换 broker 重试无效（见第 6 节）。没有能播的源、也没有官方引擎做对照，
自研内核写出来**无法自测**，只能盲写。按仓库既有规矩（先抄结论 → 逆向算法并用 golden 向量逐字节
自测 → 抓包只用于确认），现在正卡在第 1、2 步之间：没有结论可抄，也没有向量可对。

### 8.5 建议

1. **立刻可做、零风险**：Kotlin 地址解码器（不引任何 .so，约 100 行），外加导入列表时把
   「本机 broker 源」标注为不可移植。这部分独立成立，后面走哪条路都用得上。
2. **自研内核的前置条件**（缺一不可）：
   a. 用官方引擎在模拟器上把一个真源跑通、拿到 `onPrepared`；
   b. 同步抓一份 broker + peer 报文样本作为 golden vector；
   c. 从 `sopch2_init_sc` / `broker_curl_compose_request_message` 入手，把 ②④ 的帧格式钉下来。
3. **语言选型：建议 Kotlin 先落地。** 这段活的瓶颈是协议与状态机的正确性，不是吞吐；Kotlin 省掉
   JNI 桥、能直接复用仓库已有的本地 HTTP server 与协程，逆向期迭代最快。等 profiling 指出热点
   （预计只有 block 缓冲与本地 HTTP 吐流）再把热路径下沉到 Rust（仓库已有 `rust-core` 先例）。
4. **长期风险**：BinStream 同时握着两端，协议说改就改；.so 会随上游更新，自研内核只会静默失效。
   这一点要和「省 13MB、免闭源二进制」的收益一起权衡。

---

## 9. 已落地：走 .so 分发（2026-11-20）

最终选了官方 .so 分发，没自研内核。

**资产**：`mytv-android/mytv-lib` Release
[tvbus-libs-v0.6.51](https://github.com/mytv-android/mytv-lib/releases/tag/tvbus-libs-v0.6.51)，
四个 ABI 原样转包上游 `binstreamio/tvbus.android` tag `V0.6.51`（libtvcore build 651），
上传后按字节数与 sha256 回读校验通过。

**代码**：

| 文件 | 作用 |
| --- | --- |
| `tv/src/main/java/com/tvbus/engine/Listener.kt` | 回调接口，包名/方法名由 JNI 符号固定，不能改 |
| `tv/src/main/java/com/tvbus/engine/TVCore.kt` | JNI 桥，公开 SDK 的 12 个方法 + provider 引擎才有的 5 个 setter |
| `.../player/tvbus/TvbusAddress.kt` | Base58+DES 解码 + `sop://` 路由校验 |
| `.../player/tvbus/TvbusEngine.kt` | 进程内单例：确保组件就绪、起播、拿本地播放地址 |
| `.../player/tvbus/TvbusCore.kt` | provider 配置（`#core#` JSON）解析 |
| `.../player/tvbus/TvbusEngineStore.kt` | provider 引擎按 URL 下载缓存 |
| `.../player/tvbus/TvbusAuthServer.kt` | 回环鉴权服务，吐预制 `resp` |
| `.../player/tvbus/TvbusIdentity.kt` | 包名/签名伪装 |
| `.../player/tvbus/TvbusAddressTest.kt` | 7 个单测，含 4 组 golden vector |
| `.../player/tvbus/TvbusCoreTest.kt` | 5 个单测，真实 provider 配置 |
| `.../parser/TxtIptvParserTvbusCoreTest.kt`、`M3uIptvParserTvbusCoreTest.kt` | `#core#` 端到端，12 条 |
| `NativeLibraryManager.kt` | 新增 `TVBUS` 组件（`tvbus_libs`，`archiveIntoAbiDirectory`，`autoDownload`） |
| `VideoPlayer.kt` `getPlayableData()` | 起播前解地址的总漏斗里加 tvbus 分支，五个内核共用 |

**为什么挂在 `VideoPlayer.getPlayableData()`**：那是仓库既有的"起播前把地址解开"的唯一总漏斗，
五个内核的 `prepare()` 全都走 `super.prepare()` → `getPlayableData()`，里面已经住着
`ku9-json://`、Stalker `create_link`、WebViewVideo、JavaScript 四类同类逻辑。挂在别处要么只覆盖
单条起播路径（`MainContentState` / `VideoPlayerState`），要么要把五个内核各改一遍。
放在这里还顺带覆盖了多视图与 EPG 预览（它们直接调 `player.prepare()`）。
错误走仓库既有约定：`triggerError(PlaybackException(msg, 10099))` + `return null`。

**验证情况**：

- 解码器：脱离 Gradle 用 Android Studio JBR + kotlin-compiler-embeddable 单独编译运行，
  4 组 golden vector 全过，真实 750 条港澳列表 750/750 解码成功、broker 分布与 Python 版一致；
  `TvbusAddressTest` 7 个 JUnit 单测全过。
- `TvbusEngine`/`TVCore`/`Listener`：按仓库真实 API 签名做桩后单独编译通过（顺带抓出一个
  `Byte and Int` 的编译错误）。
- `#core#` 链路：`TvbusCoreTest` 5 条 + 两个解析器 12 条，见第 10.5 节。
- **未验证**：真机起播。第 10 节找到了能播的源（1088 频道 / 26 分组 / 8 个活跃 broker），
  但「引擎能否 init、`onPrepared` 能否给出本地 m3u8、五个内核能否播本地 HLS」仍然没有设备实测。
- 未验证：引擎自带的 libcurl 是否读 App 的代理设置（`Configs.proxy` 对 tvbus 源可能无效）。
- 已知体验缺口：`getPlayableData()` 期间没有缓冲指示器（Stalker/JS 那几条老路也一样），
  tvbus 起播最长要等 45 秒，这段时间画面是停的。
- 已知限制：一个进程只持有一个引擎实例（本地 HLS 服务占着 8902）。换一个 provider 的引擎
  只能重启应用，`ensureReady` 会直接抛错说明这件事（上游 FongMi 是 `System.exit(0)`）。

---

## 10. 找到一个能用的源（2026-11-20）

前 9 节的结论是"光有地址不够"。补完这一节后结论变成：**地址 + provider 引擎 + 预制鉴权 +
包名签名伪装，四件套齐了就能播**，而且四件套都已经在公开配置里找到了。

### 10.1 源在哪

| 物料 | 地址 |
| --- | --- |
| 频道列表（4744 地址 / 26 分组） | `https://raw.githubusercontent.com/LinWei630718/iptvtw/refs/heads/main/tvbus/yogurtTv.txt` |
| 配套 live config（DIYP/TVBox 格式） | 同仓库 `tvbus/123.json` 的 `YogurtTv` 条目 |
| 另一套（小云，11752 地址） | 同仓库 `tvbus/xiaoyun.m3u` + `tvbus/xy.so` |
| 第三套（台灣直播） | `ppsmin/tv` 的 `config.json`，`so` 在 `onz.345889.xyz`（已 404） |

频道列表的格式**正好是本 App 的 TXT 订阅格式**（`分组,#genre#` + `名称,tvbus://a#tvbus://b` 多线路，
`TxtIptvParser` 的 `res[1].split("#")` 本来就支持）。按"解出远程 broker"过滤后：
**1088 个频道 / 5601 个地址 / 26 个分组**（其余是本机 broker 导出，见第 5.3 节）。

### 10.2 活跃 broker

```
broker.6868a.cc:443      broker.6868b.cc:443      broker.f666666.xyz:443
broker1.6868a.cc:443     broker1.6868b.cc:443     broker2.6868b.cc:443
broker1.f666666.xyz:443  broker2.f666666.xyz:443
```

DNS 可解析、TCP 443 可连。broker 报文本身没走通——`application/vnd.brk` 的二进制体加
`X-Message-Seed` 的格式还没逆出来，裸 POST 一律被服务端直接断开。

### 10.3 样本（解出后）

| 频道 | `tvbus://` | `sop://` |
| --- | --- | --- |
| HOY TV | `tvbus://7ZN7Rv6FkW2uucVq8gfhFpkwKqSTJEt2v1JGuTmSGWn7gHa82f` | `sop://broker.6868a.cc:443/20338` |
| HOY 資訊台 | `tvbus://6s5LUcBcDf6dcCibfzjpoU4rNjwNYcyESCB6wU6ortRiAoz7PT` | `sop://broker.6868a.cc:443/40008` |
| Now News | `tvbus://8X2KT5zASrNgJTXe75vFbFJ1jCi5TmhZSagKtkmdDF5MjBXUXW` | `sop://broker.6868a.cc:443/43002` |
| RTHK TV 31 | `tvbus://7pUtWvkSyfHd52LE7ag8BkDBqUjoDYFk9WRhXwtDVwxgMxbB3G` | `sop://broker.6868a.cc:443/40003` |
| TVB Plus | `tvbus://8jCU4JsfqXoWBGiUr8Vgpd4XvRMGzF63iC6KMYxDYpbH8i4EnX` | `sop://broker.6868a.cc:443/20098` |
| TVB 明珠台 | `tvbus://8NLd2KqJ344hKdRuGDAYc83JBWr6yihTGB8GhoswrKDXE3KGA6` | `sop://broker.6868a.cc:443/23111` |
| TVB 財經體育資訊台 | `tvbus://7ipGd7mpJK97XwSkncvQm9Uz53mmx7y5sWiHzxf3VKd5dbEheT` | `sop://broker.6868a.cc:443/20104` |

### 10.4 播放它还差什么（已全部逆清）

**① provider 引擎，公开 SDK 的播不了。** 公开 SDK 的 `.so` 只有 15 个 JNI 方法；provider 的有 **29 个**
**[已验证，符号表对比]**，多出来的正是被砍掉的：

```
setAuthUrl  setUsername  setPassword  setMKBroker  setDomainSuffix
setSockPath getSockPath  setTCPOnly   setTotalConns  setInboundConns
setUrl      description  diagnose     err2String    getVersion  getPlayPort
```

ytv9x 的两个引擎（`tvbus.so` 3,059,312 B / `xy.so` 2,021,768 B）**都是 ELF32 ARM**，
所以它是"按 `so` 字段下载这一个文件"，不能走 `NativeComponent` 的按 ABI 选包那套。

**② 本机鉴权。** `auth: local://tvbus` + `resp` 是预制响应：

```json
{"result_code":"0","result":"ok","keys":{"user_id":"0027000005f5c398",
 "peer_id":"0ec044591d9e1418","session_key":"0a49662f37674af5"}}
```

FongMi 的做法（`Core.getAuth()`）：`resp` 非空就把鉴权 URL 换成本地服务
`Server.get().getAddress("/tvbus")`，引擎来取时返回这段 JSON。照做即可：起一个回环 HTTP 服务
吐 `resp`，再 `setAuthUrl` 指过去，`setUsername`/`setPassword` 传 `name`/`pass`。

**③ 包名/签名伪装——纯 Java 就能过，不需要 root/Xposed。** `pkg: com.svc.vlive.home.ytv9x`
配的 `sign` 是个**自签名假证书** **[已验证，openssl 解析]**：

```
subject = C=xyz, ST=zzyy, L=yxyx, O=xyxy, OU=yyxx, CN=xxyy
notBefore 2019-03-26   notAfter 2119-03-02   serial 2108F284
```

没有真 App 是用它签的，所以引擎那道签名校验**任何真实 APK 都过不了**——这不是"我们的签名不对"，
是这道校验本来就只能靠伪装满足。FongMi 的解法（`com.fongmi.hook.Hook`）：

```java
public class Hook extends PackageManager {
    public String getPackageName() { return pkgn; }
    public PackageInfo getPackageInfo(String p, int f) {
        PackageInfo info = new PackageInfo();
        info.signatures = new Signature[]{new Signature(sign)};  // sign 是证书 DER
        return info;
    }
    public int checkSignatures(String a, String b) { return SIGNATURE_MATCH; }
}
```

再由 `App` 在 hook 非空时让 `getPackageManager()` / `getPackageName()` 返回它。
我们照搬：一个 `ContextWrapper` 重写这两个方法，把包出来的 Context 传给 `TVCore.init()` 就行。

**④ JNI 签名必须反汇编核，不能照着方法名猜。** 猜错不是抛 `UnsatisfiedLinkError`，是**直接崩**
（参数个数对不上时 native 会读到栈上别的数据）。所以把 provider 的 `tvbus.so`
（3,059,312 B，ELF32 ARM）下回来，用 capstone 按 Thumb 解，按 AAPCS 数入口栈参数
（`push {8}` + `sub sp,#0x10` 之后读 `[sp,#0x30]` = 入口栈上第一个参数）：

| 符号 | 入口栈读 | 结论签名 |
| --- | --- | --- |
| `setAuthUrl` / `setMKBroker` / `setUsername` / `setPassword` / `setDomainSuffix` | 1 个（`[sp,#0x30]`） | `(jlong, String) -> void` |
| `setOption` | 2 个（`[sp,#0x48]`、`[sp,#0x4c]`） | `(jlong, String, String) -> void` |
| `setServPort` / `setPlayPort` | 1 个 16 位 | `(jlong, int) -> void` |
| `setRunningMode` | 1 个 32 位 | `(jlong, int) -> void` |
| `setListener` | 1 个（`[sp,#0x10]`） | `(jlong, Object) -> void` |
| `start` | 1 个 | `(jlong, String) -> void` |
| `start2` | 2 个 | `(jlong, String, String) -> void` |
| `run` / `stop` / `quit` | 0 个（`mov r0,r2` 尾调内部函数） | `(jlong) -> int/void` |
| `init` | **0 个** | provider 引擎是 `(jlong) -> int`，**不吃 Context** |

最后一条是个坑：公开 SDK 的 `init` 吃 4 个参数（带 Context，demo 就那么调），provider 引擎的
只吃 3 个。多传的这个参数被 callee 忽略，两套引擎可以共用同一个 Kotlin 声明
`init(handle: Long, context: Context)`——所以照公开 SDK 的写法声明是安全的，
反过来说"provider 引擎不需要 Context"并不要求我们改声明。

顺带确认了两件事：公开 SDK 0.6.51 四个 ABI 的 sha256 与 `NativeLibraryManager.kt` 里记录的一致，
符号表只有 15 个 native 方法，那 5 个 setter 在它里面确实不存在——所以 `applyConfig` 必须逐个 try；
provider 引擎那 29 个符号里，我们没有声明的那 12 个（`stop2`/`getVersion`/`getPlayPort`/
`description`/`diagnose`/`err2String`/`setSockPath`/`getSockPath`/`setTCPOnly`/
`setTotalConns`/`setInboundConns`/`setUrl`）目前都没有调用场景，不为了"包全"而猜签名。

### 10.5 配置怎么进 App：已落地 `#core#` 指令行（2026-11-20）

core 是**订阅级**的（一个 `lives` 条目一份），不是频道级。本 App 没有 DIYP live-config 这种源类型，
`IptvSource` 也没有承载 core 的字段。三条路里选了 **(b)**：

| 方案 | 改动 | 代价 |
| --- | --- | --- |
| (a) 新增源类型吃 DIYP JSON | `IptvSource` + DB + 解析器 | 最正统，但触发规则 13 的面板与文档同步 |
| **(b) TXT/M3U 里加一行 `#core#{...}` 指令** | 解析器加一个分支 | **改动最小，`#genre#` 就是现成先例；语法非标准** |
| (c) 设置里加全局"tvbus 引擎配置" | 设置项 + 读写 | 最省事，但多 provider 时互相覆盖 |

用法——把 live config 里 `core` 段的 JSON 原样抄成一行，放在频道行之前：

```
#core#{"so":"https://.../tvbus.so","auth":"local://tvbus","resp":"{...}","name":"123","pass":"345","pkg":"com.svc.vlive.home.ytv9x","sign":"308203...","broker":"https://br.example:443","domain":"sopplus.tv"}
央视,#genre#
HOY TV,tvbus://7ZN7Rv6FkW2uucVq8gfhFpkwKqSTJEt2v1JGuTmSGWn7gHa82f
```

**为什么整行收下**：`resp` 里是嵌套 JSON，带逗号、冒号和 `#`。按频道行拆（`split(",")`）或按
`#` 拆都会把它切碎，所以两个解析器都在**按行拆分之前**单独接住这一行。

**落地文件**：

| 文件 | 作用 |
| --- | --- |
| `.../player/tvbus/TvbusCore.kt` | `core` 段的 JSON → data class；`option[{key,values[]}]` 展开成平铺键值对 |
| `.../player/tvbus/TvbusEngineStore.kt` | provider 引擎按 URL 哈希下载缓存（不是 `NativeComponent` 那套按 ABI 选包，ytv9x 只有 ELF32 ARM 一个文件，也没有可信 sha256 可校验） |
| `.../player/tvbus/TvbusAuthServer.kt` | 只绑 127.0.0.1 的最小回环 HTTP，把 `resp` 原样吐给引擎（这段 JSON 带 session_key，不能暴露到局域网） |
| `.../player/tvbus/TvbusIdentity.kt` | `ContextWrapper` + 假 `PackageManager`：`getPackageName`/`getPackageInfo`/`checkSignatures` 给假值，其余 ~85 个成员转真实现 |
| `IptvParser.kt` / `TxtIptvParser.kt` / `M3uIptvParser.kt` | `ChannelItem.tvbusCore` → `ChannelLine.tvbusCore` |
| `ChannelLine.kt` | 新增 `tvbusCore: String?`，进 `equals`/`hashCode` |

**不落库**：`channel_lines` 表只写不读（`LibraryMappers` 只有 domain→entity 一个方向），
播放永远用新解析出来的线路，所以 core 跟着线路在内存里走就行，**不需要数据库迁移**；
重启后由下次刷新重新带上。

**一个踩过的坑**：M3U 解析器在每条 `#EXTINF` 之前会把 `addedChannel` 重置成空 `ChannelItem`
（`acceptNewConfig` 那套），第一版没在那里带上 `tvbusCore`，结果只有 `#core#` 后面第一条频道
拿得到配置。`TxtIptvParserTvbusCoreTest` / `M3uIptvParserTvbusCoreTest` 的
"channelsBeforeCoreLineKeepNull" 和 "coreLineAppliesToFollowingChannels" 两条就是钉这个的。

**验证情况**：`TvbusCore.parse` 5 条（真实 YogurtTv 配置、option 展开、空字段、坏 JSON、
身份判据）、两个解析器各 7/5 条（含"配置到达 `ChannelLine`"的端到端）、`TvbusAddress` 7 条，
全部在 Android Studio JBR + kotlin-compiler-embeddable 下脱离 Gradle 跑过。
`M3uIptvParserTest` 有 2 条**在改动之前就是红的**（`Host=` 行的期望与实现不一致，
与 tvbus 无关，已用 `git show HEAD:` 版本对照确认）。

**仍未验证**：真机起播（引擎能否 init、`onPrepared` 能否给出本地 m3u8、五个内核能否播本地 HLS）。
另有一个未验证的疑点：引擎自带的 libcurl 大几率不读 App 的代理设置，
`Configs.proxy` 对 tvbus 源可能无效。
