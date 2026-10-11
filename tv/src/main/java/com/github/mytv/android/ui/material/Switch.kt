package com.github.mytv.android.ui.material

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/**
 * 开 = primary 轨道，关 = 描边轨道（M3 默认配色，不借焦点色）；默认不带图标。
 * 放在聚焦行里（行把内容色换成了焦点内容色）时改用焦点配色，反色焦点行上也分得清：
 * 开 = 焦点强调色轨道 + 焦点底色手柄，关 = 焦点内容色描边与手柄。调用方传了 [colors] 时一律以调用方为准。
 */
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
    val focus = LocalDynamicCinemaTokens.current.focus
    val inFocusedRow = LocalContentColor.current == focus.content
    val effectiveColors = colors ?: if (inFocusedRow) {
        SwitchDefaults.colors(
            checkedThumbColor = focus.container,
            checkedTrackColor = focus.accent,
            checkedIconColor = focus.accent,
            uncheckedThumbColor = focus.content.copy(alpha = 0.74f),
            uncheckedTrackColor = Color.Transparent,
            uncheckedBorderColor = focus.content.copy(alpha = 0.74f),
            uncheckedIconColor = focus.container,
        )
    } else {
        SwitchDefaults.colors()
    }

    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        thumbContent = thumbContent,
        enabled = enabled,
        colors = effectiveColors,
        interactionSource = interactionSource
    )
}
