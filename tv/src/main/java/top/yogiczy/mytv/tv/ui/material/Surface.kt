package top.yogiczy.mytv.tv.ui.material

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.scale
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import android.view.SoundEffectConstants
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import kotlinx.coroutines.launch

@Composable
fun Surface(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tonalElevation: Dp = 0.dp,
    shape: Shape = MaterialTheme.shapes.medium,
    focusedShape: Shape = shape,
    pressedShape: Shape = shape,
    color: Color = MaterialTheme.colorScheme.surface,
    focusedColor: Color = color,
    pressedColor: Color = color,
    contentColor: Color = contentColorFor(color),
    focusedContentColor: Color = contentColorFor(focusedColor),
    pressedContentColor: Color = contentColorFor(pressedColor),
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = border,
    pressedBorder: BorderStroke? = border,
    shadowElevation: Dp = 0.dp,
    focusedShadowElevation: Dp = shadowElevation,
    pressedShadowElevation: Dp = shadowElevation,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit
){
    val applyedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val isFocused by applyedInteractionSource.collectIsFocusedAsState()
    val isPressed by applyedInteractionSource.collectIsPressedAsState()
    val buttonState by remember(isFocused, isPressed) {
        mutableStateOf(
            when {
                isPressed -> 2
                isFocused -> 1
                else -> 0
            }
        )
    }

    val lowPerf = DevicePerformance.isLowPerformance
    val transition: Transition<Int> = updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
    val animatedColor by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
    } else transition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
        when(it) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
    }
    val animatedContentColor by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
    } else transition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
        when(it) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
    }
    val animatedShadowElevation by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
    } else transition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
        when(it) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
    }
    val targetShape = when (buttonState) {
        2 -> pressedShape
        1 -> focusedShape
        else -> shape
    }
    val targetBorder = when (buttonState) {
        2 -> pressedBorder
        1 -> focusedBorder
        else -> border
    }

    val view = LocalView.current
    val scope = rememberCoroutineScope()

    M3Surface(
        modifier = modifier.focusable(interactionSource = applyedInteractionSource),
        enabled = enabled,
        onClick = {
            scope.launch {
                view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                view.playSoundEffect(SoundEffectConstants.CLICK)
            }
            onClick()
        },
        shape = targetShape,
        color = animatedColor,
        contentColor = animatedContentColor,
        tonalElevation = tonalElevation,
        shadowElevation = animatedShadowElevation,
        border = targetBorder,
        interactionSource = applyedInteractionSource,
    ){
        Box(content = content)
    }
}

@Composable
fun Surface(
    modifier: Modifier = Modifier,
    isFocusable: Boolean = false,
    tonalElevation: Dp = 0.dp,
    shape: Shape = if (isFocusable) MaterialTheme.shapes.medium else RectangleShape,
    focusedShape: Shape = shape,
    pressedShape: Shape = shape,
    color: Color = MaterialTheme.colorScheme.surface,
    focusedColor: Color = color,
    pressedColor: Color = color,
    contentColor: Color = contentColorFor(color),
    focusedContentColor: Color = contentColorFor(focusedColor),
    pressedContentColor: Color = contentColorFor(pressedColor),
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = border,
    pressedBorder: BorderStroke? = border,
    shadowElevation: Dp = 0.dp,
    focusedShadowElevation: Dp = shadowElevation,
    pressedShadowElevation: Dp = shadowElevation,
    focusedScale: Float = 1f,
    pressedScale: Float = 1f,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit
){
    val applyedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val isFocused by applyedInteractionSource.collectIsFocusedAsState()
    val isPressed by applyedInteractionSource.collectIsPressedAsState()
    val buttonState by remember(isFocused, isPressed) {
        mutableStateOf (
            when {
                isPressed -> 2
                isFocused && isFocusable -> 1
                else -> 0
            }
        )
    }
    
    val lowPerf = DevicePerformance.isLowPerformance
    val transition: Transition<Int> = updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
    val animatedColor by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
    } else transition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
        when(it) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
    }
    val animatedContentColor by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
    } else transition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
        when(it) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
    }
    val animatedShadowElevation by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
    } else transition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
        when(it) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
    }
    val targetShape = when(buttonState) {
        2 -> pressedShape
        1 -> focusedShape
        else -> shape
    }
    val targetBorder = when(buttonState) {
        2 -> pressedBorder
        1 -> focusedBorder
        else -> border
    }
    val animatedScale by if (lowPerf) derivedStateOf {
        when(buttonState) { 2 -> pressedScale; 1 -> focusedScale; else -> 1f }
    } else transition.animateFloat(transitionSpec = { tween(200) }, label = "scale") {
        when(it) { 2 -> pressedScale; 1 -> focusedScale; else -> 1f }
    }
    M3Surface(
        modifier = modifier.scale(animatedScale).ifElse(isFocusable, Modifier.focusable(interactionSource = applyedInteractionSource)),
        shape = targetShape,
        color = animatedColor,
        contentColor = animatedContentColor,
        tonalElevation = tonalElevation,
        shadowElevation = animatedShadowElevation,
        border = targetBorder,
    ){
        Box(content = content)
    }
}

@Composable
fun Surface(
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onLongSelect: () -> Unit = {},
    isFocusable: Boolean = true,
    tonalElevation: Dp = 0.dp,
    shape: Shape = if (isFocusable) MaterialTheme.shapes.medium else RectangleShape,
    focusedShape: Shape = shape,
    pressedShape: Shape = shape,
    color: Color = MaterialTheme.colorScheme.surface,
    focusedColor: Color = color,
    pressedColor: Color = color,
    contentColor: Color = contentColorFor(color),
    focusedContentColor: Color = contentColorFor(focusedColor),
    pressedContentColor: Color = contentColorFor(pressedColor),
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = border,
    pressedBorder: BorderStroke? = border,
    shadowElevation: Dp = 0.dp,
    focusedShadowElevation: Dp = shadowElevation,
    pressedShadowElevation: Dp = shadowElevation,
    focusedScale: Float = 1f,
    pressedScale: Float = 1f,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit
){
    val applyInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    Surface(
        modifier = modifier.handleKeyEvents(
            onSelect = onSelect,
            onLongSelect = onLongSelect,
            clickableNoIndication = false,
            interactionSource = applyInteractionSource,
        ),
        isFocusable = isFocusable,
        tonalElevation = tonalElevation,
        shape = shape,
        focusedShape = focusedShape,
        pressedShape = pressedShape,
        color = color,
        focusedColor = focusedColor,
        pressedColor = pressedColor,
        contentColor = contentColor,
        focusedContentColor = focusedContentColor,
        pressedContentColor = pressedContentColor,
        border = border,
        focusedBorder = focusedBorder,
        pressedBorder = pressedBorder,
        shadowElevation = shadowElevation,
        focusedShadowElevation = focusedShadowElevation,
        pressedShadowElevation = pressedShadowElevation,
        focusedScale = focusedScale,
        pressedScale = pressedScale,
        interactionSource = applyInteractionSource,
    ) {
        content()
    }
}