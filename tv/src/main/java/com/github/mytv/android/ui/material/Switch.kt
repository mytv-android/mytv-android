package com.github.mytv.android.ui.material

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors? = null,
    interactionSource: MutableInteractionSource? = null
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val effectiveColors = colors ?: SwitchDefaults.colors().copy(
        checkedThumbColor = dynamicCinema.focus.content,
        checkedTrackColor = dynamicCinema.focus.container,
        checkedBorderColor = dynamicCinema.focus.border,
        checkedIconColor = dynamicCinema.focus.content,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
        uncheckedTrackColor = dynamicCinema.surfaces.content,
        uncheckedBorderColor = MaterialTheme.colorScheme.outline,
        uncheckedIconColor = MaterialTheme.colorScheme.onSurface,
    )
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        thumbContent = {
            if(thumbContent != null) { thumbContent }
            else if (checked) {
                Icon(
                    imageVector = Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            } else {
                Icon(
                    imageVector = Filled.Close,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            }
        },
        enabled = enabled,
        colors = effectiveColors,
        interactionSource = interactionSource
    )
}