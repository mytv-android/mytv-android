---
name: ci-watch-verify
description: push 之后用阻塞式 `gh run watch ... --exit-status --interval 30` 等待 Kotlin CI（默认 mytv-android/mytv-Internal 的 beta 分支，也可指定 fork）：跑完则下载预发布 APK 在 TV 模拟器上验证（Python 服务全流程或指定场景），失败则定位修复并重推。监控一律直接执行 gh run watch，禁用 CronCreate 与 scheduled-tasks。当用户说「盯着 CI」「push 后验证」「watch ci」「验证 APK」「跑完验证」时使用；每次 push 之后也应主动启动本流程。
model: claude-sonnet-5-5
---

# CI 观察 → APK 模拟器验证

节奏：**push 之后直接执行阻塞式 `gh run watch`，由命令本身等待 CI 结束**（放后台 Bash，
`run_in_background: true`）：

```bash
export HTTPS_PROXY=socks5h://127.0.0.1:10808   # gh API 需本地 socks 代理
gh run watch <runId> --repo <owner/repo> --exit-status --interval 30
```

`--exit-status` 让命令以 0（成功）/非 0（失败）退出；harness 会在命令结束时通知，
**不要写 sleep/轮询循环，也不要手动反复查状态**。
**禁止 `CronCreate` 与 `mcp__scheduled-tasks__*`**：用户 2026-10-18 明确要求改为直接执行
`gh run watch`（cron 在本应用实测不触发）。

## 1. 定位 run 并等待

push 后先拿最新 run id，再 watch 它：

```bash
gh run list --repo <owner/repo> --branch beta --limit 1 \
  --json databaseId,status,conclusion,headSha,displayTitle
```

- `status != "completed"` → 对 `databaseId` 执行上面的 `gh run watch`，等完成通知。
- 已完成 → 直接看 `conclusion`。
- 若等待期间又 push 了新提交，以最新 run 为准，旧 watch 结果忽略（必要时停掉旧后台命令）。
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

修复 → 自检（见 `static-check` 技能）→ 提交 + `git push`（android 的分支上游是 `remote`，
用户指定 fork 时推 fork）。推完立即对新的 run 执行 `gh run watch`。

## 4. 收尾

验证成功或确认不用再跟时，直接汇报 APK 版本与验证结果即可；没有定时任务需要取消。
如需留痕，可写 `$TEMP/ci-watch-verify-<sha8>-passed.json`（`sha`/`version`/`time`），供下次人工查询。

## 已知坑

- 设备端 Python 运行依赖 GitHub `mytv-lib` release（tag `python-runtime-v3.11.14`）与
  `PythonRuntimeManager.SHA256_BY_ABI` **逐字节一致**；换包后必须重新上传，否则下载校验失败。
- APK 是 release 构建：`run-as` 不可用；设备文件用面板 `/api/file/content` 读写。
- 模拟器为 user 构建（`ro.debuggable=0`），zygote `wrap.` 机制不可用。
- 模拟器网络栈（QEMU slirp）在服务端 close 时会丢响应最后 2~30 字节：脚本里大响应按 EOF 读取会
  `IncompleteRead(...N more expected)`（小响应/keep-alive 读满 Content-Length 则完整；主机直连完整）。
  与运行环境无关，真机不受影响，勿据此改脚本或运行时。
- `adb push <dir> <已存在目录>` 会嵌套一层；多个文件要逐个 push。
- 前台服务在 Android 15+ 受 `dataSync` 限额影响，本流程在 Android 12 上不受影响。
- `gh run watch` 会一直阻塞到 run 结束；放后台执行（`run_in_background: true`）让会话保持可响应，
  完成时 harness 会通知。`--exit-status` 决定退出码，`--interval 30` 控制轮询频率。
- `gh`/`curl` 直连 api.github.com 会 EOF，必须先设 `HTTPS_PROXY=socks5h://127.0.0.1:10808`。
- 不要在会话里写 `sleep`/`while` 轮询 CI；`gh run watch` 本身就是唯一的等待机制。
