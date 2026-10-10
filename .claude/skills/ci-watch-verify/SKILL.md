---
name: ci-watch-verify
description: push 之后观察 Kotlin CI（mytv-android/mytv-Internal 的 beta 分支）：跑完则下载预发布 APK 在 TV 模拟器上验证 Python 服务全流程，失败则定位修复并重推，验证完成即取消定时任务。当用户说「盯着 CI」「push 后验证」「watch ci」「验证 APK」「跑完验证」时使用；每次 push 之后也应主动启动本流程。
model: claude-sonnet-5-5
---

# CI 观察 → APK 模拟器验证

节奏：**push 之后新建一个 5 分钟一次的应用定时任务（routines）**——用
`mcp__scheduled-tasks__create_scheduled_task`（cronExpression `*/5 * * * *`），taskId **每轮新起**、
带本轮 sha 前缀（重名可加 `-vN`），侧栏「Scheduled」可见、可手动 Run now。
**禁用 SDK `CronCreate`**：2026-10-10 二次实测，会话级 cron 在本应用**一次都不触发**，死路，不要再用。
**每轮必须新起任务，绝不复用/更新旧任务。**创建后立即用 Edit 给新任务的 SKILL.md frontmatter
补 `model: claude-sonnet-5-5`（create/update 都会洗掉该字段）。
**执行一律派 sub-agent；`model` 必须显式指定 `claude-sonnet-5-5`**（Agent 工具的枚举值写作 `"sonnet"`，
不得省略、不得用其他模型）：轮次 session 自身模型可能仍是 fable（frontmatter 未必生效，历史多次发生），
重活由 sub-agent 承担才能保证跑在 sonnet-5-5 上；主会话只做状态判断、去重与汇报。
派发前先写 inprogress 标记防重入（见 §1）。
每轮只做一次检查，**不要在对话里 sleep/轮询**；验证成功或不再需要时停用/删除本任务（见 §4）。

## 1. 查最新 run

开工先看标记文件 `$TEMP/ci-watch-verify-<sha8>-passed.json`：若其中的 `sha` 与最新 run 的 headSha
一致，说明本轮验证已通过——直接汇报「已通过（版本 V…）」并停用本任务（§4），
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
推完等下次定时任务观察新 run。

## 4. 收尾

用户要求「跑完就取消」：验证成功或确认不用再跟时，先写标记文件
`$TEMP/ci-watch-verify-<sha8>-passed.json`（`{"sha": "<headSha前8位>", "version": "V…", "time": "…"}`），
再尝试 `mcp__scheduled-tasks__update_scheduled_task(taskId="<本轮taskId>", enabled=false)` 停用；
被拒（调度器不允许任务停用启动它的那次会话自身，实测）就在汇报中注明
「请在普通会话里删除 <本轮taskId> 任务」。只操作本轮自己的任务；不得借此更新/复用它轮的旧任务。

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
