package com.github.mytv.android.ui.material

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.designsystem.Icon.asImageVector
@Composable
fun SnackbarUI(
    modifier: Modifier = Modifier,
    state: SnackbarUIState = rememberSnackbarUIState(),
) {
    val currentData by rememberUpdatedState(state.currentData)
    val visible by rememberUpdatedState(state.visible)

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        val contentModifier = if (currentData.isCompact) {
            modifier.align(Alignment.Center)
        } else {
            modifier
                .align(Alignment.TopCenter)
                .padding(top = 48.dp)
        }
        Visibility(
            { visible },
            modifier = contentModifier,
        ) {
            SnackbarContent(
                text = currentData.text,
                showLeadingIcon = currentData.showLeadingIcon,
                leadingIcon = currentData.leadingIcon,
                leadingLoading = currentData.leadingLoading,
                showTrailingIcon = currentData.showTrailingIcon,
                trailingIcon = currentData.trailingIcon,
                trailingLoading = currentData.trailingLoading,
                type = currentData.type,
                isCompact = currentData.isCompact,
            )
        }
    }
}

@Composable
fun SnackbarUI(
    modifier: Modifier = Modifier,
    visibleProvider: () -> Boolean,
    positionProvider: () -> Alignment = { Alignment.TopCenter },
    textProvider: () -> String = { "" },
    showLeadingIconProvider: () -> Boolean = { false },
    leadingIconProvider: () -> Int = { Outlined.InfoRes },
    leadingLoadingProvider: () -> Boolean = { false },
    showTrailingIconProvider: () -> Boolean = { false },
    trailingIconProvider: () -> Int = { Outlined.InfoRes },
    trailingLoadingProvider: () -> Boolean = { false },
    typeProvider: () -> SnackbarType = { SnackbarType.DEFAULT },
) {
    val visible by rememberUpdatedState(visibleProvider())
    val position by rememberUpdatedState(positionProvider())

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        Visibility(
            { visible },
            modifier = modifier
                .align(position)
                .padding(horizontal = 48.dp, vertical = 48.dp),
        ) {
            SnackbarContent(
                text = textProvider(),
                showLeadingIcon = showLeadingIconProvider(),
                leadingIcon = leadingIconProvider(),
                leadingLoading = leadingLoadingProvider(),
                showTrailingIcon = showTrailingIconProvider(),
                trailingIcon = trailingIconProvider(),
                trailingLoading = trailingLoadingProvider(),
                type = typeProvider(),
            )
        }
    }
}

@Composable
private fun SnackbarContent(
    modifier: Modifier = Modifier,
    text: String,
    showLeadingIcon: Boolean = true,
    leadingIcon: Int = Outlined.InfoRes,
    leadingLoading: Boolean = false,
    showTrailingIcon: Boolean = false,
    trailingIcon: Int = Outlined.InfoRes,
    trailingLoading: Boolean = false,
    type: SnackbarType = SnackbarType.DEFAULT,
    isCompact: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val color = when (type) {
        SnackbarType.DEFAULT -> SnackbarColorData(
            containerColors = dynamicCinema.surfaces.overlay,
            contentColor = dynamicCinema.surfaces.overlayContent,
            iconContainerColors = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SnackbarType.PRIMARY -> SnackbarColorData(
            containerColors = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            iconContainerColors = MaterialTheme.colorScheme.onPrimary,
        )

        SnackbarType.SECONDARY -> SnackbarColorData(
            containerColors = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            iconContainerColors = MaterialTheme.colorScheme.onSecondary,
        )

        SnackbarType.TERTIARY -> SnackbarColorData(
            containerColors = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            iconContainerColors = MaterialTheme.colorScheme.onTertiary,
        )

        SnackbarType.ERROR -> SnackbarColorData(
            containerColors = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            iconContainerColors = MaterialTheme.colorScheme.onError,
        )
    }
    val leadingIcons = leadingIcon.asImageVector()
    val trailingIcons = trailingIcon.asImageVector()

    if (isCompact) {
        Box(
            modifier = modifier
                .size(112.dp)
                .background(
                    color.containerColors.copy(alpha = 0.78f),
                    dynamicCinema.shapes.utility,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showLeadingIcon) {
                    if (leadingLoading) {
                        ProgressIndicator(
                            modifier = Modifier.size(40.dp),
                            color = color.contentColor,
                        )
                    } else {
                        Icon(
                            imageVector = leadingIcons,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = color.contentColor,
                        )
                    }
                }
                Text(
                    text = text,
                    color = color.contentColor,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .sizeIn(maxWidth = 556.dp)
                .background(color.containerColors, dynamicCinema.shapes.utility)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SnackbarContentIcon(
                    showIcon = showLeadingIcon,
                    icon = leadingIcons,
                    iconColor = color.contentColor,
                    iconContainerColors = color.iconContainerColors,
                    loading = leadingLoading,
                )

                Text(text, color = color.contentColor)

                SnackbarContentIcon(
                    showIcon = showTrailingIcon,
                    icon = trailingIcons,
                    iconColor = color.contentColor,
                    iconContainerColors = color.iconContainerColors,
                    loading = trailingLoading,
                )
            }
        }
    }
}

@Composable
private fun SnackbarContentIcon(
    modifier: Modifier = Modifier,
    showIcon: Boolean,
    icon: ImageVector,
    iconColor: Color,
    iconContainerColors: Color,
    loading: Boolean = false,
) {
    if (showIcon) {
        if (loading) {
            ProgressIndicator(
                modifier = modifier.size(24.dp),
                color = iconColor,
            )
        } else {
            Box(
            modifier = modifier
                .background(iconContainerColors, CircleShape)
                .padding(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = iconColor,
                )
            }
        }
    }
}

@Preview
@Composable
private fun SnackbarContentPreview() {
    MyTvTheme {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = false,
                showTrailingIcon = false,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                showTrailingIcon = false,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                leadingLoading = true,
                showTrailingIcon = false,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = false,
                showTrailingIcon = true,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                showTrailingIcon = true,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                showTrailingIcon = false,
                type = SnackbarType.PRIMARY,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                showTrailingIcon = false,
                type = SnackbarType.SECONDARY,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                showTrailingIcon = false,
                type = SnackbarType.TERTIARY,
            )

            SnackbarContent(
                text = "Single-line snackbar label",
                showLeadingIcon = true,
                showTrailingIcon = false,
                type = SnackbarType.ERROR,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SnackbarContentLongPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Box(modifier = Modifier.fillMaxSize()) {
                SnackbarContent(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp),
                    text = "Single-line snackbar label".repeat(4),
                    showLeadingIcon = true,
                    showTrailingIcon = false,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SnackbarUIPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Column(
                modifier = Modifier.padding(40.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        Snackbar.show("显示新snackbar")
                    }),
                ) {
                    Text("显示新snackbar")
                }

                Button(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        Snackbar.show(
                            "显示snackbar(id=test)",
                            id = "test",
                        )
                    }),
                ) {
                    Text("显示snackbar(id=test)")
                }

                Button(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        Snackbar.show(
                            "改变snackbar(id=test)",
                            showLeadingIcon = false,
                            leadingLoading = true,
                            showTrailingIcon = true,
                            trailingLoading = true,
                            type = SnackbarType.PRIMARY,
                            id = "test",
                        )
                    }),
                ) {
                    Text("改变snackbar(id=test)")
                }
            }
        }

        SnackbarUI()
    }
}
