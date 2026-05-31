# Dynamic Cinema Expressive Redesign Design

Date: 2026-06-01

## Scope

Redesign the Android TV app's visual system across both the newer main UI under `tv/ui/screen/` and the legacy player UI under `tv/ui/screensold/`. The redesign must preserve existing functionality, D-pad navigation, and low-performance stability while making the app feel more aligned with Material Design 3 Expressive.

The selected direction is **Dynamic Cinema Expressive**: a premium cinematic TV experience led by Material 3 dynamic color, with one bold Dashboard hero moment and calmer operational screens elsewhere.

## Goals

- Improve first-impression quality when the app opens.
- Make Dashboard feel like a premium, modern TV lounge.
- Unify the main UI and legacy player UI into one visual system.
- Improve consistency of color, surface hierarchy, focus, shape, typography, spacing, and motion.
- Keep remote-control operation clear and predictable.
- Preserve performance on lower-end TV devices and boxes.

## Non-goals

- Do not replace the custom TV material component layer with stock components.
- Do not make every screen a hero moment.
- Do not introduce icon-only critical actions.
- Do not add global heavy navigation transitions.
- Do not depend on blur, complex animated backgrounds, or animation-only state communication.
- Do not rewrite the legacy player architecture as part of the visual redesign unless required for a specific visual-system integration.

## Visual Thesis

The app should feel like a **Material 3 dynamic-color premium TV cinema room**. Dashboard creates the strongest emotional entry point; every other surface inherits the same design language with lower intensity so playback, programme browsing, search, and settings remain fast to understand from a 10-foot distance.

Expressive intensity:

- Whole app baseline: **Excellent**.
- Dashboard first screen: localized **Transformative** moment.
- Player overlays, EPG grids, settings, search, and dense lists: expressive but restrained.

The primary hierarchy target is always clarity: on Dashboard, the next watching opportunity; during playback, the current channel/programme and focused action; in dense screens, the current focus and information grouping.

## Global Design System

### Dynamic Color

Material 3 dynamic color should be the leading color source. The redesign should avoid a fixed black/gold or manually art-directed palette as the foundation.

Use dynamic color through semantic roles:

- Deep surface roles establish the cinematic base.
- Primary and tertiary accents emphasize focus, selection, primary actions, and Dashboard hero content.
- Error and warning states stay semantic and recognizable.
- Dynamic colors must not reduce text or non-text contrast on TV surfaces.

High-chroma color should be concentrated rather than spread equally across the screen. Focus and primary actions should receive the strongest color treatment; secondary regions should remain quieter.

### Surface and Containers

Use tonal surface hierarchy instead of arbitrary alpha overlays as the main depth model:

- Background layer: `surface` / `surfaceDim` for the cinematic base.
- Content layer: `surfaceContainerLow` / `surfaceContainer` for cards, lists, EPG cells, settings rows, and results.
- Emphasis layer: `surfaceContainerHigh` / `surfaceContainerHighest` for focused, selected, current, and important regions.
- Overlay layer: high-contrast scrims plus tonal containers for player controls, dialogs, sheets, and contextual panels.

The redesign should reduce one-off transparent surface values where possible and replace them with consistent container hierarchy.

### Focus System

Focus is the primary interaction language on TV. Every interactive element must have a focus state that remains visible against dynamic color, imagery, video, and dark backgrounds.

Focus feedback should combine multiple signals:

- Tonal lift or role change.
- Shape or border emphasis.
- Optional scale on capable devices.
- Clear focus ring where needed.
- Typography emphasis for the focused label or title.

Focus must never rely on color alone. In dense screens such as EPG, settings, player controls, and MultiView, focus should be stable and predictable rather than decorative.

### Shape

Use a three-tier shape vocabulary:

- **Hero shape:** reserved for Dashboard's primary hero region. It can use the strongest large-radius or asymmetric expressive treatment.
- **Content shape:** used by channel cards, programme cards, favorite/history cards, search results, and list groups.
- **Utility shape:** used by player controls, settings controls, dialogs, confirmation actions, and dense task surfaces.

Shape variety should signal hierarchy, not decorate every component equally. Low-performance mode must still feel coherent if rounding is reduced or disabled.

### Typography

Typography should prioritize TV readability.

- Dashboard gets the only large editorial title moment.
- Current channel, current programme, selected items, and important status values can use emphasized styles.
- Routine labels, programme metadata, settings descriptions, and helper text should use calmer baseline styles.
- Critical actions keep explicit text labels.
- HarmonyOS Sans weights can be used to create hierarchy, but decorative type treatment should remain limited.

### Spacing and Density

Continue using the existing 960dp x 540dp TV design baseline and 12-column discipline. The redesign should make spacing feel intentional across screens:

- Dashboard: open, cinematic, spacious.
- Channels and EPG: denser, but with clear grouping and focus paths.
- Settings: calm, regular, and easy to scan.
- Player overlays: compact and readable without covering the video unnecessarily.
- MultiView: strict grid order and clear active-tile hierarchy.

## Dashboard Hero

Dashboard is the only full-strength hero moment.

### Role

Dashboard should become an entry stage for the app rather than a flat module list. Within two seconds, the user should see the most relevant next watching opportunity and understand where to press.

### Hero Region

The hero region should include:

- A large dynamic-color tonal container.
- A focused channel, programme, favorite, or recent watch item.
- Channel logo or programme identity when available.
- Programme progress or status metadata where useful.
- A clear primary text action such as play, continue watching, or view programme guide.
- A small set of secondary actions grouped quietly.

The hero must not depend on unstable poster assets. Existing channel logos, programme metadata, and history/favorite data are sufficient.

### Module Hierarchy

Dashboard modules should be grouped by task priority:

- Primary destinations: Live, EPG Guide, Channels, Favorites, Search, MultiView.
- Utility destinations: Push, Settings, About, Update.

Primary destinations can use larger cards or clearer grouping. Utility destinations should remain accessible but visually quieter.

### Favorites and History

Favorites and history should support the hero narrative:

- A favorite or recent item may feed the hero.
- Favorite rows become a browsable personal content shelf.
- History becomes a lower-weight continue-watching region.
- Empty states should be calm and premium, not error-like.

### Dashboard Focus Path

The expected path is:

1. Default focus lands on the hero content or hero primary action.
2. Right/down moves to primary modules.
3. Down moves to favorites and history.
4. Utility actions remain available without interrupting the watch path.

The Dashboard fails the design if its visual richness makes D-pad navigation harder to predict.

## Legacy Player UI

The player should feel visually unified with the rest of the app, but it should not become a second hero moment.

### Posture

The player uses a **utility cinematic** posture:

- Video content remains the visual star.
- Controls appear only when needed.
- Overlays use scrims, tonal containers, large readable text, and clear focus.
- Expressive styling supports operation instead of competing with playback.

### Information Layers

Player overlays should separate information into three layers:

- Main layer: current channel, current programme, playback state, progress.
- Action layer: play/pause, previous/next, favorite, guide, settings, source, audio/subtitle, display controls.
- Auxiliary layer: source, decoder, buffering, retry, diagnostics, and advanced state.

Only the relevant layer should be visually dominant at a given moment.

### Player Focus and Controls

Player controls should use the same focus system as the main UI. Connected action groups are appropriate for related actions, such as previous/play-next, favorite/guide/settings, or audio/subtitle/display options.

Critical player controls need text labels or visible labels/tooltips. Icon-only critical controls are not acceptable unless the action is universally obvious and already familiar in context.

### Contextual Programme and Channel Panels

Player-side channel and programme surfaces should be contextual panels rather than full EPG replacements:

- Current channel and programme are strongest.
- Nearby channels and programmes are quickly browsable.
- Detailed programme browsing remains the job of EPG Guide.
- Overlays should not stack many translucent layers over video at once.

### Loading and Error States

Loading, buffering, and error states should use Material roles clearly:

- Expressive indicators can be used for loading and buffering, but should remain compact.
- Error states use error roles and clear recovery actions.
- Retry, switch source, and return actions should be explicit.
- Diagnostic details remain secondary.

### Legacy Boundaries

The player redesign should prioritize high-frequency visual surfaces first:

- Main control overlay.
- Channel information overlay.
- Channel list and switching UI.
- Programme/EPG contextual panel.
- Loading, buffering, error, and retry states.

Low-frequency diagnostics and edge settings can be brought into alignment after the core playback surfaces are stable.

## Other Main Screens

### EPG Guide

EPG is already expressive-ready and should be refined rather than reinvented.

- Preserve the sidebar, hero, date bar, and grid structure if it continues to support navigation.
- Emphasize current time, current programme, selected cell, and focused row/column.
- Use tonal grouping to make time and channel scanning easier.
- Keep programme tiles scannable; do not make every tile a mini hero card.
- Keep EPG hero treatment lower intensity than Dashboard.

### Channels

Channels should become a clear browsing space:

- Selected group state is explicit.
- Channel cards share logo/name/status hierarchy.
- Current playing, favorite, unavailable, and focused states are distinct.
- Dynamic color is concentrated around focus and selection.
- Focus movement between group navigation and channel grid remains predictable.

### Favorites

Favorites should feel personal and calm:

- Use slightly more spacious cards than Channels where appropriate.
- Empty state should guide the user without feeling like an error.
- Favorite/unfavorite actions remain explicit.
- Visual language should align with Dashboard's personal content shelf.

### Search

Search is a utility screen and should prioritize efficiency:

- Input, keyboard, and results are clearly separated.
- Current input and focused key/result are obvious.
- Results reuse the same channel-card language as Channels and Favorites.
- Empty and no-result states provide clear next steps.

### Settings

Settings should be the calmest major surface:

- Preserve familiar category and subcategory structure.
- Make category, item title, current value, and description hierarchy clear.
- Use restrained tonal containers and stable list spacing.
- Controls use consistent Material 3 posture.
- Dangerous or error states keep semantic color and explicit labels.

### MultiView

MultiView should prioritize structure:

- Tiles remain strongly bounded.
- Active tile, focused tile, move mode, loading, error, and action-menu states are distinct.
- Controls do not cover more video content than necessary.
- Layout changes can animate on capable devices, but focus position must stay understandable.

### Supporting Screens

Push, About, Update, Agreement, and Loading should align with the global system:

- Push: step clarity and connection status.
- About: light brand expression, below Dashboard intensity.
- Update: version, risk, progress, and action clarity.
- Agreement: reading and confirmation priority.
- Loading: compact expressive indicator with clear fallback.

## Motion, Performance, and Accessibility

### Motion Tiers

Use device capability to determine animation intensity.

High-performance mode:

- Dashboard entrance and hero focus can use expressive spring motion.
- Focus transitions can include scale, tonal lift, and shape transition.
- Player overlays use short reveal motion.
- MultiView layout changes can use directional motion.

Standard mode:

- Keep short focus and panel transitions.
- Reduce broad scale and shape morphing.
- Avoid animated decorative backgrounds.

Low-performance mode:

- Disable or minimize motion.
- Preserve hierarchy through static tone, borders, spacing, labels, and typography.
- Do not rely on animation to convey focus or state.

### Motion Principles

Motion should only:

1. Confirm where focus moved.
2. Explain a hierarchy or state change.
3. Make the Dashboard entry feel premium.

Motion must not delay playback, channel switching, returning, list navigation, or settings changes.

### Performance Boundaries

Avoid these as baseline design tools:

- Global NavHost transitions.
- Heavy blur or glassmorphism as the main depth system.
- Large animated backgrounds behind dense UI.
- Simultaneous complex animation on many list or grid items.
- Player overlays that compete with video decoding or input latency.

### Accessibility and TV Readability

Every screen must pass these checks:

- Current focus is visible from a 10-foot distance.
- Text and non-text contrast remain sufficient across dynamic color themes.
- Important states are not color-only.
- Critical actions keep labels.
- Reduced-motion and low-performance modes retain full task completion.
- Error, warning, loading, and current-playing states remain semantically clear.

## Validation Plan

### First-Impression Quality

- Dashboard immediately feels more premium and modern.
- Dashboard hero is the strongest visual point.
- The next watch action is visible within two seconds.

### Global Consistency

- Dashboard, EPG, Channels, Favorites, Search, Settings, MultiView, and legacy player overlays feel like one product.
- Focus, shape, surface tone, typography, and action grouping follow shared rules.

### Remote-Control Experience

- Default focus is sensible.
- Directional paths are predictable.
- Focus never disappears into backgrounds or decorative color.
- Important actions remain labeled.

### Performance Stability

- Low-performance mode remains coherent and usable.
- Visual upgrades do not depend on heavy animation.
- Player overlays, channel switching, lists, and grids remain responsive.
- NavHost remains restrained.

### Functional Completeness

- Existing app destinations remain available.
- Player core operations remain available.
- Settings, dialogs, errors, loading, retry, and update flows remain clear.

## Suggested Implementation Order

1. Define shared visual-system foundations: dynamic color usage, surface hierarchy, focus treatment, shape tiers, typography emphasis, spacing rhythm, and motion tiers.
2. Apply the system to custom TV material components.
3. Build the Dashboard hero as the reference implementation.
4. Migrate main screens to the shared system: EPG, Channels, Favorites, Search, Settings, MultiView, and supporting screens.
5. Align legacy player high-frequency overlays and controls.
6. Validate the full app on normal and low-performance modes with remote navigation.

## Design Decisions Confirmed

- Scope: new main UI plus legacy player UI.
- Tone: premium cinematic base plus bold Expressive treatment.
- Hero location: Dashboard only.
- Success criteria: first-impression quality, global consistency, remote clarity, and performance stability.
- Layout flexibility: structural changes are allowed when function and D-pad experience do not regress.
- Color: Material 3 dynamic color leads.
- Motion: tiered by device performance.
