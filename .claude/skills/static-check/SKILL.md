---
name: static-check
description: Use when Kotlin source files have been edited, before marking work complete
user-invocable: false
---

# Static Check

Verify modified Kotlin files have no compilation errors after code changes.

## When to Use

After editing any `.kt` file, before reporting work as done.

## Checklist

1. **Re-read all modified files** — confirm changes are syntactically correct
2. **Imports** — no missing imports, no unused imports introduced by changes
3. **Type mismatches** — all function arguments match expected types
4. **Composable context** — no `@Composable` calls from non-composable lambdas/callbacks
5. **Parameter wiring** — all new parameters/callbacks properly passed between caller and callee
6. **Unreachable references** — no references to deleted/renamed symbols

## How

- Use `Read` to re-read each modified file
- Use `Grep` to verify imported symbols exist in the codebase
- Do NOT attempt to compile the project (per project guidelines)
