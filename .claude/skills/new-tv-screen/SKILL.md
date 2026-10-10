---
name: new-tv-screen
description: Use when creating a new Android TV screen with D-pad focus handling, ViewModel, and navigation registration
disable-model-invocation: true
---

# New TV Screen Scaffold

Generate a new Android TV screen following project conventions.

## Arguments

- `$ARGUMENTS` — Screen name in PascalCase (e.g. "Settings", "Profile")

## Pattern

Create these files following the existing project structure under `tv/src/main/java/com/github/mytv/android/ui/screen/<name>/`:

### 1. Screen composable

```kotlin
// <Name>Screen.kt
package com.github.mytv.android.ui.screen.<name>

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.github.mytv.android.ui.screen.components.AppScreen

@Composable
fun <Name>Screen(
    viewModel: <Name>ViewModel = viewModel(),
    onBackPressed: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()

    AppScreen(onBackPressed = onBackPressed) {
        // Screen content with D-pad focusable elements
        // Use handleKeyEvents for interactive elements (NOT onClick)
    }
}
```

### 2. ViewModel

```kotlin
// <Name>ViewModel.kt
package com.github.mytv.android.ui.screen.<name>

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class <Name>UiState(
    val isLoading: Boolean = false,
)

class <Name>ViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(<Name>UiState())
    val uiState: StateFlow<<Name>UiState> = _uiState.asStateFlow()
}
```

### 3. Navigation registration

Add route to `Screens.kt` and register composable in the NavHost.

## Rules

- Use `handleKeyEvents` for all interactive elements (TV remote, not touch)
- Wrap content in `AppScreen` for consistent back handling
- Hoist state to ViewModel via `StateFlow`
- Follow existing screen naming: `<Name>Screen.kt`, `<Name>ViewModel.kt`
- Place in `tv/src/main/java/com/github/mytv/android/ui/screen/<name>/`
