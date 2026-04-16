---
agent: 'agent'
description: 'Use the vendored ui-aesthetics skill to generate, review, or refactor a web UI with cleaner composition, calmer states, restrained motion, and coherent depth.'
---

## Task

Use the vendored `ui-aesthetics` guidance in this workspace to improve or evaluate a web UI.

Start by loading these files:

- #file:../../.agent-skills/ui-aesthetics/.shared/ui-aesthetics/core.md
- #file:../../.agent-skills/ui-aesthetics/.shared/ui-aesthetics/reference-map.md
- #file:../../.agent-skills/ui-aesthetics/.shared/ui-aesthetics/usage.md

Then load only the detailed references you need from `../../.agent-skills/ui-aesthetics/references/` and apply the guidance to this request:

${input:task:Describe the UI generation, review, or refactor task}

## Output expectations

- state the route and a short visual thesis first
- preserve requested scope and information density
- prioritize structure before decoration
- keep recommendations concise, specific, and implementation-oriented
