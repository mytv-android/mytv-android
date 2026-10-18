---
name: ci-watch-verify
description: push 之后观察 Kotlin CI（默认 mytv-android/mytv-Internal 的 beta 分支，也可指定 fork）：跑完则下载预发布 APK 在 TV 模拟器上验证（Python 服务全流程或指定场景），失败则定位修复并重推，验证完成即删除本轮 cron。监控一律用 CronCreate，禁用 scheduled-tasks。当用户说「盯着 CI」「push 后验证」「watch ci」「验证 APK」「跑完验证」时使用；每次 push 之后也应主动启动本流程。
model: claude-sonnet-5-5
---

# CI 观察 → APK 模拟器验证

节奏：**push 之后用 `CronCreate` 建一个 5 分钟一次的会话级 cron**（cron 表达式 `*/5 * * * *`，
`recurring: true`；除非用户要求跨重启，否则 `durable: false`）。
**禁止使用 `mcp__scheduled-tasks__*`**：用户 2026-10-18 明确要求「后续改用 cron 监控，不许再用 scheduled」。
cron 的 `prompt` 必须自包含：写明仓库/分支/sha、标记文件路径、sub-agent 派发要求和收尾删除方式。
**执行一律派 sub-agent；`model` 必须显式指定 `claude-sonnet-5-5`**（Agent 工具的枚举值写作 `"sonnet"`，
不得省略、不得用其他模型）：轮次 session 自身模型可能不是 sonnet，重活由 sub-agent 承担；
主会话只做状态判断、去重与汇报。派发前先写 inprogress 标记防重入（见 §1）。
每轮只做一次检查，**不要在对话里 sleep/轮询**；验证成功或不再需要时用 `CronDelete` 删除本轮 job（见 §4）。
注意：会话级 cron 只在 REPL 空闲时触发，应用重启/关闭后会丢失；需要跨重启才用 `durable: true`
（写入 `.claude/scheduled_tasks.json`，recurring job 7 天后自动过期）。cron 不触发时直接报告用户，
**不得擅自切回 scheduled-tasks**。

## 1. 查最新 run

开工先看标记文件 `$TEMP/ci-watch-verify-<sha8>-passed.json`：若其中的 `sha` 与最新 run 的 headSha
一致，说明本轮验证已通过——直接汇报「已通过（版本 V…）」并删除本轮 cron job（§4），
不要重复下载 / 安装 / 验证。另：`$TEMP/ci-watch-<sha8>-inprogress.json` 存在且时间在 30 分钟内表示
上一轮 sub-agent 仍在验证（多轮触发会重叠），本轮直接结束。

```bash
gh run list --repo mytv-android/mytv-Internal --branch beta --limit 1 \
  --json databaseId,status,conclusion,headSha,displayTitle
```

- `status != "completed"` → 本轮结束，等下次触发。
- `conclusion == "failure"` → §3。
- `conclusion == "success"` → §2。

## 2. 下载并验证（CI 成功）

产物是 GitHub **预发布**（tag = `V<versionName>`，如 `V3.0.0.660`）：

```bash
gh release list --repo mytv-android/mytv-Internal --limit 5
gh release download <tag> --repo mytv-android/mytv-Internal \
  --pattern "*x86-sdk23-original.apk" --dir "$TEMP/apk" --clobber
```

模拟器：AVD `TV_Test_1003`（Android 12 x86，user 构建）。adb/emulator 不在 PATH，
在 `~/AppData/Local/Android/Sdk/{platform-tools,emulator}`：

```bash
"$SDK/emulator/emulator.exe" -avd TV_Test_1003 -no-snapshot-load -no-boot-anim   # 已在跑则跳过
adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 5; done
adb install -r <apk>
adb shell monkey -p com.github.mytv.android -c android.intent.category.LAUNCHER 1
adb forward tcp:10591 tcp:10591; adb forward tcp:8767 tcp:8767
```

面板 API 验证（`http://127.0.0.1:10591`）：

1. `GET /api/python/status` → 运行环境 `notDownloaded`、`abi` 为 x86。
2. `POST /api/python/runtime/download` → 轮询到 `ready`（顺带验证 gitee 包与代码里的 SHA256 一致）。
3. `POST /api/python/selftest` → JSON 中 version/openssl/sqlite/socket 均有值。
4. `POST /api/python/service/save`：`codeSource=0` 的远程来源**不要传 code**（验证后台自动拉取）；
   也可用 `code` 传内联脚本快速验证。
5. `POST /api/python/service/start` → 状态 `running` 且 `ready=true`。
6. `curl -s http://127.0.0.1:8767/all.m3u` → 期望 m3u 内容。
7. `GET /api/python/service/log?id=…` → 期望脚本请求日志。
8. `POST /api/python/service/stop` → 端口关闭（curl 连接失败）。
9. 截图：`adb shell screencap -p /sdcard/s1.png && adb pull /sdcard/s1.png`。
   深链到设置页：`am start -n com.github.mytv.android/com.github.mytv.android.MainActivity
   --es nav_target settings --es nav_sub IPTV`（nav_sub 为设置分类/子页路由名，如 `SERVICE`「服务」、
   `COMPONENTS`「组件下载」）。注意：深链进入的页面即内层导航起始路由，返回键不会退出设置页，
   这是既有行为，不是 bug。

9.5 PHP 服务（验证 PHP 支持时）：
   - `POST /api/php/runtime/download` → 轮询 `/api/python/status` 的 `phpRuntime` 到 `ready`；
     `POST /api/php/selftest` 期望 version=8.4.26、curl/openssl 均有值。
   - 保存 PHP 测试服务（`POST /api/python/service/save`，`language=php` + `code` 内联）→ start → curl 服务端口，
     验证超全局 / `php://input` / `header()` / 状态码；更真实的脚本可用「拉取 HLS m3u8 并改写分片地址」的小代理。
   - 注意：运行环境包更新后必须 `am force-stop` 重启应用进程才会加载新的 libmytv_php.so（解释器进程内只 load 一次）。
   - 运行环境更新流程：本机 MSYS2 跑 `php_wrapper/build.sh`（4 ABI）→ `pack_php_runtime.py` → 由用户上传 gitee
     （tag `php-runtime-v<版本>`，覆盖旧文件）→ 更新 `PhpRuntimeManager.SHA256_BY_ABI` → 复验。

结果连同 APK 版本号报告给用户。

## 3. 修错（CI 失败）

```bash
gh run view <databaseId> --repo mytv-android/mytv-Internal --log-failed > "$TEMP/ci.log"
grep -E "e: file|error:" "$TEMP/ci.log"
```

修复 → 自检（见 `static-check` 技能）→ 提交 + `git push`（android 的分支上游是 `remote`）。
推完等下次 cron 触发观察新 run。

## 4. 收尾

用户要求「跑完就取消」：验证成功或确认不用再跟时，先写标记文件
`$TEMP/ci-watch-verify-<sha8>-passed.json`（`{"sha": "<headSha前8位>", "version": "V…", "time": "…"}`），
再调用 `CronList` 找到 prompt 中含本轮 `ci-watch-<sha8>` 的 job，用 `CronDelete` 删除。
只删除本轮自己的 job；不得借此操作/复用它轮的旧 job。若 `CronDelete` 失败，在汇报中注明 job id
供用户手动删除。

## 已知坑

- 设备端 Python 运行依赖 gitee `mytv_lib` release（tag `python-runtime-v3.11.14`）与
  `PythonRuntimeManager.SHA256_BY_ABI` **逐字节一致**；换包后必须重新上传，否则下载校验失败。
- APK 是 release 构建：`run-as` 不可用；设备文件用面板 `/api/file/content` 读写。
- 模拟器为 user 构建（`ro.debuggable=0`），zygote `wrap.` 机制不可用。
- 模拟器网络栈（QEMU slirp）在服务端 close 时会丢响应最后 2~30 字节：脚本里大响应按 EOF 读取会
  `IncompleteRead(...N more expected)`（小响应/keep-alive 读满 Content-Length 则完整；主机直连完整）。
  与运行环境无关，真机不受影响，勿据此改脚本或运行时。
- `adb push <dir> <已存在目录>` 会嵌套一层；多个文件要逐个 push。
- 前台服务在 Android 15+ 受 `dataSync` 限额影响，本流程在 Android 12 上不受影响。
- cron 是会话级的：只在 REPL 空闲时触发，应用关闭/重启即丢失。长 CI 等待要保持应用开着；
  若必须跨重启，创建时加 `durable: true`（7 天后自动过期）。
