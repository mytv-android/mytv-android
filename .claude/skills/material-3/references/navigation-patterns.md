# MD3 Navigation Patterns

Guide for choosing and implementing Material Design 3 navigation components.

## Jetpack Compose (primary)

Use **`androidx.compose.material3`**: `NavigationBar`, `NavigationRail`, `NavigationDrawerItem`, `ModalNavigationDrawer`, `DismissibleNavigationDrawer`, `PermanentNavigationDrawer`, `NavigationBarItem`, `NavigationRailItem`, top app bars, and **`Scaffold`**.

Wire destinations with **Navigation Compose** (`NavHost`, `composable`, `rememberNavController`). For **adaptive** UIs, use **`calculateWindowSizeClass`**, **`androidx.compose.material3.adaptive`**, or **`currentWindowAdaptiveInfo`** / **`NavigableListDetailPaneScaffold`**.

```kotlin
Scaffold(
    bottomBar = {
        NavigationBar {
            destinations.forEach { dest ->
                NavigationBarItem(
                    selected = currentRoute == dest.route,
                    onClick = { navController.navigate(dest.route) },
                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                    label = { Text(dest.label) }
                )
            }
        }
    }
) { innerPadding ->
    NavHost(
        navController = navController,
        startDestination = "home",
        modifier = Modifier.padding(innerPadding)
    ) { /* composable routes */ }
}
```

---

## Navigation Component Selection

### Decision Tree

```
How many primary destinations?
├── 2 destinations → Tabs (primary)
├── 3-5 destinations
│   ├── Compact screen (<600dp) → Navigation Bar (bottom)
│   ├── Medium screen (600-839dp) → Navigation Rail (side)
│   └── Expanded+ screen (840dp+) → Navigation Drawer (side) or Rail
├── 6+ destinations
│   ├── Compact → Navigation Drawer (modal)
│   ├── Medium → Navigation Drawer (standard) or Rail + overflow menu
│   └── Expanded+ → Navigation Drawer (standard)
└── Hierarchical (nested sections)
    └── Navigation Drawer with sections
```

### Quick Reference

| Component | Destinations | Screen Size | Persistence | Position |
|-----------|-------------|-------------|-------------|----------|
| Navigation Bar | 3-5 | Compact | Persistent | Bottom |
| Navigation Rail | 3-7 | Medium | Persistent | Side (start) |
| Navigation Drawer | Unlimited | Expanded+ | Standard or Modal | Side (start) |
| Tabs | 2+ related views | Any | Persistent | Top (below app bar) |

## Navigation Bar

**Use when**: 3-5 primary destinations on compact (mobile) screens.
**Position**: Bottom of screen, always visible.
- Fixed at bottom, full width
- 3-5 navigation items with icon + label
- Active item shows filled icon + indicator pill
- Height: 80dp
- Elevation level 2 (3dp)

### Guidelines
- Always show labels (don't use icon-only)
- Use filled icons for active state, outlined for inactive
- Don't use for fewer than 3 or more than 5 destinations

## Navigation Rail

**Use when**: 3-7 primary destinations on medium screens (tablets).
**Position**: Start edge (left in LTR), always visible.
- Width: 80dp
- Optional FAB at top
- Navigation items vertically stacked
- Active item shows indicator pill
- Elevation level 0

### Guidelines
- Align items to top (below optional FAB)
- Show labels always (recommended)
- FAB at top is optional but common

## Navigation Drawer

**Use when**: Many destinations, expanded screens, or deep hierarchies.
**Position**: Start edge, standard (persistent) or modal (overlay).

### Standard Drawer (Persistent)
Always visible alongside content. Width: 360dp.
- Uses `surface-container` background

### Modal Drawer (Overlay)
Overlays content with a scrim. Used on smaller screens.
- Elevation level 1 and scrim overlay
- Group destinations with dividers and section headers
- Active item uses `secondary-container` background
- Shape: `large` on end corners (right edge in LTR)

## Top App Bar

**Use when**: Every screen needs a title and optional actions.

### Variants

| Variant | Title | Height | Scroll Behavior |
|---------|-------|--------|----------------|
| Center-aligned | Center | 64dp | Elevates to level 2 on scroll |
| Small | Start-aligned | 64dp | Elevates to level 2 on scroll |
| Medium | Bottom, start-aligned | 112dp | Collapses to 64dp on scroll |
| Large | Bottom, start-aligned | 152dp | Collapses to 64dp on scroll |

**Jetpack Compose:** `TopAppBar`, `CenterAlignedTopAppBar`, `MediumTopAppBar`, `LargeTopAppBar`, and expressive variants per BOM.

## Tabs

**Use when**: Switching between related content at the same hierarchy level.

- **Primary tabs**: Top-level content switching
- **Secondary tabs**: Sub-sections within primary content

**Jetpack Compose:** `TabRow`, `PrimaryTabRow`, `SecondaryTabRow`, `Tab`, `LeadingIconTab`.

## Responsive Navigation Pattern

The key MD3 pattern: navigation component transforms across breakpoints.

```
Compact (<600dp):   Navigation Bar (bottom)
Medium (600-839dp): Navigation Rail (side)
Expanded (840dp+):  Navigation Drawer (side, standard)
```

### Jetpack Compose Adaptive Navigation

```kotlin
@Composable
fun AdaptiveNavigationScaffold(
    destinations: List<NavigationDestination>,
    currentRoute: String,
    onNavigate: (String) -> Unit,
    content: @Composable () -> Unit
) {
    val windowSizeClass = calculateWindowSizeClass(activity)
    val navComponent = when (windowSizeClass.widthSizeClass) {
        WindowWidthSizeClass.Compact -> NavigationType.BOTTOM_NAVIGATION
        WindowWidthSizeClass.Medium -> NavigationType.NAVIGATION_RAIL
        else -> NavigationType.NAVIGATION_DRAWER
    }

    when (navComponent) {
        NavigationType.BOTTOM_NAVIGATION -> {
            Scaffold(
                bottomBar = { NavigationBar { /* items */ } },
                content = { padding -> Box(modifier = Modifier.padding(padding)) { content() } }
            )
        }
        NavigationType.NAVIGATION_RAIL -> {
            Row {
                NavigationRail { /* items */ }
                content()
            }
        }
        NavigationType.NAVIGATION_DRAWER -> {
            PermanentNavigationDrawer(drawerContent = { /* items */ }) {
                content()
            }
        }
    }
}
```
