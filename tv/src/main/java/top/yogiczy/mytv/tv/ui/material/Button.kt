package top.yogiczy.mytv.tv.ui.material

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.Button
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.utils.ifElse

@Composable
fun Button(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit = {},
    containerColor: Color = ButtonDefaults.buttonColors().containerColor,
    contentColor: Color = contentColorFor(containerColor),
    focusedContainerColor: Color = MaterialTheme.colorScheme.secondary,
    focusedContentColor: Color = contentColorFor(focusedContainerColor),
    shape: Shape = ButtonDefaults.shape,
    focusedShape: Shape = shape,
    disabledContainerColor: Color = ButtonDefaults.buttonColors().disabledContainerColor,
    disabledContentColor: Color = contentColorFor(disabledContainerColor),
    disabledShape: Shape = shape,
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSourceFocused = remember { MutableInteractionSource() }
    val isFocused = interactionSourceFocused.collectIsFocusedAsState().value
    val colors = ButtonDefaults.buttonColors(
        containerColor = if (isFocused) focusedContainerColor else containerColor,
        contentColor = if(isFocused) focusedContentColor else contentColor,
        disabledContainerColor = disabledContainerColor,
        disabledContentColor = disabledContentColor,
    )
    Button(
        modifier = modifier.ifElse(enabled, Modifier.focusable(interactionSource = interactionSourceFocused), Modifier),
        enabled = enabled,
        onClick = onClick,
        colors = colors,
        shape = if(!enabled) disabledShape else if (isFocused) focusedShape else shape,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
@ExperimentalMaterial3ExpressiveApi
fun Button(
    pressedShape: Shape,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = ButtonDefaults.buttonColors().containerColor,
    contentColor: Color = contentColorFor(containerColor),
    focusedContainerColor: Color = MaterialTheme.colorScheme.secondary,
    focusedContentColor: Color = contentColorFor(focusedContainerColor),
    shape: Shape = ButtonDefaults.shape,
    focusedShape: Shape = shape,
    disabledShape: Shape = shape,
    disabledContainerColor: Color = ButtonDefaults.buttonColors().disabledContainerColor,
    disabledContentColor: Color = contentColorFor(disabledContainerColor),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSourceFocused = remember { MutableInteractionSource() }
    val isFocused = interactionSourceFocused.collectIsFocusedAsState().value
    val colors = ButtonDefaults.buttonColors(
        containerColor = if (isFocused) focusedContainerColor else containerColor,
        contentColor = if(isFocused) focusedContentColor else contentColor,
        disabledContainerColor = disabledContainerColor,
        disabledContentColor = disabledContentColor,
    )
    val shapes = ButtonShapes(
        shape = if(!enabled) disabledShape else if (isFocused) focusedShape else shape,
        pressedShape = pressedShape,
    )
    Button(
        modifier = modifier.ifElse(enabled, Modifier.focusable(interactionSource = interactionSourceFocused), Modifier),
        enabled = enabled,
        onClick = onClick,
        colors = colors,
        shapes = shapes,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}