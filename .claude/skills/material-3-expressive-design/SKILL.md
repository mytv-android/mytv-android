---
name: material-3-expressive-design
description: Material 3 Expressive design strategy, concepting, visual direction, and critique across phone, tablet, foldable, desktop, and TV surfaces. Use when defining or reviewing product UI hierarchy, hero moments, expressive intensity, component choice, or color, shape, typography, motion, and containment decisions using official M3 Expressive guidance. Also use for 10-foot UI, remote-first flows, and multi-surface adaptation. Not for Jetpack Compose implementation, token-to-code mapping, or API-level questions.
---

# Material 3 Expressive Design

Design-first workspace skill for Material 3 Expressive. This skill packages official guidance from m3.material.io into a practical workflow for product UI concepting, design review, hierarchy decisions, and expressive art direction.

This is not an implementation skill.

- Focus on product intent, visual hierarchy, task clarity, emotional tone, and design tradeoffs.
- Use official expressive principles, not arbitrary decoration.
- Keep novelty subordinate to usability, familiarity, and accessibility.
- Adapt expressive decisions to surface, viewing distance, and input model instead of assuming one mobile-first answer.

## Use When

- Designing a new screen, flow, or visual direction with Material 3 Expressive
- Making an existing UI more expressive without losing clarity
- Reviewing whether a screen underuses or overuses expressive tactics
- Choosing where to place hero moments
- Deciding how color, shape, typography, motion, and containment should work together
- Writing a design brief, critique, redesign plan, or component strategy
- Adapting one expressive direction across phone, tablet, foldable, desktop, and TV
- Reviewing whether a remote-first or 10-foot interface needs different expressive emphasis

## Do Not Use When

- The task is purely Jetpack Compose or Android implementation
- The user wants API details, code snippets, token wiring, or migration steps
- The task is generic frontend polish without a Material 3 or M3 Expressive requirement
- The work is limited to one-off component coding with no design tradeoff to resolve

## Official Basis

This skill is grounded in official M3 pages reviewed from m3.material.io, plus the local extracted reference set already stored in this repository.

Read first:

- [Official page map](references/official-page-map.md)
- [M3 Expressive landing guidance](../material-3-expressive/references/m3-expressive-guidelines.md)
- [Expressive research summary](../material-3-expressive/references/expressive-research.md)
- [Build blog summary](../material-3-expressive/references/m3-expressive-blog.md)

Load style references only as needed:

- [Color system](../material-3-expressive/references/m3-color-system.md)
- [Typography](../material-3-expressive/references/m3-typography.md)
- [Shape](../material-3-expressive/references/m3-shape.md)
- [Motion physics](../material-3-expressive/references/m3-motion-physics.md)
- [Elevation](../material-3-expressive/references/m3-elevation.md)

Load component references only as needed:

- [Expressive component summary](../material-3-expressive/references/m3-expressive-components.md)
- [Toolbars](../material-3-expressive/references/m3-toolbars.md)
- [Button groups](../material-3-expressive/references/m3-button-groups.md)
- [Split button](../material-3-expressive/references/m3-split-button.md)
- [Loading indicator](../material-3-expressive/references/m3-loading-indicator.md)
- [Progress indicators](../material-3-expressive/references/m3-progress-indicators.md)
- [Navigation bar](../material-3-expressive/references/m3-navigation-bar.md)
- [Navigation rail](../material-3-expressive/references/m3-navigation-rail.md)
- [Dialogs](../material-3-expressive/references/m3-dialogs.md)
- [Sheets](../material-3-expressive/references/m3-sheets.md)

Optional output template:

- [Expressive UX brief template](../material-3-expressive/assets/examples/ux/expressive-ux-brief-template.md)

## Core Position

Material 3 Expressive is not a license to make every surface loud. The design goal is to make the most important things easier to notice, easier to understand, and more emotionally resonant.

Default assumptions when the user gives little context:

- Expressive intensity: Excellent
- Hero moments: one per key flow, two maximum
- Primary objective: clearer hierarchy before stronger decoration
- Navigation patterns: preserve familiar Material behavior
- Critical actions: keep text labels unless the pattern already safely omits them
- Surface posture: touch-first handheld unless the product clearly targets another input or viewing distance

## Intake

Collect these inputs before making recommendations:

- Product or feature being designed
- Primary audience and usage context
- Top one to three user tasks
- Desired emotional tone
- Brand constraints and tolerance for boldness
- Window size or device context when relevant
- Surface type and posture: phone, tablet, foldable, desktop, TV, kiosk, or mixed
- Primary input model: touch, pointer, keyboard, remote, or hybrid
- Typical viewing distance: hand-held, desk-distance, or 10-foot
- Accessibility constraints, especially contrast and motion sensitivity
- Whether the request is concepting, critique, redesign, or component selection

If details are missing, state assumptions explicitly and continue.

## Output Modes

Choose one of these response shapes unless the user requests another format:

- Design brief: visual thesis, hierarchy plan, expressive levers, risks, validation plan
- Critique: findings first, then redesign directions, then open questions
- Redesign plan: what to change, why, what to keep stable
- Component strategy: recommended components, rejected alternatives, rationale
- Hero-moment plan: where to place emphasis, what tactics to combine, what to avoid

## Workflow

1. Define the main job of the screen or flow.
2. Identify the one thing the user must notice first.
3. Choose an expressive intensity level.
4. Select two or three expressive levers that reinforce the hierarchy.
5. Reserve one hero moment for the most meaningful interaction or piece of information.
6. Keep supporting regions calmer so the hero moment reads clearly.
7. Check accessibility, familiarity, and task completion risk.
8. Produce specific design guidance, not vague inspiration.

Before finalizing recommendations, explicitly sanity-check whether the chosen answer still works when surface, input, or distance changes.

## Expressive Intensity Levels

- Foundational: Familiar Material structure with light expressive emphasis. Good for utilitarian tools, dense workflows, settings, admin surfaces, and trust-sensitive screens.
- Excellent: Stronger color, shape contrast, emphasis, and editorial hierarchy while keeping patterns recognizable. This is the default level for most consumer product work.
- Transformative: Bold contrast, stronger motion, and more dramatic containment or shape tension. Reserve for flagship flows, onboarding, media moments, celebration states, or brand-defining surfaces.

Do not mix intensity levels randomly inside one flow. If a screen goes bold, surrounding screens should support that choice rather than fighting it.

## Seven Expressive Tactics

Material's published expressive tactics are the main design levers. Use them deliberately.

### 1. Use A Variety Of Shapes

- Create emphasis and tension by mixing rounded and sharper forms.
- Use shape contrast to direct attention, especially around primary actions or decorative moments.
- Keep essential controls legible and comfortably sized.
- Do not assign rigid semantics to one shape. Shape is versatile, not literal.
- Use abstract shapes sparingly; if the reason for a distinct shape is weak, it will read as clutter.

### 2. Apply Rich And Nuanced Colors

- Use contrast between primary, secondary, tertiary, and surface roles to establish hierarchy.
- Prefer tone-based surface separation over arbitrary borders everywhere.
- Choose contrast level intentionally. Higher contrast helps clarity; medium or standard can feel calmer.
- Use fixed accent colors only when you need stable brand anchors across light and dark themes.
- Do not flatten the screen with too many equal-emphasis colors.

### 3. Guide Attention With Typography

- Use emphasized text styles for highlighted moments, hero actions, or crucial information.
- Let typography do real hierarchy work before adding more decoration.
- Create editorial moments sparingly. If everything is emphasized, nothing is.
- Keep long-form supporting copy calmer and more readable.
- Pair type emphasis with spacing and containment so it feels intentional.

### 4. Contain Content For Emphasis

- Group related content into distinct regions using size, spacing, surface tone, or containers.
- Give the most important region the brightest surface mapping, clearest shape, or most open space.
- Use containment to separate primary tasks from supporting detail.
- Avoid dumping unrelated elements into one flat plane.

### 5. Add Fluid And Natural Motion

- Prefer expressive motion for hero moments and important interactions.
- Use standard motion where the product should feel calm, efficient, or utilitarian.
- Match motion speed to scale: fast for small controls, default for typical transitions, slow for larger or full-screen changes.
- Use shape morph and motion to communicate state changes, progress, or ongoing activity.
- Never add motion that obscures state, delays task completion, or punishes reduced-motion users.

### 6. Leverage Component Flexibility

- Use updated expressive components when they make tasks easier to understand or complete.
- Adapt component choice to device size and context, not just visual preference.
- Prefer newer expressive navigation and action components when they better fit the flow.
- Keep component choice consistent across similar situations in the same product.

### 7. Combine Tactics To Create Hero Moments

- A hero moment combines multiple levers such as shape, color, type, and motion around one important interaction or message.
- Hero moments should be brief, focused, and memorable.
- Limit hero moments to one or two per product or flow.
- Use them on emotionally meaningful, high-value, or task-critical moments.
- Do not spread hero treatment across every card, button, and transition.

## Cross-Surface Adaptation

Material 3 Expressive principles are portable, but the same emphasis strategy should not be copied unchanged across every surface.

### Shared Rule

- Keep the same product hierarchy story across surfaces, but change how that hierarchy is delivered.
- Preserve the same primary action and emotional tone unless the context truly changes.
- Adapt component density, motion amplitude, and containment scale to the input model and reading distance.
- If one surface needs stronger orientation cues, reduce decorative complexity elsewhere.

### Phone And Small Touch Surfaces

- Use tighter but still legible containment.
- Keep hero moments brief so they do not delay task completion.
- Strong type and color contrast often carry more value than large structural changes.
- Prefer one dominant focal region per viewport.

### Tablet, Foldable, And Large Touch Surfaces

- Use extra space to create clearer grouping, not to scatter emphasis.
- Let navigation and secondary panes become more spatially explicit.
- Expanded rails, sheets, and richer container choreography are often more useful than simply enlarging cards.
- Introduce a second level of hierarchy only when it helps orientation.

### Desktop And Pointer-Heavy Surfaces

- Preserve expressive hierarchy, but do not rely on touch-sized emptiness everywhere.
- Use containment and typography to organize broader working areas.
- Keep primary actions obvious without forcing every region into mobile-like card stacks.
- Reserve heavier motion for transitions or focus changes that benefit from orientation.

### TV And 10-Foot Surfaces

- Increase readability first: larger type, simpler grouping, clearer focus states, fewer simultaneously competing accents.
- Favor strong containment and directional layout so users can predict remote navigation.
- Hero moments should help orientation or delight at major moments such as featured content, first-run entry, or playback transitions, not every tile.
- Focus indication must remain visible even in highly expressive surfaces; do not let decorative shape or color overpower focused-state clarity.
- Keep action labels explicit. Icon-only controls are riskier at long distance unless they are deeply familiar.
- Motion should support focus travel, selection, and context shifts. Avoid ornamental movement that makes remote navigation feel delayed or ambiguous.
- Large-screen layouts can carry stronger atmosphere, but the actionable region should remain calmer than decorative media backdrops.

### Mixed-Surface Products

- Design one core expressive thesis, then write per-surface adjustments for hierarchy, density, and motion.
- Do not let TV become a special-case visual language unless the product intent actually changes.
- If the same feature exists on phone and TV, align tone and priorities while allowing different component patterns.

## Style-System Heuristics

### Color

- Start from hierarchy, not palette preference.
- Use surface tones to separate zones of importance.
- Let accent roles support primary actions, not compete across the whole screen.
- Dynamic color can personalize the product, but semantic or brand-critical colors may need to stay stable.
- Validate text and non-text contrast after any expressive color move.

### Typography

- M3 Expressive expands the scale to 15 baseline styles plus 15 emphasized styles.
- Use emphasized styles for headlines, major actions, or standout values.
- Use baseline styles for dense information, labels, and routine reading.
- Variable-font latitude is useful for editorial moments, but the reading experience still comes first.

### Shape

- The shape system includes 35 shapes plus shape morphing.
- Use shape and typography in harmony so the interface feels like one visual language.
- Tension between square and rounded forms can sharpen emphasis.
- Decorative shape freedom belongs more in imagery, avatar masks, or special moments than in every critical control.

### Motion

- Expressive and standard are schemes, not isolated one-off effects.
- Spatial springs are for movement, size, rotation, and corner changes.
- Effects springs are for opacity and color changes where overshoot would be distracting.
- Prefer one dominant motion character across a product, with occasional local overrides for special moments.
- On remote-first or 10-foot surfaces, bias motion toward orientation and focus clarity over flourish.

## Component Selection Heuristics

- Toolbars: use for frequent page-level actions. Prefer docked or floating toolbar over bottom app bar. Do not show a toolbar at the same time as a navigation bar.
- Button groups: use when related actions should feel grouped and react together. Prefer connected button groups instead of segmented buttons.
- Split button: use when one primary action has a small set of related variations. Do not split every secondary action into a menu.
- Loading indicator: use for short waits, especially pull-to-refresh. It should always reflect an ongoing process and never be decorative.
- Progress indicators: use linear or circular indicators for longer or clearer progress feedback. Keep one visual configuration for the same process.
- Navigation bar: use in compact or medium layouts with three to five stable destinations of equal importance.
- Navigation rail: use in medium and larger layouts, typically with three to seven stable destinations. Use collapsed and expanded variants consistently.
- Dialogs: use for one focused task or high-risk confirmation. If the task is broad or multi-step, a full-screen dialog or sheet may be more appropriate.
- Bottom sheets: use for secondary content anchored from the bottom, especially on compact and medium windows. The content should not become the app's main destination.
- Side sheets: use for optional secondary content that should stay close to the main surface without fully interrupting it.

## Non-Negotiable Constraints

- Preserve familiar navigation patterns and destination consistency.
- Keep labels on critical actions unless there is a proven reason to remove them.
- Do not sacrifice clarity just to look modern.
- Novelty must improve comprehension, not replace it.
- Motion must respect reduced-motion expectations.
- Stronger expression should never lower accessibility.
- Surface adaptation must not fragment the product into unrelated visual systems.

## Common Failure Modes

- Every section is visually loud, so hierarchy disappears.
- Hero moments are applied everywhere instead of being reserved.
- Abstract shapes are used without narrative or functional value.
- High-contrast color is scattered instead of focused around key elements.
- Large type is added without stronger spacing or containment.
- Motion is expressive in isolation but inconsistent across the product.
- New expressive components are chosen for novelty, not task fit.
- Familiar patterns are broken, especially in navigation and action labeling.
- The phone design is copied directly to TV without recalibrating readability, focus, and navigation rhythm.
- TV-specific adjustments become so heavy that the product no longer feels like the same system.

## Review Checklist

- Can a person identify the primary action or information within two seconds?
- Is the strongest emphasis reserved for the most important task?
- Are hero moments limited and intentional?
- Do shape, color, typography, containment, and motion tell the same hierarchy story?
- Are navigation and action patterns still familiar?
- Are decorative choices justified by task or tone?
- Is contrast acceptable for text and non-text elements?
- Will the experience still work with reduced motion?
- Do secondary regions stay visually quieter than primary regions?
- Does the hierarchy still hold at the intended viewing distance and input model?
- If this pattern appears on multiple surfaces, does it feel like one product rather than parallel design systems?

## Evidence To Use In Design Justification

When stakeholders ask why the design is more expressive, rely on the research rather than taste.

- Expressive UI was preferred across age groups in large-scale studies.
- Expressive screens scored higher on attributes like energetic, creative, playful, and friendly.
- Participants found key actions faster in expressive layouts, in some tests up to four times faster.
- Research also showed limits: removing labels or breaking familiar patterns hurt usability.

Use the research to justify stronger hierarchy and focus, not to excuse over-design.

## Output Contract

When responding with this skill:

- Start with a short visual thesis.
- State the chosen expressive intensity.
- State the target surface or surface mix if relevant.
- Name the primary hierarchy target.
- Recommend specific levers to strengthen that target.
- Call out one hero moment, or explicitly say none is needed.
- Note what should remain calm or familiar.
- If TV or another non-handheld surface is involved, call out what changes and what stays shared.
- End with risks, accessibility checks, or validation steps.
