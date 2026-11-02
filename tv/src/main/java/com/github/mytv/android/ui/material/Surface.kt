package com.github.mytv.android.ui.material

import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.updateTransition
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import android.view.SoundEffectConstants
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.handleKeyEvents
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
    val colorSpec = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val dpSpec = MaterialTheme.motionScheme.fastEffectsSpec<Dp>()

    val applyedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val isFocused by applyedInteractionSource.collectIsFocusedAsState()
    val isPressed by applyedInteractionSource.collectIsPressedAsState()
    val buttonState = when {
        isPressed -> 2
        isFocused -> 1
        else -> 0
    }

    val lowPerf = DevicePerformance.isLowPerformance
    val transition = if (lowPerf) null else updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
    val animatedColor = if (transition == null) {
        when(buttonState) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
    } else {
        transition.animateColor(transitionSpec = { colorSpec }, label = "bgColor") {
            when(it) { 2 -> pressedColor; 1 -> focusedColor; else -> color }
        }.value
    }
    val animatedContentColor = if (transition == null) {
        when(buttonState) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
    } else {
        transition.animateColor(transitionSpec = { colorSpec }, label = "fgColor") {
            when(it) { 2 -> pressedContentColor; 1 -> focusedContentColor; else -> contentColor }
        }.value
    }
    val animatedShadowElevation = if (transition == null) {
        when(buttonState) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
    } else {
        transition.animateDp(transitionSpec = { dpSpec }, label = "shadow") {
            when(it) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
        }.value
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
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colorSpec = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val dpSpec = MaterialTheme.motionScheme.fastEffectsSpec<Dp>()
    val scaleSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

    val effectiveFocusedColor = if (focusedColor == color) dynamicCinema.focus.container else focusedColor
    val effectiveFocusedContentColor = if (focusedContentColor == contentColorFor(focusedColor)) dynamicCinema.focus.content else focusedContentColor
    // 方案 A 的 borderStroke 为 null：聚焦只换颜色，不画描边
    val effectiveFocusedBorder = focusedBorder ?: dynamicCinema.focus.borderStroke
    val effectivePressedScale = if (pressedScale == 1f) dynamicCinema.focus.pressedScale else pressedScale

    val interactive = isFocusable || interactionSource != null
    val applyedInteractionSource = interactionSource ?: if (isFocusable) remember { MutableInteractionSource() } else null
    val isFocused = applyedInteractionSource?.collectIsFocusedAsState()?.value == true
    val isPressed = applyedInteractionSource?.collectIsPressedAsState()?.value == true
    val buttonState = when {
        isPressed -> 2
        isFocused && isFocusable -> 1
        else -> 0
    }

    val lowPerf = DevicePerformance.isLowPerformance
    val transition = if (lowPerf || !interactive) null
        else updateTransition(targetState = buttonState, label = "SurfaceFocusTransition")
    val targetColor = when(buttonState) { 2 -> pressedColor; 1 -> effectiveFocusedColor; else -> color }
    val targetContentColor = when(buttonState) { 2 -> pressedContentColor; 1 -> effectiveFocusedContentColor; else -> contentColor }
    val targetShadowElevation = when(buttonState) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
    val animatedColor = when {
        lowPerf -> targetColor
        transition == null -> animateColorAsState(targetColor, colorSpec, label = "bgColor").value
        else -> transition.animateColor(transitionSpec = { colorSpec }, label = "bgColor") {
            when(it) { 2 -> pressedColor; 1 -> effectiveFocusedColor; else -> color }
        }.value
    }
    val animatedContentColor = when {
        lowPerf -> targetContentColor
        transition == null -> animateColorAsState(targetContentColor, colorSpec, label = "fgColor").value
        else -> transition.animateColor(transitionSpec = { colorSpec }, label = "fgColor") {
            when(it) { 2 -> pressedContentColor; 1 -> effectiveFocusedContentColor; else -> contentColor }
        }.value
    }
    val animatedShadowElevation = when {
        lowPerf -> targetShadowElevation
        transition == null -> animateDpAsState(targetShadowElevation, dpSpec, label = "shadow").value
        else -> transition.animateDp(transitionSpec = { dpSpec }, label = "shadow") {
            when(it) { 2 -> pressedShadowElevation; 1 -> focusedShadowElevation; else -> shadowElevation }
        }.value
    }
    val targetShape = when(buttonState) {
        2 -> pressedShape
        1 -> focusedShape
        else -> shape
    }
    val targetBorder = when(buttonState) {
        2 -> pressedBorder
        1 -> effectiveFocusedBorder
        else -> border
    }
    val animatedScale = if (transition != null && dynamicCinema.motion.enableScale) {
        transition.animateFloat(transitionSpec = { scaleSpec }, label = "scale") {
            // 聚焦缩放只给卡片与磁贴：调用方显式传 focusedScale = focus.scale，默认 1f 不放大
            when(it) { 2 -> effectivePressedScale; 1 -> focusedScale; else -> 1f }
        }
    } else null
    M3Surface(
        // 缩放值在绘制阶段读取；无交互容器不需要交互订阅或额外缩放层。
        // focusable 必须放在缩放 graphicsLayer 之前（外层）：聚焦时系统用 focusable 的外框做 bringIntoView，
        // 放在缩放层内会把放大后的外框（多出几 px）算进去，导致换方向后第一次横向切换网格多滚一下
        modifier = modifier.ifElse(isFocusable, Modifier.focusable(interactionSource = applyedInteractionSource))
            .then(if (interactive) Modifier.graphicsLayer {
                scaleX = animatedScale?.value ?: 1f
                scaleY = animatedScale?.value ?: 1f
            } else Modifier),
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
    onLongSelect: () -> Unit = onSelect,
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
