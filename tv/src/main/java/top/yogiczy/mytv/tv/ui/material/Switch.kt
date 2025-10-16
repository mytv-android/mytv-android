package top.yogiczy.mytv.tv.ui.material

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import top.yogiczy.mytv.core.designsystem.Icon.Filled
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors().copy(
        checkedThumbColor = MaterialTheme.colorScheme.primaryContainer,
        checkedTrackColor = MaterialTheme.colorScheme.onTertiaryContainer,
        checkedBorderColor = MaterialTheme.colorScheme.tertiaryContainer,
        checkedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        uncheckedThumbColor = MaterialTheme.colorScheme.secondaryContainer,
        uncheckedTrackColor = MaterialTheme.colorScheme.onSurface,
        uncheckedBorderColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        uncheckedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ),
    interactionSource: MutableInteractionSource? = null
) {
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
        colors = colors,
        interactionSource = interactionSource
    )
}