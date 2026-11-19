# MyTV MCP 服务设计方案

> 状态：草案，待确认（见 §11），本文不含实现代码。
> 日期：2026-11-19 ・ 基线：beta `55c8fc1f`

## 0. 结论

- **入口**：在现有面板 HTTP 服务（主进程，端口 10591）上新增 `POST /mcp`，按 MCP Streamable HTTP 的无状态模式手写 JSON-RPC。不引入 SDK，也不新开端口。
- **跨进程**：播放能力都在 `:player` 进程，主进程目前读不到任何播放状态。方案是在 `:player` 新增 `PlayerRemoteProvider`（通过 `ContentProvider.call` 做同步 RPC），负责读状态、读频道表/节目单和执行命令。播放器没启动时，沿用现有「startActivity + Intent extra」通道冷启动。
- **不新写播放逻辑**：换台调 `changeCurrentChannel`；换线与遥控同逻辑；seek 复用 `seekByKey` 的时移/回看算法；回看与节目指南同一入口；切源复用 `onIptvSourceChangedInPlaceCb`。
- **安全**：`/mcp` 单独要求 Bearer 令牌，并校验 Origin。工具分「只读 / 播放控制 / 管理」三级开放。文件、APK、备份恢复、Python/PHP 代码这类能力一律不经 MCP 暴露。
- **分期**：
  - P1：状态、频道、节目单、换台、换线、切源、seek、回看、暂停。
  - P2：音轨字幕、内核、画面、音量、节目搜索、任意 URL、预约。
  - P3：管理类（设置、加源、刷新、日志）。

---

## 1. 现状盘点

### 1.1 网页面板 API（`tv/.../utlis/HttpServer.kt`）

| 分组 | 路由 | MCP 处置 |
|---|---|---|
| 信息 | `GET /api/info`、`/api/about` | 并入 `get_player_status.app` |
| 日志 | `GET /api/logs`、`/api/logcat` | P3 `get_logs`，只给 `Logger.history`，不给 logcat |
| 配置 | `GET/POST /api/configs` | P3 `get_settings` / `update_settings`，白名单写、凭据脱敏 |
| 源推送 | `POST /api/iptv-source/push`、`/api/epg-source/push` | P3 `add_iptv_source` / `add_epg_source` |
| 频道别名 | `GET/POST /api/channel-alias` | 不暴露（低频配置） |
| 文件 | `/api/file/*`、`/api/file-picker/*` | **永不暴露** |
| APK | `POST /api/upload/apk` | **永不暴露** |
| 备份 | `/api/backup/*` | **永不暴露**（restore 会覆盖全部配置） |
| 云同步 | `/api/cloud-sync/data` | **永不暴露**（含凭据） |
| 脚本服务 | `/api/python/*`、`/api/php/*`、`/ku9/js/*` | **永不暴露**（相当于任意代码执行） |
| 动态 M3U | `GET /api/local.m3u8` | 不需要 |

这一层有三点会影响设计：

1. 服务基于 AndroidAsync 的 `AsyncServer.getDefault()`，只有一条反应线程。现有处理器多处直接 `runBlocking`，一个慢请求就会卡住整个面板。MCP 换台要等起播（秒级），所以**必须异步回包**。
2. 没有任何鉴权，CORS 是 `*`。`X-Auth-Token` 只出现在允许头列表里，没有地方校验。
3. 服务跑在主进程，由 `HttpServerService`（specialUse 前台服务）常驻，开机自启也会拉起。

### 1.2 播放器侧

- `PlayerActivity` 运行在独立的 `:player` 进程。播放状态存在 `MainContentState` / `VideoPlayerState` 里，都是 Compose 状态，只能在主线程读写。
- **频道表与节目单在每个进程各有一份**，即 `MainViewModel.instance`。它的 `uiState` 为 `Ready` 时带 `channelGroupList`、`filteredChannelGroupList`、`epgList`。
  - `:player` 那份就是电视当前在用的数据。
  - 主进程那份只在首页、设置页或节目指南这几个 Activity 活着时才有。
- 现有跨进程通道都是「startActivity + Intent extra」单向下发，没有回包：
  - `EXTRA_VOICE_KEYWORD`：夏杰语音换台，按名称匹配，等频道表就绪后再消费。
  - `EXTRA_PENDING_PLAYBACK_PROGRAMME`：回看。
  - `EXTRA_CAST_PLAY_URL`：投屏推流。
  - `EXTRA_AIRPLAY_COMMAND`：交给 `PlayerCommandBridge`，只支持 Pause / Play / SeekTo。
- **seek 不能直接调 `videoPlayerState.seekTo`。** 在 RELOAD_URL 模式下，直播时移和回看是改 playseek 区间后重新加载 URL（见 `MainContent.kt` 的 `seekByKey`）。直接 seekTo 在直播上不起作用。

---

## 2. 总体架构

```
 LLM 客户端（Claude Code / Cursor / Cherry Studio / mcp-remote …）
        │  POST http://<电视IP>:10591/mcp
        │  Authorization: Bearer <token>
        ▼
┌──────────────────────── 主进程 ────────────────────────┐
│ HttpServer（AndroidAsync，与面板同端口）                  │
│   └─ McpEndpoint   JSON-RPC 解析 / 鉴权 / 版本协商 / 异步回包 │
│        └─ McpTools  工具表（schema + handler，按权限过滤）   │
│             ├─ 只读：先问 :player，再看本进程 MainViewModel   │
│             ├─ 控制：PlayerRemoteClient                     │
│             └─ 管理：复用 HttpServer 现有处理函数             │
│ PlayerRemoteClient ─ 判活（ActivityManager）               │
└──────────┬─────────────────────────────────┬────────────┘
           │ 活着：ContentProvider.call       │ 没活：startActivity(PlayerActivity,
           │ （Binder 同步，Bundle 里放 JSON）   │        EXTRA_REMOTE_COMMAND=<json>)
           ▼                                 ▼
┌──────────────────────── :player 进程 ───────────────────┐
│ PlayerRemoteProvider（binder 线程）→ post 主线程，最多等 5s │
│ PendingRemoteCommand ← PlayerActivity.onCreate/onNewIntent │
│ RemoteControlBridge ← MainContent 中 attach 的 handler     │
│   ├─ 读：MainContentState / VideoPlayerState / MainViewModel.instance │
│   └─ 写：changeCurrentChannel / seek / 切源回调 / 切内核回调 …       │
└───────────────────────────────────────────────────────┘
```

---

## 3. 传输层

### 3.1 端点

- `POST /mcp`：每次一条 JSON-RPC 2.0 请求，响应 `Content-Type: application/json`，不开 SSE 流。没有 `id` 的通知类消息回 `202`。
- `GET /mcp`、`DELETE /mcp`：回 `405`，因为没有服务端推送，也没有会话。
- 挂在现有 10591 端口上，面板显示的地址加 `/mcp` 就能用。

### 3.2 协议版本兼容

MCP 2026-07-28 版改成了无状态：去掉 `initialize` 握手和 `Mcp-Session-Id`，新增 `server/discover`，版本和客户端能力改为每次请求放在 `_meta` 里。但目前在用的客户端大多还走 2025-06-18 / 2025-11-25 的握手流程。本服务本身就是无状态的，所以新旧两套都支持，成本很低：

| 方法 | 处理 |
|---|---|
| `initialize` | 版本协商：客户端请求的版本在支持列表（2025-03-26 / 2025-06-18 / 2025-11-25）里就原样回，否则回 2025-11-25。capabilities 只声明 `tools`，不发 `Mcp-Session-Id` |
| `notifications/initialized` | `202` |
| `ping` | `{}`（旧版） |
| `server/discover` | 支持的版本列表、capabilities、serverInfo（新版） |
| `tools/list` | 按权限级别过滤，顺序固定；附 `ttlMs: 60000`、`cacheScope: "private"` |
| `tools/call` | 见 §6 |
| 其它 | `-32601 Method not found` |

其它约定：

- 所有结果都带 `resultType: "complete"`，旧客户端会忽略这个未知字段。
- 新版要求的 `Mcp-Method` / `Mcp-Name` 请求头只做宽松校验：带了就必须和 body 一致，没带也放行。
- resources 和 prompts 在 P1 不实现，capabilities 里不声明。

### 3.3 实现取舍

- **手写，不用官方 Kotlin SDK。** 用 `kotlinx.serialization` 的 `JsonElement` 解析，预计约 300 行。官方 SDK 基于 Ktor，要么再起一个服务器，要么给 AndroidAsync 写适配层，还要核对 minSdk 23 和 Android 6.0.1 的兼容性，换来的只是几个数据类。
- **异步回包。** 处理器里用 `CoroutineScope(Dispatchers.IO).launch { …; response.send(…) }`，不用 `runBlocking`，避免一个要等 10 秒的换台请求把面板一起卡住。
- **两类错误分开回。**
  - 业务失败（频道没找到、该台不支持回看、匹配到多个候选）：回 `result.isError = true` 加一段说明文字，让模型自己纠正。
  - 协议错误（未知工具、参数类型不对）：回 JSON-RPC error。
- **结果格式。** `content: [{type:"text", text:<紧凑 JSON>}]` 加上同一份对象的 `structuredContent`，工具定义里附 `outputSchema`。旧客户端只读 text，新客户端读结构化结果。

---

## 4. 鉴权与安全

### 4.1 令牌与来源校验

- **令牌 `mcpToken`**：首次开启 MCP 时生成 32 位随机串，设置页和面板都能查看、重置。请求必须带 `Authorization: Bearer <token>`，否则回 `401`。
- **Origin 校验**：请求带了 `Origin` 头，且不是面板自身的地址，就回 `403`。这是规范要求的 DNS rebinding 防护；浏览器发起的跨站请求一定会带 Origin。`/mcp` 也不回 `Access-Control-Allow-Origin: *`。

**威胁模型。** 面板的 `/api/*` 本身没有鉴权，`/api/configs` 还会把令牌返回给面板。所以同一局域网里的人本来就能拿到令牌，本来也能通过面板改任何设置。令牌真正防的是两种情况：

- 网页里的恶意脚本借用户浏览器去调 `/mcp`；
- 端口被误映射到公网后完全没有防护。

要防住局域网里的人，得给整个面板加鉴权，不在本方案范围内（见 §11）。

### 4.2 权限分级（`mcpPermissionLevel`）

| 级别 | 开放范围 | 默认 |
|---|---|---|
| 只读 | 状态、频道、节目单、源列表 | |
| 播放控制 | 只读 + 换台、换线、切源、seek、回看、暂停，以及 P2 的音轨、内核等 | ✓ |
| 管理 | 播放控制 + 设置读写（白名单）、加源、刷新、日志 | |

`tools/list` 只列当前级别能用的工具。越级调用时回 `isError` 并说明原因，不回 `-32601`，这样模型能看懂为什么失败。

### 4.3 永不经 MCP 暴露

文件读写删、APK 上传安装、备份恢复/删除、云同步数据、Python/PHP/JS 服务与代码、logcat 原文。这些要么等于任意代码执行，要么会覆盖整机配置，不交给模型。

### 4.4 其它约束

- 控制类工具串行执行（主进程持一把 `Mutex`），防止模型并发发出两个换台。
- 单次 `tools/call` 总超时 15 秒。
- 电视端提示（待确认，见 §11）：MCP 触发换台、切源或回看时，电视上弹一条 Snackbar，如「AI 助手：已切换到 CCTV-5」。否则家里人看着看着台被换了，不知道是怎么回事。

---

## 5. 跨进程：PlayerRemote

### 5.1 为什么用 `ContentProvider.call`

| 方案 | 结论 |
|---|---|
| 扩展现有 Activity Intent 通道 | 单向、没有回包；每次都会把 Activity 拉到前台；读不了状态。只用于冷启动 |
| bound Service + Messenger / AIDL | 能做，但要写 Handler、回调或 AIDL，样板代码多 |
| `:player` 再开一个 HTTP 端口 | 两个端口、两套鉴权，没必要 |
| **`ContentProvider.call`** | 同步 Binder RPC，入参出参都是 Bundle，不需要 AIDL；provider 声明 `android:process=":player"`、`exported="false"` 即可 |

### 5.2 `:player` 侧约定

- `PlayerRemoteProvider`：authority 为 `${applicationId}.player.remote`，`exported="false"`。
- `call(method, arg, extras)`：method 取 `status` / `catalog` / `epg` / `command` 之一。入参和结果都是 Bundle 里的一个 JSON 字符串，DTO 用 `@Serializable` 定义。
- 调用落在 binder 线程上，需要 post 到主线程执行（Compose 状态只能在主线程读写），用 `CountDownLatch` 最多等 5 秒，超时回 `busy`。
- `RemoteControlBridge` 的写法与现有 `PlayerCommandBridge` / `BackgroundPlayBridge` 一致：
  - `MainContent` 在 `DisposableEffect` 里 attach 一个 handler。handler 闭包里能拿到 `mainContentState`、`videoPlayerState`、`settingsViewModel`、频道表，以及切源、切内核的回调。
  - 还没 attach 时（Activity 未起，或频道表还在加载）回 `not_ready`。
- 现有的 `PlayerCommandBridge`（AirPlay 用）保持不动。

### 5.3 主进程侧 `PlayerRemoteClient`

- **判活**：在 `ActivityManager.runningAppProcesses` 里找 `<包名>:player`。进程不在就不发 call，否则 call 会把 `:player` 空拉起来——冷启动要 1.7–2.7 秒，而且没有 Activity，等于白拉。
- 阻塞的 Binder 调用放在 `Dispatchers.IO` 上执行。

### 5.4 按播放器状态分三种情况

| 播放器状态 | 只读查询 | 播放类命令（换台 / 回看 / 切源 …） |
|---|---|---|
| `:player` 在跑，已 attach | call `:player` | call `command`。Activity 不在前台时，再补一个不带 extra 的 `startActivity`（`SINGLE_TOP`）把它拉回前台 |
| `:player` 在跑，未就绪（加载中） | 回 isError：「频道表加载中，稍后重试」 | 走下面冷启动同一套 pending 机制 |
| `:player` 没有运行 | 主进程 `MainViewModel.instance` 是 Ready 就用它；否则回 isError：「电视端未在直播页，可调用 change_channel 或 open_player 打开」 | `startActivity(PlayerActivity, EXTRA_REMOTE_COMMAND=<json>)`，然后每 300 ms call 一次 `status` 等结果 |

**冷启动 pending 机制**：`PlayerActivity.onCreate` / `onNewIntent` 读出 `EXTRA_REMOTE_COMMAND`，放进 `PendingRemoteCommand`（做法同 `voiceKeywordState`）。`MainContent` 在 `isReady && channelCatalogReady` 之后消费，等待条件和夏杰语音换台一样。

**后台拉起的限制**：Android 10 以上，从前台服务里 `startActivity` 需要「显示在其他应用上层」权限，这和投屏接收是同一个前提。拉起后 10 秒内 `:player` 还没就绪，工具回 isError，并提示用户检查这项权限。

### 5.5 只读数据为什么不在主进程自己加载

两条管线都不短：

- 频道管线：合并相似频道、混合 WebView 线路、隐藏过滤；
- 节目单管线：跟随订阅源、多源合并、按频道裁剪。

在主进程再抄一份，很容易和电视上显示的对不上。再加载一份完整节目单还要多占几十 MB，而 Rust EPG 下沉刚把这部分内存压下来。

所以只读用已经加载好的那份：优先 `:player`，其次主进程的 `MainViewModel.instance`；两边都没有，就让模型先把播放器打开。

---

## 6. 工具清单

### 6.0 通用约定

- **时间格式**：一律 ISO 8601 带时区，如 `2026-11-19T20:30:00+08:00`。入参也接受 `HH:mm`，按设备当天解释。模型不知道现在几点，所以状态和节目单结果都带 `now` 字段。
- **频道解析**：入参 `channel` 接受名称、别名或频道号，按以下顺序匹配：
  1. 频道号精确匹配；
  2. 名称或标准名精确匹配（忽略大小写，先经 `ChannelAlias` 归一）；
  3. 名称包含匹配。

  包含匹配命中多个时不猜，回 isError 并附最多 5 个候选让模型选。现有 `VoiceChannelMatcher` 的做法是取第一个，适合语音场景，不适合 MCP。
- **频道号**：与屏幕显示一致，优先用 `channelNumber`（tvg-chno），没有就按列表序号。
- **分页与截断**：列表都分页（`offset` / `limit`），节目简介截到 200 字，避免撑爆上下文。

### 6.1 P1（本次需求范围）

| 工具 | 级别 | 参数 | 对应现有代码 |
|---|---|---|---|
| `get_player_status` | 只读 | — | 读 MainContentState / VideoPlayerState，字段见 §7 |
| `list_channel_groups` | 只读 | — | `filteredChannelGroupList` 的组名与频道数 |
| `search_channels` | 只读 | `query?` `group?` `scope=all/favorites/history` `offset` `limit≤100` | 过滤后频道表 / 收藏 / 历史，每条附当前节目 |
| `get_epg` | 只读 | `channel?`（默认当前台）、`date?` 或 `from?`/`to?`、`limit≤100` | `epgList.match(channel, epgSourceFollowIptv)`；每条标 `status=past/live/future`、`catchup`（可否回看）、`reserved` |
| `list_sources` | 只读 | — | `Configs.iptvSourceList` 与当前源，只返回名称 / 类型 / 序号，不返回 URL 和凭据 |
| `change_channel` | 控制 | `channel` 或 `direction=next/prev` 二选一；`line?`；`wait=true` | `changeCurrentChannel` / `changeCurrentChannelToNext/Prev` |
| `switch_line` | 控制 | `index` 或 `direction=next/prev`；`wait=true` | 与遥控 `ChangeCurrentChannelLineIdxToNext/Prev` 同逻辑 |
| `switch_source` | 控制 | `source`（名称或序号）；`wait=true` | PlayerScreen 的 `onIptvSourceChangedInPlaceCb` → `viewModel.refreshChannel`，等 uiState 回到 Ready |
| `seek` | 控制 | 三选一：`offset_sec`（相对）、`position_sec`（点播内绝对位置）、`time`（墙钟时间，用于直播时移 / 回看） | 抽出 `seekByKey` 的计算逻辑复用，见 §8 |
| `play_programme` | 控制 | `channel`、`start`（取自 get_epg）；`wait=true` | `changeCurrentChannel(channel, playbackEpgProgramme=…)`，与节目指南回看同一入口 |
| `back_to_live` | 控制 | — | 与 `playbackEndBackToLive` 同逻辑 |
| `playback_control` | 控制 | `action=play/pause/toggle`、`speed?` | `videoPlayerState.play/pause/setSpeed`；倍速只在点播和回看时生效 |

**`wait=true` 的含义**：命令下发后轮询状态，直到 `playing`、`error` 或超时（默认 8 秒，冷启动 12 秒），再把最终状态和错误文案（`videoPlayerState.error`）一起返回。这样模型可以直接说「这个台播不了，要不要换线路」。

### 6.2 P2

| 工具 | 级别 | 参数 | 对应现有代码 |
|---|---|---|---|
| `search_epg` | 只读 | `keyword`、`from?`/`to?`、`limit` | 在已加载的 epgList 里扫标题，纯内存，不做 IO |
| `select_track` | 控制 | `type=audio/subtitle/video`；`id` 或 `off` | `videoPlayerState.selectAudioTrack` 等；可选轨道列表放进 `status.tracks` |
| `set_player_core` | 控制 | `core=media3/ijk/vlc/mpv/fsplayer/…` | 播放菜单切内核用的同一回调（含全局和按源两种写法） |
| `set_display_mode` | 控制 | `mode` | `VideoPlayerDisplayMode` |
| `set_volume` | 控制 | `level 0–100` 或 `mute` | 主进程直接用 `AudioManager` 调系统媒体音量，不需要跨进程 |
| `play_url` | 控制 | `url`、`title?`、`headers?` | 与 `mytv://play` 深链 / `playExternalChannel` 相同 |
| `reserve_programme` | 控制 | `channel`、`start` | `reverseEpgProgrammeOrNot` |
| `open_player` | 控制 | — | 拉起 PlayerActivity 或把它切到前台 |

### 6.3 P3（管理级，默认不开放）

| 工具 | 参数 | 对应现有代码 |
|---|---|---|
| `get_settings` | `keys?` | 复用 `/api/configs` 的读取；密码、token、cookie、云同步等凭据字段脱敏 |
| `update_settings` | `patch` | 复用 `handleConfigsPush`；只放行白名单键（播放 / 显示 / 节目单类），拒绝凭据、远程配置和服务类键 |
| `add_iptv_source` / `add_epg_source` | 与面板推送参数相同 | 把 `handleIptvSourcePush` / `handleEpgSourcePush` 抽成纯函数后复用 |
| `refresh_data` | `target=channels/epg` | `AppRefreshCoordinator` |
| `get_logs` | `limit`、`level?` | `Logger.history` |

### 6.4 工具注解（ToolAnnotations）

- 所有只读工具标 `readOnlyHint: true`。
- `change_channel`、按 `time` / `position_sec` 的 `seek`、按 `index` 的 `switch_line` 标 `idempotentHint: true`。
- 控制类工具都标 `destructiveHint: false`、`openWorldHint: false`。
- 管理级的写工具标 `destructiveHint: true`，客户端会弹确认。

### 6.5 示例

`tools/list` 中的一项：

```json
{
  "name": "change_channel",
  "title": "换台",
  "description": "切换电视正在播放的频道。channel 可填名称、别名或频道号；不确定名称时先调用 search_channels。返回切换后的播放状态。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "channel":   { "type": "string",  "description": "频道名称/别名/频道号，如 \"CCTV-5\"、\"浙江卫视\"、\"5\"" },
      "direction": { "type": "string",  "enum": ["next", "prev"], "description": "按列表顺序换到下一个/上一个频道，与 channel 二选一" },
      "line":      { "type": "integer", "minimum": 0, "description": "线路序号（从 0 开始），缺省用上次可用线路" },
      "wait":      { "type": "boolean", "default": true, "description": "是否等到开始播放或报错再返回" }
    }
  },
  "annotations": { "readOnlyHint": false, "destructiveHint": false, "idempotentHint": true, "openWorldHint": false }
}
```

候选不唯一时的 `tools/call` 结果：

```json
{
  "resultType": "complete",
  "isError": true,
  "content": [{ "type": "text", "text": "「卫视」匹配到多个频道，请指定其一：湖南卫视(21)、浙江卫视(22)、江苏卫视(23)、东方卫视(24)、北京卫视(25)" }]
}
```

成功时返回切换后的状态（`structuredContent` 是同一份对象）：

```json
{
  "resultType": "complete",
  "content": [{ "type": "text", "text": "{\"result\":\"playing\",\"channel\":{\"name\":\"CCTV-5 体育\",\"number\":5},\"programme\":{\"title\":\"NBA常规赛\",\"end\":\"2026-11-19T21:30:00+08:00\"}}" }],
  "structuredContent": {
    "result": "playing",
    "channel": { "name": "CCTV-5 体育", "number": 5 },
    "programme": { "title": "NBA常规赛", "end": "2026-11-19T21:30:00+08:00" }
  }
}
```

---

## 7. 状态模型（`get_player_status`）

```json
{
  "now": "2026-11-19T20:01:13+08:00",
  "timezone": "Asia/Shanghai",
  "app": { "version": "x.y.z", "screen": "player" },
  "player": {
    "state": "playing",
    "mode": "timeshift",
    "error": null,
    "channel": {
      "name": "CCTV-5 体育", "number": 5, "group": "央视",
      "line": { "index": 0, "count": 3 },
      "catchup": true
    },
    "programme": {
      "now":  { "title": "NBA常规赛", "start": "2026-11-19T19:30:00+08:00", "end": "2026-11-19T21:30:00+08:00" },
      "next": { "title": "体育新闻", "start": "2026-11-19T21:30:00+08:00", "end": "2026-11-19T22:00:00+08:00" }
    },
    "position": { "kind": "wallclock", "at": "2026-11-19T19:52:40+08:00", "behind_live_sec": 513 },
    "speed": 1.0,
    "core": "media3",
    "video": { "width": 1920, "height": 1080, "fps": 50, "bitrate_kbps": 8000 }
  }
}
```

- `app.screen`：取值 `player`、`home`（主进程首页 / 设置）或 `none`（只有服务在跑）。
- `player.state`：取值 `idle`、`loading`、`buffering`、`playing`、`paused`、`error`。
  - 由 `isBuffering`、`isPlaying`、`userPaused`、`error`、`componentNotReady` 推出。
  - IJK 不上报缓冲事件，所以要以 `onReady` 兜底，否则会一直停在 `buffering`。
- `player.mode`：取值 `live`、`timeshift`（`isInTimeShift`）、`catchup`（真实节目回看）、`external`（`isExternalPlayback`：投屏或 `play_url`）。
- `player.position.kind`：
  - 直播、时移、回看用 `wallclock`，复用 `reloadPlaybackControllerPosition` 算出的绝对时间；
  - 点播用 `media`，给出 `position_sec` / `duration_sec`。
- 播放器没运行时，`player` 为 `null`，只返回 `now` 和 `app`。

---

## 8. seek 语义

| 当前模式 | `offset_sec` | `time` | `position_sec` |
|---|---|---|---|
| 点播 / 投屏推流（有 duration、非直播） | `seekTo(pos + Δ)` | 不支持，回 isError | `seekTo` |
| 回看（真实节目） | 在节目时间轴内移动，夹在节目区间里 | 必须落在节目区间内，否则回 isError 并建议改用 `play_programme` | 换算为 `startAt + position` |
| 直播且可回看（`supportPlayback`，RELOAD_URL） | 进入时移（虚拟节目窗）；向前超过当前时刻就回直播 | 同左：`time > now` 时回直播；早于回看窗口时回 isError | 不支持 |
| 直播不可回看 | 走 SEEK 模式、有缓冲区 duration 时按 `seekTo` 处理（与遥控一致），否则回 isError：「当前线路不支持时移」 | 同左 | 同左 |

**实现方式**：

1. 把 `seekByKey(mainContentState, deltaMs)` 拆成两步：「算出当前绝对位置」和「按目标位置重载或 seekTo」。遥控按键和远程命令共用这两步。
2. `time` 入参换算成 `目标时刻 − 当前绝对位置`，作为 delta 走同一条路。
3. 返回 seek 后的绝对位置。

遥控长按累计提示等 UI 反馈保持不变。

---

## 9. 配置项与三端同步（规则 13）

**新增 Configs**

| 键 | 默认值 | 说明 |
|---|---|---|
| `mcpEnable` | `false` | 总开关 |
| `mcpToken` | `""` | 首次开启时自动生成 |
| `mcpPermissionLevel` | `CONTROL` | 权限级别 |
| `mcpShowNotice` | `true` | 电视端提示，待确认 |

**App**：在「设置 → 投屏与扩展」下新增「AI 助手（MCP）」，包含开关、权限级别、令牌（查看 / 重置）、连接地址（`http://<IP>:<端口>/mcp`）、电视提示开关。只新增条目，沿用现有组件外观。

**面板（mytv-panel，`cast` 页）**：

- 同样的四项设置；
- 「客户端配置」卡片：按客户端生成可复制的配置片段（见 §10）；
- 「测试连接」：调用 `tools/list`，显示工具数量。

改完 Configs 后，用 android-to-angular-sync 同步类型，再构建并回拷到 `tv/src/main/assets/panel`。

**文档（mytv-doc）**：新增「AI 助手（MCP）」页，内容包括开启步骤、各客户端接入、工具清单、权限说明和常见问题（IP 变化、悬浮窗权限、令牌泄露后重置）。

---

## 10. 客户端接入（由面板生成）

**Claude Code**（原生支持 HTTP 传输）：

```bash
claude mcp add --transport http mytv http://192.168.1.10:10591/mcp \
  --header "Authorization: Bearer <token>"
```

**支持 Streamable HTTP 的客户端**（Cursor、Cherry Studio 等），通用写法：

```json
{ "mcpServers": { "mytv": { "url": "http://192.168.1.10:10591/mcp",
                            "headers": { "Authorization": "Bearer <token>" } } } }
```

**只支持 stdio 的客户端**（如 Claude Desktop 本地配置），通过 `mcp-remote` 转接：

- 局域网 HTTP 需要加 `--allow-http`；
- Windows 上 args 里的空格会被拆坏，所以令牌放进 env；
- `Authorization:` 的冒号两边不留空格。

```json
{ "mcpServers": { "mytv": {
    "command": "npx",
    "args": ["-y", "mcp-remote", "http://192.168.1.10:10591/mcp", "--allow-http",
             "--header", "Authorization:${AUTH_HEADER}"],
    "env": { "AUTH_HEADER": "Bearer <token>" } } } }
```

---

## 11. 待确认

1. **「切换」的范围**：我按「线路 + 订阅源」放进 P1，内核、音轨字幕、画面比例放 P2。如果你指的是别的（比如横竖屏、节目单源），请告诉我。
2. **默认权限级别**：推荐「播放控制」，也可以默认「只读」。
3. **电视端提示**：MCP 操作时在电视上弹 Snackbar，要不要（草案默认开）。
4. **面板整体鉴权**：要不要顺带给整个面板加令牌鉴权。这会影响面板的登录体验，建议另开一项。
5. **电视未在直播页时的只读查询**：推荐回错误提示，不打扰屏幕；也可以改成自动拉起播放器。

---

## 12. 实现拆分与验证

### 12.1 文件落点

| 文件 | 进程 | 内容 |
|---|---|---|
| `tv/.../mcp/McpEndpoint.kt`（新） | 主 | JSON-RPC 分发、版本协商、鉴权、Origin、异步回包 |
| `tv/.../mcp/McpTools.kt`（新） | 主 | 工具表：schema、权限、handler、频道解析、wait 轮询 |
| `tv/.../mcp/McpModels.kt`（新） | 共用 | 状态、频道、节目、命令 DTO（`@Serializable`） |
| `tv/.../remote/PlayerRemoteClient.kt`（新） | 主 | 判活、call、冷启动拉起 |
| `tv/.../remote/PlayerRemoteProvider.kt`（新） | :player | `call()` → 主线程 → `RemoteControlBridge` |
| `tv/.../remote/RemoteControlBridge.kt`（新） | :player | attach/detach、`PendingRemoteCommand` |
| `HttpServer.kt` | 主 | 注册 `POST/GET/DELETE /mcp`（几行） |
| `MainContent.kt` | :player | attach handler、消费 pending、拆出 `seekByKey` 的计算 |
| `PlayerScreen.kt` | :player | 把切源回调传进 handler |
| `PlayerActivity.kt` | :player | 处理 `EXTRA_REMOTE_COMMAND` |
| `AndroidManifest.xml` | — | 声明 provider |
| `Configs.kt` + 设置页 | — | 4 个配置项；面板与文档按 §9 同步 |

### 12.2 验证

- **JVM 单测**：
  - JSON-RPC 分发：两种握手、`tools/list` 按级别过滤、未知方法、401/403；
  - 频道解析：号码、别名、精确、多候选；
  - seek 换算：`time` → delta，以及回看、时移、点播三种模式的边界；
  - 状态序列化。
- **模拟器（CI 构建的 APK）**：
  - 用 `/api/configs` 推测试源并开启 MCP；
  - 用 curl 逐个工具调用，配合截屏核对电视画面；
  - 冷启动路径：先强杀 `:player`，再调 `change_channel`。
- **协议**：用 `npx @modelcontextprotocol/inspector` 连接校验 schema。
- **端到端**：用 Claude Code 实际执行「换到 CCTV-5」「今晚湖南卫视放什么」「回看昨晚 8 点的新闻联播」「往回倒 5 分钟」。
