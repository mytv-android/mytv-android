package com.github.mytv.android.ui.material

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.Button
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.core.view.HapticFeedbackConstantsCompat
import android.view.SoundEffectConstants
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.handleKeyEvents
import kotlinx.coroutines.launch

@Composable
fun Button(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit = {},
    containerColor: Color = LocalDynamicCinemaTokens.current.pageCard,
    contentColor: Color = contentColorFor(containerColor),
    focusedContainerColor: Color = LocalDynamicCinemaTokens.current.focus.container,
    focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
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
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSourceFocused = interactionSource ?: remember { MutableInteractionSource() }
    val isFocused = interactionSourceFocused.collectIsFocusedAsState().value
    val colors = ButtonDefaults.buttonColors(
        containerColor = if (isFocused) focusedContainerColor else containerColor,
        contentColor = if(isFocused) focusedContentColor else contentColor,
        disabledContainerColor = disabledContainerColor,
        disabledContentColor = disabledContentColor,
    )
    val effectiveBorder = border ?: if (isFocused) dynamicCinema.focus.borderStroke else null
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    Button(
        modifier = modifier.ifElse(enabled, Modifier.focusable(interactionSource = interactionSourceFocused), Modifier),
        enabled = enabled,
        onClick = {
            scope.launch {
                view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                view.playSoundEffect(SoundEffectConstants.CLICK)
            }
            onClick()
        },
        colors = colors,
        shape = if(!enabled) disabledShape else if (isFocused) focusedShape else shape,
        elevation = elevation,
        border = effectiveBorder,
        contentPadding = contentPadding,
        interactionSource = interactionSourceFocused,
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
    containerColor: Color = LocalDynamicCinemaTokens.current.pageCard,
    contentColor: Color = contentColorFor(containerColor),
    focusedContainerColor: Color = LocalDynamicCinemaTokens.current.focus.container,
    focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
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
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSourceFocused = interactionSource ?: remember { MutableInteractionSource() }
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
    val effectiveBorder = border ?: if (isFocused) dynamicCinema.focus.borderStroke else null
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    Button(
        modifier = modifier.ifElse(enabled, Modifier.focusable(interactionSource = interactionSourceFocused), Modifier),
        enabled = enabled,
        onClick = {
            scope.launch {
                view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                view.playSoundEffect(SoundEffectConstants.CLICK)
            }
            onClick()
        },
        colors = colors,
        shapes = shapes,
        elevation = elevation,
        border = effectiveBorder,
        contentPadding = contentPadding,
        interactionSource = interactionSourceFocused,
        content = content
    )
}

@Composable
@ExperimentalMaterial3ExpressiveApi
fun GroupedButton(
    index: Int,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onLongSelect: () -> Unit = {},
    containerColor: Color = LocalDynamicCinemaTokens.current.pageCard,
    contentColor: Color = contentColorFor(containerColor),
    focusedContainerColor: Color = LocalDynamicCinemaTokens.current.focus.container,
    focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
    pressedContainerColor: Color = containerColor,
    pressedContentColor: Color = contentColorFor(pressedContainerColor),
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = border ?: LocalDynamicCinemaTokens.current.focus.borderStroke,
    focusedScale: Float = 1f,
    pressedScale: Float = 1f,
    contentPadding: PaddingValues = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
){
    val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
    // 连接按钮组：首 / 中 / 尾按位置取形状，聚焦取选中形状（全圆），按下收内角；低性能统一小圆角、不随状态变
    val lowPerf = DevicePerformance.isLowPerformance
    val buttonShape = when {
        lowPerf -> LocalDynamicCinemaTokens.current.shapes.item
        index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShape
        index == 1 -> ShapeDefaults.Small
        else -> ButtonGroupDefaults.connectedTrailingButtonShape
    }
    val focusedShape = if (lowPerf) buttonShape else ButtonGroupDefaults.connectedButtonCheckedShape
    val pressedShape = when {
        lowPerf -> buttonShape
        index == 0 -> ButtonGroupDefaults.connectedLeadingButtonPressShape
        index == 1 -> ButtonGroupDefaults.connectedMiddleButtonPressShape
        else -> ButtonGroupDefaults.connectedTrailingButtonPressShape
    }

    CompositionLocalProvider(
        // LocalContentColor provides contentColor,
        LocalTextStyle provides MaterialTheme.typography.labelLargeEmphasized
    ) {
        Surface(
            modifier = modifier,
            onSelect = onSelect,
            onLongSelect = onLongSelect,
            shape = buttonShape,
            focusedShape = focusedShape,
            pressedShape = pressedShape,
            color = containerColor,
            focusedColor = focusedContainerColor,
            pressedColor = pressedContainerColor,
            contentColor = contentColor,
            focusedContentColor = focusedContentColor,
            pressedContentColor = pressedContentColor,
            shadowElevation = ElevationTokens.Level0,
            focusedShadowElevation = ElevationTokens.Level0,
            pressedShadowElevation = ElevationTokens.Level0,
            border = border,
            focusedBorder = focusedBorder,
            focusedScale = focusedScale,
            pressedScale = pressedScale,
            interactionSource = interactionSource,
        ) {
            Row(
                Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

object ElevationTokens {
    val Level0 = 0.0.dp
    val Level1 = 1.0.dp
    val Level2 = 3.0.dp
    val Level3 = 6.0.dp
    val Level4 = 8.0.dp
    val Level5 = 12.0.dp
}