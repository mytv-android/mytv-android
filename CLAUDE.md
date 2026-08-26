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