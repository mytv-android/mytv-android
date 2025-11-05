package top.yogiczy.mytv.tv.ui.screensold.quickop.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.material.GroupedButton
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickOpBtn(
    modifier: Modifier = Modifier,
    title: String,
    pos: Int,
    imageVector: ImageVector? = null,
    onSelect: () -> Unit = {},
    onLongSelect: () -> Unit = {},
) {
//     val interactionSource = remember { MutableInteractionSource() }
//     val isFocused = interactionSource.collectIsFocusedAsState().value
//     ToggleButton(
//         checked = isFocused,
//         onCheckedChange = { onSelect() },
//         modifier = modifier
//             .focusable(interactionSource = interactionSource)
//             .handleKeyEvents(onSelect = onSelect, onLongSelect = onLongSelect, clickableNoIndication = false)
//             .semantics { role = Role.Button },
//         shapes = ToggleButtonShapes(
//             shape = when(pos) {
//                 0 -> ButtonGroupDefaults.connectedLeadingButtonShape
//                 1 -> ShapeDefaults.Small
//                 else -> ButtonGroupDefaults.connectedTrailingButtonShape
//             },
//             checkedShape = ButtonGroupDefaults.connectedButtonCheckedShape,
//             pressedShape = when(pos) {
//                 0 -> ButtonGroupDefaults.connectedLeadingButtonPressShape
//                 1 -> ButtonGroupDefaults.connectedMiddleButtonPressShape
//                 else -> ButtonGroupDefaults.connectedTrailingButtonPressShape
//             },
//         ),
//         colors = ToggleButtonDefaults.toggleButtonColors().copy(
//             containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(0.8f),
//             contentColor = MaterialTheme.colorScheme.onSurface,
//             checkedContainerColor = MaterialTheme.colorScheme.primary.copy(0.8f),
//             checkedContentColor = MaterialTheme.colorScheme.onPrimary,
//         ),
//     ) {
//         imageVector?.let {
//             Icon(it, null, Modifier.size(20.dp))
//         }
//         Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
//         Text(text = title, modifier = Modifier.animateContentSize())
//     }
    GroupedButton(
        index = pos,
        modifier = modifier,
        onSelect = onSelect,
        onLongSelect = onLongSelect,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = MaterialTheme.colorScheme.primary,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        pressedContainerColor = MaterialTheme.colorScheme.primary,
        pressedContentColor = MaterialTheme.colorScheme.onPrimary,
        focusedScale = 1.05f,
        pressedScale = 1.10f,
    ) {
        imageVector?.let {
            Icon(it, null, Modifier.size(20.dp))
        }
        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
        Text(text = title, modifier = Modifier.animateContentSize())
    }
}
