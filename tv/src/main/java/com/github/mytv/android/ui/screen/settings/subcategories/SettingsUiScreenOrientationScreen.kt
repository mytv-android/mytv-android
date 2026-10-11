package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.adaptiveColumns
import com.github.mytv.android.ui.utils.handleKeyEvents

@Composable
fun SettingsUiScreenOrientationScreen(
    modifier: Modifier = Modifier,
    orientationProvider: () -> Configs.UiScreenOrientation = { Configs.UiScreenOrientation.AUTO },
    onOrientationChanged: (Configs.UiScreenOrientation) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val current = orientationProvider()
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 1.dp),
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    stringResource(R.string.ui_screen_orientation)
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 3, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.UiScreenOrientation.entries) { mode ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onOrientationChanged(mode) }),
                    headlineContent = { Text(stringResource(mode.titleRes())) },
                    supportingContent = { Text(stringResource(mode.descRes())) },
                    trailingContent = {
                        if (current == mode) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = current == mode,
                )
            }
        }
    }
}

private fun Configs.UiScreenOrientation.titleRes(): Int = when (this) {
    Configs.UiScreenOrientation.AUTO -> R.string.ui_screen_orientation_auto
    Configs.UiScreenOrientation.LANDSCAPE -> R.string.ui_screen_orientation_landscape
    Configs.UiScreenOrientation.PORTRAIT -> R.string.ui_screen_orientation_portrait
}

private fun Configs.UiScreenOrientation.descRes(): Int = when (this) {
    Configs.UiScreenOrientation.AUTO -> R.string.ui_screen_orientation_auto_desc
    Configs.UiScreenOrientation.LANDSCAPE -> R.string.ui_screen_orientation_landscape_desc
    Configs.UiScreenOrientation.PORTRAIT -> R.string.ui_screen_orientation_portrait_desc
}
