Behavioral guidelines to reduce common LLM coding mistakes. Merge with project-specific instructions as needed.

**Tradeoff:** These guidelines bias toward caution over speed. For trivial tasks, use judgment.

## 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

## 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

## 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

## 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.

# AGENTS Guidelines for This Repository

This repository contains an Android application project. When working on the project interactively with an AI coding agent, please follow the guidelines below to ensure architectural consistency, maximum performance, and a smooth development experience.

## 1. Project Specifications
- **Minimum SDK:** 23 (or defined by project)
- **Target SDK:** 36
- **Language:** Kotlin (1.9+)
- **Build System:** Gradle (Kotlin DSL preferred)

## 2. Architecture & Design Patterns
We follow the official Android Architecture Guidelines:
- **Presentation Layer:** StateFlow/SharedFlow in ViewModels. UI defined in Jetpack Compose (or XML if legacy). Unidirectional Data Flow (UDF).
- **Domain Layer:** Optional UseCases for complex business logic.
- **Data Layer:** Repository pattern to abstract data sources (Room for local, Retrofit for remote).
- **Dependency Injection:** Hilt/Dagger (preferred) or Koin.

## 3. Asynchronous Programming
- **Concurrency:** Kotlin Coroutines exclusively. Avoid RxJava for new code (migrate if possible).
- **Dispatchers:** Inject Dispatchers (don't hardcode `Dispatchers.IO`) to allow testing.

## 4. UI Framework
- **Jetpack Compose:** Default choice for all new features. Follow Compose best practices (state hoisting, modifiers, no side-effects in composables).
- **Navigation:** Jetpack Navigation Compose.

## 5. Testing Philosophy
- **Unit Tests:** JUnit4/JUnit5, MockK for mocking, Turbine for Flow testing. 
- **UI Tests:** Compose Test Rule for UI components, Espresso for legacy XML.
- Prefer testing ViewModel state emission over testing implementation details.

## 6. External Documentation
- When asked to implement a functionality that you are not sure of, refer to the official [Android Developer Documentation](https://developer.android.com) or [Kotlin Documentation](https://kotlinlang.org) for additional context and best practices.

## 7. Useful Agent Skills Recap

| Skill Folder          | Purpose                                            |
| --------------------- | -------------------------------------------------- |
| `architecture/`       | Clean architecture, ViewModels, and Data Layer.    |
| `ui/`                 | Jetpack Compose best practices, Coil, Accessibility. |
| `performance/`        | Auditing Compose and Gradle build performance.     |
| `migration/`          | XML to Compose, RxJava to Coroutines.              |
| `testing_and_automation/` | Unit/UI Testing setup, Emulator automation scripts. |
| `concurrency_and_networking/` | Coroutines fixes, Retrofit networking.             |

---

Following these practices ensures that the agent-assisted development workflow stays reliable and consistent. When in doubt, always refer to the specific agent skills provided in `.github/skills/` for deeper task-specific context!

For Compose/Android UI work, follow the skill instructions in
`jetpack-compose-expert-skill/SKILL.md`. Consult reference files in
`jetpack-compose-expert-skill/references/` for patterns, pitfalls,
and source-code-backed guidance.

## 8. UI Framework
- **Jetpack Compose:** Default choice for all new features.
- **Navigation:** Jetpack Navigation Compose.
- **This is a TV app:** Use `handleKeyEvents` function instead of `onClick` for buttons.

## 9. External Documentation
When implementing unfamiliar functionality, refer to [Android Developer Documentation](https://developer.android.com) or [Kotlin Documentation](https://kotlinlang.org).

Do not compile the project locally. Instead, rely on the agent's understanding of Android development and the provided reference files in `jetpack-compose-expert-skill/references/` for patterns and best practices.

## 10. Static Error Check After Code Changes
After completing code changes, always perform a static error check by re-reading all modified files and verifying:
- No compilation errors (missing imports, type mismatches, unresolved references)
- No `@Composable` context violations (calling composable functions from non-composable lambdas/callbacks)
- All new parameters/callbacks are properly wired between caller and callee
- No unused imports or variables introduced by the changes

## 11. Commit Workflow
After modifying files, run the appropriate self-check first. If the check passes, stage the relevant files and create a descriptive git commit immediately without waiting for a separate commit request.

*Note to developers: Update this file whenever the project makes architectural shifts to ensure AI agents stay aligned with your conventions.*

## 12. Branch Operation Rules
Only modify and commit the the current branch, you're definitely not allowed to create any workflow branch and switch to it. 

## 13。 sync edition to others
After you change the Setting items, sync the edition to C:\PythonProject\mytv-panel, and build and copy the output back to the project in tv\src\main\assets\panel, then sync the edition to C:\PythonProject\mytv-doc to make the doc fit the new version.
## 14. 原生组件发布与推送

原生内核组件（IJK / FSPlayer / MPV / VLC 等）构建后**由 agent 自己上传**，不要留给用户，
也不要只在本地留个目录就说完事。

- 发布位置：GitHub `mytv-android/mytv-lib` 的 Release，tag 形如 `<urlPrefix>-v<version>`，
  例如 `ijk-libs-v0.9.6`、`mpv-libs-v0.41.0-av3a-ff9-094a2f8-r5`、`fsplayer-libs-v1.1.3-asr5`。
  资产命名与 `NativeLibraryManager.kt` 里拼 URL 的规则严格一致：
  `<urlPrefix>-<version>-<abi>.tar.bz2`，四 ABI 齐全。
- 版本号与 sha256 必须同步改进 `NativeLibraryManager.kt`，改完再提交。
- 网络：`gh`、下载大文件走本地代理
  `export https_proxy=socks5h://127.0.0.1:10808 http_proxy=socks5h://127.0.0.1:10808`；
  **`git push` / `git fetch` 反而必须去掉代理直连**（`env -u https_proxy -u http_proxy git ...`），
  走代理会卡在 `schannel: failed to receive handshake`。代理下载大文件会静默截断，
  下完必须核对字节数与 sha256，别把截断当成品。
- 上传后要回读校验（下载 arm64 资产对 sha256），确认 App 侧配置能真的拉到包。

推送规则：改动完成后按第 11 条提交，然后**主动推送**——应用仓库 `beta` 同时推 `origin`
（ldm0206/mytv-android）和 `remote`（mytv-android/mytv-Internal）；media 子模块、mijkplayer、
fsplayer、FFmpeg 各推各自分支。推送前先确认在该仓库是否有写权限，推不动就如实说明，
不要静默跳过。

`C:\PythonProject\build-av3a\ffmpeg-8.1.2` 同样推到 `mytv-android/FFmpeg`，分支名要带 `mpv-`
前缀（如 `mpv-fs-8.1.2-mediacodec-pool`）。这棵树默认是 shallow clone，直接 push 会因缺父
对象失败：先 `git fetch --deepen=500 origin` 补够历史再推。同时把该改动落成补丁存进
`build-av3a\FFToolChain\patches\ffmpeg-n8.1.2\`，保证重建路径可复现。

`FFToolChain` 的上游 debugly 仓库不可写，补丁推 `mytv-android/MRFFToolChainBuildShell`（fork）；
`fsplayer` 的 `.gitmodules` 已指向该 fork，新增补丁后要同步升子模块指针。

## 15. 视频浮层右上角状态不铺底

播放页右上角的频道号与日期时间（`ChannelScreenTopRight`、`DateTimeDetail`、`DatetimeScreen`）
一律**纯白正文 + 半透明黑描边**（`ui/material/OutlineText`），直接压在画面上：
不铺底色、不画 `VideoOverlayEdge.TopEnd` 角落渐变、不跟随主题配色。

- 「把时间改成白色」这类要求等于「连垫在它下面的东西一起去掉」，只换文字颜色不算完成；
  改之前先确认调用链里还有没有 `VideoOverlayScrim` / `Surface` / `background` 在给这块垫底。
- 新增或复用右上角状态的页面（经典选台、快捷操作、选台面板）都走同一个 `ChannelScreenTopRight`，
  不要再给它加 `showScrim` / `hazeState` 之类的前景遮罩参数。
