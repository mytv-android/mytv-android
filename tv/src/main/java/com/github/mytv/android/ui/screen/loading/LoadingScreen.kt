package com.github.mytv.android.ui.screen.loading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.SnackbarUI
import com.github.mytv.android.ui.material.SnackbarType
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.platform.LocalContext
@Composable
fun LoadingScreen(
    modifier: Modifier = Modifier,
    onShowDialog: () -> Unit = {},
    toDashboardScreen: () -> Unit = {},
) {
    LaunchedEffect(Unit) {
        onShowDialog()
        toDashboardScreen()
    }
}

@Composable
fun LoadingBar(
    modifier: Modifier = Modifier,
    mainUiState: MainUiState,
    visibleProvider: () -> Boolean = { true },
) {
    val context = LocalContext.current
    val text = remember(mainUiState) {
        when (mainUiState) {
            is MainUiState.Ready -> context.getString(R.string.ui_channel_info_ready)
            is MainUiState.Loading -> mainUiState.message ?: context.getString(R.string.ui_channel_info_loading)
            is MainUiState.Error -> mainUiState.message ?: context.getString(R.string.ui_channel_info_load_failed)
        }
    }
    val snackbarType = remember(mainUiState) {
        when (mainUiState) {
            is MainUiState.Ready -> SnackbarType.SECONDARY
            is MainUiState.Loading -> SnackbarType.PRIMARY
            is MainUiState.Error -> SnackbarType.ERROR
        }
    }
    val icon = Filled.ErrorRes
    val isLoading = remember(mainUiState) {
        when (mainUiState) {
            is MainUiState.Ready -> true
            is MainUiState.Loading -> true
            is MainUiState.Error -> false
        }
    }
    SnackbarUI(
        modifier = modifier,
        visibleProvider = visibleProvider,
        textProvider = {text},
        positionProvider = {Alignment.TopCenter},
        showLeadingIconProvider = {true},
        leadingIconProvider = {icon},
        leadingLoadingProvider = {isLoading},
        typeProvider = {snackbarType}
    )
}
