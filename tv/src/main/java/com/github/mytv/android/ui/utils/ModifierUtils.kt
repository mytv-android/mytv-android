package com.github.mytv.android.ui.utils

import android.os.Build
import android.view.KeyEvent
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.navigation.NavHostController
import android.view.View
import android.view.SoundEffectConstants
import com.github.mytv.android.ui.theme.LAYOUT_GRID_SPACING
import com.github.mytv.android.ui.theme.LAYOUT_GRID_WIDTH
import kotlin.math.absoluteValue
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

fun Modifier.ifElse(
    condition: () -> Boolean, ifTrueModifier: Modifier, ifFalseModifier: Modifier = Modifier
): Modifier = then(if (condition()) ifTrueModifier else ifFalseModifier)

fun Modifier.ifElse(
    condition: Boolean, ifTrueModifier: Modifier, ifFalseModifier: Modifier = Modifier
): Modifier = ifElse({ condition }, ifTrueModifier, ifFalseModifier)

fun Modifier.focusOnLaunched(key: Any = Unit): Modifier = composed {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(key) {
        focusRequester.tryRequestFocus()
    }
    focusRequester(focusRequester)
}

fun Modifier.focusOnLaunchedSaveable(key: Any = Unit): Modifier = composed {
    val focusRequester = remember { FocusRequester() }
    var hasFocused by rememberSaveable(key) { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!hasFocused) {
            focusRequester.tryRequestFocus()
            hasFocused = true
        }
    }
    focusRequester(focusRequester)
}

private val toDirection = mapOf(
    KeyEvent.KEYCODE_DPAD_LEFT to View.FOCUS_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT to View.FOCUS_RIGHT,
    KeyEvent.KEYCODE_DPAD_UP to View.FOCUS_UP,
    KeyEvent.KEYCODE_CHANNEL_UP to View.FOCUS_UP,
    KeyEvent.KEYCODE_DPAD_DOWN to View.FOCUS_DOWN,
    KeyEvent.KEYCODE_CHANNEL_DOWN to View.FOCUS_DOWN,
    KeyEvent.KEYCODE_W to View.FOCUS_UP,
    KeyEvent.KEYCODE_S to View.FOCUS_DOWN,
    KeyEvent.KEYCODE_A to View.FOCUS_LEFT,
    KeyEvent.KEYCODE_D to View.FOCUS_RIGHT,
    KeyEvent.KEYCODE_DPAD_LEFT to View.FOCUS_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT to View.FOCUS_RIGHT,
    KeyEvent.KEYCODE_DPAD_UP to View.FOCUS_UP,
    KeyEvent.KEYCODE_CHANNEL_UP to View.FOCUS_UP,
    KeyEvent.KEYCODE_DPAD_DOWN to View.FOCUS_DOWN,
    KeyEvent.KEYCODE_CHANNEL_DOWN to View.FOCUS_DOWN,
).apply {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT to View.FOCUS_LEFT
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT to View.FOCUS_RIGHT
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP to View.FOCUS_UP
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN to View.FOCUS_DOWN
    }
}

fun Modifier.handleKeyEvents(
    onKeyDown: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyTap: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyLongTap: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyLongPressStart: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyContinuousLongTap: Map<Int, (() -> Unit)?> = emptyMap(),
): Modifier = composed {
    val keyDownMap = remember { mutableMapOf<Int, Boolean>() }
    val keyDownLongMap = remember { mutableMapOf<Int, Boolean>() }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    onPreviewKeyEvent {
        val direction = toDirection[it.nativeKeyEvent.keyCode]
        
        when (it.nativeKeyEvent.action) {
            KeyEvent.ACTION_DOWN -> {
                if (onKeyDown[it.nativeKeyEvent.keyCode] != null) {
                    if (it.nativeKeyEvent.repeatCount == 0) {
                        onKeyDown[it.nativeKeyEvent.keyCode]?.invoke()
                    }
                    true
                } else if (it.nativeKeyEvent.repeatCount == 0) {
                    if(onKeyTap[it.nativeKeyEvent.keyCode] != null) {
                        // 仅在有对应事件时才记录按下状态
                        keyDownMap[it.nativeKeyEvent.keyCode] = true
                        true
                    }else{
                        false
                    }
                } else if (it.nativeKeyEvent.repeatCount == 1) {
                    // repeatCount == 1 是系统确认长按的第一个重复事件：先执行
                    // 长按开始回调，后续 repeatCount >= 2 再持续执行连续回调。
                    if (onKeyLongTap[it.nativeKeyEvent.keyCode] != null ||
                        onKeyLongPressStart[it.nativeKeyEvent.keyCode] != null
                    ) {
                        keyDownMap.remove(it.nativeKeyEvent.keyCode)
                        keyDownLongMap[it.nativeKeyEvent.keyCode] = true
                        scope.launch {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                            if(direction != null)
                                view.playSoundEffect(getConstantForFocusDirection(direction, true))
                            else
                                view.playSoundEffect(SoundEffectConstants.CLICK)
                        }
                        onKeyLongPressStart[it.nativeKeyEvent.keyCode]?.invoke()
                        true
                    } else {
                        // 没有长按回调时保留点按状态，让只注册点按的键在抬起时仍能触发。
                        onKeyTap[it.nativeKeyEvent.keyCode] != null
                    }
                }else if(it.nativeKeyEvent.repeatCount >= 2 &&
                    keyDownLongMap[it.nativeKeyEvent.keyCode] == true) {
                    onKeyContinuousLongTap[it.nativeKeyEvent.keyCode]?.invoke()
                    true
                }else{
                    false
                }
            }

            KeyEvent.ACTION_UP -> {
                if (onKeyDown[it.nativeKeyEvent.keyCode] != null) {
                    true // 媒体专用键已在按下时处理，避免抬起事件再次交给播放器。
                } else if (keyDownMap[it.nativeKeyEvent.keyCode] == true) {
                    keyDownMap.remove(it.nativeKeyEvent.keyCode)
                    onKeyTap[it.nativeKeyEvent.keyCode]?.invoke()

                    if (it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_MENU) {
                        scope.launch {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            if(direction != null)
                                view.playSoundEffect(getConstantForFocusDirection(direction, false))
                            else
                                view.playSoundEffect(SoundEffectConstants.CLICK)
                        }
                        return@onPreviewKeyEvent true // Consume the event to prevent losing focus
                    }
                    if (onKeyTap[it.nativeKeyEvent.keyCode] != null) {
                        scope.launch {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            if(direction != null)
                                view.playSoundEffect(getConstantForFocusDirection(direction, false))
                            else
                                view.playSoundEffect(SoundEffectConstants.CLICK)
                        }
                    }
                }else if (keyDownLongMap[it.nativeKeyEvent.keyCode] == true) {
                    keyDownLongMap.remove(it.nativeKeyEvent.keyCode)
                    onKeyLongTap[it.nativeKeyEvent.keyCode]?.invoke()
                    return@onPreviewKeyEvent true // 此抬起关联到长按事件，应该消费该事件
                }

                false
            }

            else -> false
        }
    }
}

fun Modifier.handleDragGestures(
    onSwipeUp: () -> Unit = {},
    onSwipeDown: () -> Unit = {},
    onSwipeLeft: () -> Unit = {},
    onSwipeRight: () -> Unit = {},
) = composed {
    val currentOnSwipeUp by rememberUpdatedState(onSwipeUp)
    val currentOnSwipeDown by rememberUpdatedState(onSwipeDown)
    val currentOnSwipeLeft by rememberUpdatedState(onSwipeLeft)
    val currentOnSwipeRight by rememberUpdatedState(onSwipeRight)

    // A swipe can be slow on a touchpad/remote, so displacement rather than velocity
    // determines whether the gesture is accepted.
    val distanceThreshold = 10.dp
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    pointerInput(Unit) {
        fun triggerSwipe(action: () -> Unit) {
            scope.launch {
                view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
            }
            action()
        }

        val threshold = distanceThreshold.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )

            var activePointerId = down.id
            var previousPosition = down.position
            var dragOffset = Offset.Zero
            var swipeStarted = false
            var multiPointer = false

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) {
                    multiPointer = true
                }

                val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                dragOffset += change.position - previousPosition
                previousPosition = change.position

                if (!swipeStarted &&
                    (dragOffset.x.absoluteValue > threshold || dragOffset.y.absoluteValue > threshold)
                ) {
                    swipeStarted = true
                }
                if (swipeStarted) {
                    change.consume()
                }

                if (change.changedToUpIgnoreConsumed()) {
                    val nextPointer = event.changes.firstOrNull { it.pressed }
                    if (nextPointer == null) {
                        if (swipeStarted && !multiPointer) {
                            val horizontalDistance = dragOffset.x.absoluteValue
                            val verticalDistance = dragOffset.y.absoluteValue

                            when {
                                horizontalDistance > verticalDistance -> {
                                    if (dragOffset.x > 0f) {
                                        triggerSwipe(currentOnSwipeRight)
                                    } else {
                                        triggerSwipe(currentOnSwipeLeft)
                                    }
                                }

                                verticalDistance > 0f -> {
                                    if (dragOffset.y > 0f) {
                                        triggerSwipe(currentOnSwipeDown)
                                    } else {
                                        triggerSwipe(currentOnSwipeUp)
                                    }
                                }
                            }
                        }
                        break
                    }

                    activePointerId = nextPointer.id
                    previousPosition = nextPointer.position
                }
            }
        }
    }
}

fun Modifier.clickableNoIndication(
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) = composed {
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val currentOnDoubleClick by rememberUpdatedState(onDoubleClick)
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // 手势协程在首个指针事件时启动，之后回调换新也不会重启。回调必须在点按时再读 currentOnXxx，
    // 不能启动时取值闭包住：否则一行被摸过之后，每次点按执行的都是第一次触摸时的旧回调，
    // 捕获了当时状态的开关只能切一次。回调有无决定 detectTapGestures 是否识别双击 / 长按，作为 key，变了才重启。
    val hasClick = onClick != null
    val hasLongClick = onLongClick != null
    val hasDoubleClick = onDoubleClick != null
    pointerInput(hasClick, hasLongClick, hasDoubleClick) {
        detectTapGestures(
            onDoubleTap = if (hasDoubleClick) {
                { _: Offset ->
                    currentOnDoubleClick?.invoke()
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                }
            } else null,
            onLongPress = if (hasLongClick) {
                { _: Offset ->
                    currentOnLongClick?.invoke()
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                }
            } else null,
            onTap = if (hasClick) {
                { _: Offset ->
                    currentOnClick?.invoke()
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP) 
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                }
            } else null,
        )
    }
}

private fun buildDirectionalKeyTapMap(
    onLeft: (() -> Unit)?,
    onRight: (() -> Unit)?,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    onSelect: (() -> Unit)?,
    onLongLeft: (() -> Unit)?,
    onLongRight: (() -> Unit)?,
    onLongUp: (() -> Unit)?,
    onLongDown: (() -> Unit)?,
    onLongSelect: (() -> Unit)?,
    onSettings: (() -> Unit)?,
    onNumber: ((Int) -> Unit)?,
): Map<Int, (() -> Unit)?> = buildMap {
    put(KeyEvent.KEYCODE_DPAD_LEFT, onLeft)
    put(KeyEvent.KEYCODE_DPAD_RIGHT, onRight)
    put(KeyEvent.KEYCODE_DPAD_UP, onUp)
    put(KeyEvent.KEYCODE_CHANNEL_UP, onUp)
    put(KeyEvent.KEYCODE_DPAD_DOWN, onDown)
    put(KeyEvent.KEYCODE_CHANNEL_DOWN, onDown)

    // 外接遥控器/USB 遥控器：频道+ 与 CHANNEL_UP 同走 onUp
    put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, onUp)
    put(KeyEvent.KEYCODE_PAGE_UP, onUp)
    put(KeyEvent.KEYCODE_PLUS, onUp)
    put(KeyEvent.KEYCODE_NUMPAD_ADD, onUp)
    // 外接遥控器/USB 遥控器：频道- 与 CHANNEL_DOWN 同走 onDown
    put(KeyEvent.KEYCODE_MEDIA_NEXT, onDown)
    put(KeyEvent.KEYCODE_PAGE_DOWN, onDown)
    put(KeyEvent.KEYCODE_MINUS, onDown)
    put(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, onDown)

    put(KeyEvent.KEYCODE_DPAD_CENTER, onSelect)
    put(KeyEvent.KEYCODE_ENTER, onSelect)
    put(KeyEvent.KEYCODE_NUMPAD_ENTER, onSelect)

    put(KeyEvent.KEYCODE_MENU, onSettings)
    put(KeyEvent.KEYCODE_SETTINGS, onSettings)
    put(KeyEvent.KEYCODE_HELP, onSettings)
    put(KeyEvent.KEYCODE_H, onSettings)

    put(KeyEvent.KEYCODE_L, onLongSelect)
    put(KeyEvent.KEYCODE_W, onLongUp)
    put(KeyEvent.KEYCODE_S, onLongDown)
    put(KeyEvent.KEYCODE_A, onLongLeft)
    put(KeyEvent.KEYCODE_D, onLongRight)

    put(KeyEvent.KEYCODE_0, onNumber?.let { { it(0) } })
    put(KeyEvent.KEYCODE_1, onNumber?.let { { it(1) } })
    put(KeyEvent.KEYCODE_2, onNumber?.let { { it(2) } })
    put(KeyEvent.KEYCODE_3, onNumber?.let { { it(3) } })
    put(KeyEvent.KEYCODE_4, onNumber?.let { { it(4) } })
    put(KeyEvent.KEYCODE_5, onNumber?.let { { it(5) } })
    put(KeyEvent.KEYCODE_6, onNumber?.let { { it(6) } })
    put(KeyEvent.KEYCODE_7, onNumber?.let { { it(7) } })
    put(KeyEvent.KEYCODE_8, onNumber?.let { { it(8) } })
    put(KeyEvent.KEYCODE_9, onNumber?.let { { it(9) } })
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT, onLeft)
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT, onRight)
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP, onUp)
        put(KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN, onDown)
    }
}

private fun buildDirectionalKeyLongTapMap(
    onLongLeft: (() -> Unit)?,
    onLongRight: (() -> Unit)?,
    onLongUp: (() -> Unit)?,
    onLongDown: (() -> Unit)?,
    onLongSelect: (() -> Unit)?,
): Map<Int, (() -> Unit)?> = buildMap {
    put(KeyEvent.KEYCODE_DPAD_LEFT, onLongLeft)
    put(KeyEvent.KEYCODE_DPAD_RIGHT, onLongRight)
    put(KeyEvent.KEYCODE_DPAD_UP, onLongUp)
    put(KeyEvent.KEYCODE_CHANNEL_UP, onLongUp)
    put(KeyEvent.KEYCODE_DPAD_DOWN, onLongDown)
    put(KeyEvent.KEYCODE_CHANNEL_DOWN, onLongDown)

    // 外接遥控器/USB 遥控器：长按对齐 CHANNEL_UP/DOWN 现有行为
    put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, onLongUp)
    put(KeyEvent.KEYCODE_PAGE_UP, onLongUp)
    put(KeyEvent.KEYCODE_PLUS, onLongUp)
    put(KeyEvent.KEYCODE_NUMPAD_ADD, onLongUp)
    put(KeyEvent.KEYCODE_MEDIA_NEXT, onLongDown)
    put(KeyEvent.KEYCODE_PAGE_DOWN, onLongDown)
    put(KeyEvent.KEYCODE_MINUS, onLongDown)
    put(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, onLongDown)

    put(KeyEvent.KEYCODE_ENTER, onLongSelect)
    put(KeyEvent.KEYCODE_NUMPAD_ENTER, onLongSelect)
    put(KeyEvent.KEYCODE_DPAD_CENTER, onLongSelect)
}

private fun buildDirectionalKeyContinuousLongTapMap(
    onContinuousLongLeft: (() -> Unit)?,
    onContinuousLongRight: (() -> Unit)?,
    onContinuousLongUp: (() -> Unit)?,
    onContinuousLongDown: (() -> Unit)?,
    onContinuousLongSelect: (() -> Unit)?,
): Map<Int, (() -> Unit)?> = buildMap {
    put(KeyEvent.KEYCODE_DPAD_LEFT, onContinuousLongLeft)
    put(KeyEvent.KEYCODE_DPAD_RIGHT, onContinuousLongRight)
    put(KeyEvent.KEYCODE_DPAD_UP, onContinuousLongUp)
    put(KeyEvent.KEYCODE_CHANNEL_UP, onContinuousLongUp)
    put(KeyEvent.KEYCODE_DPAD_DOWN, onContinuousLongDown)
    put(KeyEvent.KEYCODE_CHANNEL_DOWN, onContinuousLongDown)

    // 外接遥控器/USB 遥控器：连按对齐 CHANNEL_UP/DOWN 现有行为
    put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, onContinuousLongUp)
    put(KeyEvent.KEYCODE_PAGE_UP, onContinuousLongUp)
    put(KeyEvent.KEYCODE_PLUS, onContinuousLongUp)
    put(KeyEvent.KEYCODE_NUMPAD_ADD, onContinuousLongUp)
    put(KeyEvent.KEYCODE_MEDIA_NEXT, onContinuousLongDown)
    put(KeyEvent.KEYCODE_PAGE_DOWN, onContinuousLongDown)
    put(KeyEvent.KEYCODE_MINUS, onContinuousLongDown)
    put(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, onContinuousLongDown)

    put(KeyEvent.KEYCODE_ENTER, onContinuousLongSelect)
    put(KeyEvent.KEYCODE_NUMPAD_ENTER, onContinuousLongSelect)
    put(KeyEvent.KEYCODE_DPAD_CENTER, onContinuousLongSelect)
}

fun Modifier.handleKeyEvents(
    onLeft: (() -> Unit)? = null,
    onLongLeft: (() -> Unit)? = null,
    onContinuousLongLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onLongRight: (() -> Unit)? = null,
    onContinuousLongRight: (() -> Unit)? = null,
    onUp: (() -> Unit)? = null,
    onLongUp: (() -> Unit)? = null,
    onContinuousLongUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onLongDown: (() -> Unit)? = null,
    onContinuousLongDown: (() -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
    onLongSelect: (() -> Unit)? = null,
    onContinuousLongSelect: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    onNumber: ((Int) -> Unit)? = null,
    // 仅作用于真正的方向键长按，不影响 W/A/S/D 这类直接映射到 onLong* 的键。
    onLongPressStartLeft: (() -> Unit)? = null,
    onLongPressStartRight: (() -> Unit)? = null,
    onLongPressStartUp: (() -> Unit)? = null,
    onLongPressStartDown: (() -> Unit)? = null,
    onLongPressEndLeft: (() -> Unit)? = null,
    onLongPressEndRight: (() -> Unit)? = null,
    onLongPressEndUp: (() -> Unit)? = null,
    onLongPressEndDown: (() -> Unit)? = null,
    clickableNoIndication: Boolean = true,
    role: Role? = null,
    interactionSource: MutableInteractionSource? = null,
    // false 时只处理按键、不挂点击手势；竖屏播放页根节点用它，避免抢走下方面板的触摸
    enableTouch: Boolean = true,
) = composed {
    val scope = rememberCoroutineScope()
    if(interactionSource != null && !clickableNoIndication){
        val isPressed by interactionSource.collectIsPressedAsState()
        val isFocused by interactionSource.collectIsFocusedAsState()
        val view = LocalView.current
        LaunchedEffect(interactionSource) {
            launch {
                snapshotFlow { isPressed }
                    .drop(1)
                    .collect {
                        if (it) {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                        }
                    }
            }
            launch {
                snapshotFlow { isFocused }
                    .drop(1)
                    .collect {
                        if (it) {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            view.playSoundEffect(SoundEffectConstants.CLICK)
                        }
                    }
            }
        }
    }
    val onKeyTap = remember(
        onLeft, onRight, onUp, onDown, onSelect, onLongLeft, onLongRight,
        onLongUp, onLongDown, onLongSelect, onSettings, onNumber,
    ) {
        buildDirectionalKeyTapMap(
            onLeft = onLeft,
            onRight = onRight,
            onUp = onUp,
            onDown = onDown,
            onSelect = onSelect,
            onLongLeft = onLongLeft,
            onLongRight = onLongRight,
            onLongUp = onLongUp,
            onLongDown = onLongDown,
            onLongSelect = onLongSelect,
            onSettings = onSettings,
            onNumber = onNumber,
        )
    }
    val onKeyLongTap = remember(
        onLongLeft,
        onLongRight,
        onLongUp,
        onLongDown,
        onLongSelect,
        onLongPressEndLeft,
        onLongPressEndRight,
        onLongPressEndUp,
        onLongPressEndDown,
    ) {
        buildDirectionalKeyLongTapMap(
            onLongLeft = onLongPressEndLeft ?: onLongLeft,
            onLongRight = onLongPressEndRight ?: onLongRight,
            onLongUp = onLongPressEndUp ?: onLongUp,
            onLongDown = onLongPressEndDown ?: onLongDown,
            onLongSelect = onLongSelect,
        )
    }
    val onKeyLongPressStart = remember(
        onLongPressStartLeft,
        onLongPressStartRight,
        onLongPressStartUp,
        onLongPressStartDown,
    ) {
        buildDirectionalKeyLongTapMap(
            onLongLeft = onLongPressStartLeft,
            onLongRight = onLongPressStartRight,
            onLongUp = onLongPressStartUp,
            onLongDown = onLongPressStartDown,
            onLongSelect = null,
        )
    }
    val onKeyContinuousLongTap = remember(
        onContinuousLongLeft,
        onContinuousLongRight,
        onContinuousLongUp,
        onContinuousLongDown,
        onContinuousLongSelect,
    ) {
        buildDirectionalKeyContinuousLongTapMap(
            onContinuousLongLeft,
            onContinuousLongRight,
            onContinuousLongUp,
            onContinuousLongDown,
            onContinuousLongSelect,
        )
    }
    val keyModifier = Modifier.handleKeyEvents(
        onKeyTap = onKeyTap,
        onKeyLongTap = onKeyLongTap,
        onKeyLongPressStart = onKeyLongPressStart,
        onKeyContinuousLongTap = onKeyContinuousLongTap,
    )
    if (!enableTouch) {
        keyModifier
    } else {
        keyModifier.ifElse(clickableNoIndication,
            Modifier.clickableNoIndication(
                onClick = onSelect,
                onLongClick = onLongSelect,
                onDoubleClick = null,//onSettings,
            ),
            Modifier.combinedClickable(
                interactionSource = interactionSource,
                onClick = onSelect ?: {},
                role = null,
                onLongClick = onLongSelect,
                onDoubleClick = null,//onSettings,
            )
        )
    }
}

fun Modifier.handleKeyEvents(
    isFocused: () -> Boolean,
    focusRequester: FocusRequester,
    onLeft: (() -> Unit)? = null,
    onLongLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onLongRight: (() -> Unit)? = null,
    onUp: (() -> Unit)? = null,
    onLongUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onLongDown: (() -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
    onLongSelect: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    onNumber: ((Int) -> Unit)? = null,
) = handleKeyEvents(
    onLeft = onLeft?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onLongLeft = onLongLeft?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onRight = onRight?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onLongRight = onLongRight?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onUp = onUp?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onLongUp = onLongUp?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onDown = onDown?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onLongDown = onLongDown?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onSelect = onSelect?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onLongSelect = onLongSelect?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onSettings = onSettings?.let { { if (isFocused()) it() else focusRequester.tryRequestFocus() } },
    onNumber = onNumber?.let { { num -> if (isFocused()) it(num) else focusRequester.tryRequestFocus() } },
)

/**
 * 处理外接遥控器/USB 遥控器上的专用功能键。
 * - 空回调的键码不入 map，事件继续冒泡。
 * - KEYCODE_MEDIA_FAST_FORWARD/REWIND 分别走快进/快退回调。
 * - 媒体快进/快退键在首次按下时执行一次，重复和抬起事件只负责消费。
 * - 其他专用键保留抬起时触发的单次点按语义。
 */
fun Modifier.handleAppRemoteKeys(
    onFastForward: (() -> Unit)? = null,
    onRewind: (() -> Unit)? = null,
    onChannelLine: (() -> Unit)? = null,
    onAudioTracks: (() -> Unit)? = null,
    onSubtitleTracks: (() -> Unit)? = null,
    onInfo: (() -> Unit)? = null,
    onDashboardToggle: (() -> Unit)? = null,
    onProgrammeGuide: (() -> Unit)? = null,
    onGlobalEpgToggle: (() -> Unit)? = null,
): Modifier = handleKeyEvents(
    onKeyDown = buildMap<Int, (() -> Unit)?> {
        onFastForward?.let { put(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, it) }
        onRewind?.let { put(KeyEvent.KEYCODE_MEDIA_REWIND, it) }
    },
    onKeyTap = buildMap<Int, (() -> Unit)?> {
        onChannelLine?.let { put(KeyEvent.KEYCODE_PROG_RED, it) }

        onAudioTracks?.let {
            put(KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, it)
            put(KeyEvent.KEYCODE_PROG_GREEN, it)
        }
        onSubtitleTracks?.let {
            put(KeyEvent.KEYCODE_CAPTIONS, it)
            put(KeyEvent.KEYCODE_PROG_YELLOW, it)
        }
        onInfo?.let { put(KeyEvent.KEYCODE_INFO, it) }
        onDashboardToggle?.let {
            put(KeyEvent.KEYCODE_F2, it)
            put(KeyEvent.KEYCODE_PROG_BLUE, it)
        }
        onProgrammeGuide?.let { put(KeyEvent.KEYCODE_GUIDE, it) }
        onGlobalEpgToggle?.let { put(KeyEvent.KEYCODE_LAST_CHANNEL, it) }
    },
)

fun Modifier.backHandler(onBackPressed: () -> Unit) = this.onPreviewKeyEvent {
    if (it.key == Key.Back && it.type == KeyEventType.KeyUp) {
        onBackPressed()
        true
    } else {
        false
    }
}

fun Modifier.backHandler(
    condition: () -> Boolean,
    onBackPressed: () -> Unit,
) = this.onPreviewKeyEvent {
    if (it.key == Key.Back && it.type == KeyEventType.KeyUp && condition()) {
        onBackPressed()
        true
    } else {
        false
    }
}

/**
 * 限制方向键重复按下速度，防止低性能设备上列表滚动过快导致卡顿。
 * 当长按方向键产生的重复事件（repeatCount >= 2）间隔小于 [intervalMs] 时，
 * 消费该事件，阻止焦点移动。
 */
fun Modifier.dpadSpeedLimit(intervalMs: Long = 150L): Modifier = composed {
    val lastRepeatTimeMap = remember { mutableMapOf<Int, Long>() }
    val directionKeyCodes = remember {
        setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
        )
    }

    onPreviewKeyEvent {
        val keyCode = it.nativeKeyEvent.keyCode
        when {
            it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                    && it.nativeKeyEvent.repeatCount >= 2
                    && keyCode in directionKeyCodes -> {
                val now = System.currentTimeMillis()
                val lastTime = lastRepeatTimeMap[keyCode] ?: 0L
                if (now - lastTime < intervalMs) {
                    true // 消费事件，跳过本次焦点移动
                } else {
                    lastRepeatTimeMap[keyCode] = now
                    false // 允许系统处理
                }
            }
            it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                    && it.nativeKeyEvent.repeatCount == 0 -> {
                lastRepeatTimeMap.remove(keyCode)
                false
            }
            it.nativeKeyEvent.action == KeyEvent.ACTION_UP -> {
                lastRepeatTimeMap.remove(keyCode)
                false
            }
            else -> false
        }
    }
}

fun Modifier.visible(visible: Boolean) = alpha(if (visible) 1f else 0f)

fun Int.gridColumns() = (LAYOUT_GRID_WIDTH * this + LAYOUT_GRID_SPACING * (this - 1)).dp
fun Float.gridColumns() = (LAYOUT_GRID_WIDTH * this + LAYOUT_GRID_SPACING * (this - 1)).dp

fun NavHostController.navigateSingleTop(route: String) {
    navigate(route) {
        popUpTo(route) { inclusive = true }
        launchSingleTop = true
    }
}

@Composable
fun Modifier.saveFocusRestorer(onRestoreFailed: (() -> FocusRequester)? = null): Modifier {
    // if (!Configs.uiFocusOptimize) return this
    val focusRequesterParam = onRestoreFailed?.invoke() ?: FocusRequester.Default
    return focusRestorer(focusRequesterParam)
}

@Composable
fun Modifier.requestFocusRestorer(onRestoreFailed: (() -> FocusRequester)? = null): Modifier {
    // if (!Configs.uiFocusOptimize) return this
    val focusRequesterParam = onRestoreFailed?.invoke() ?: FocusRequester.Default
    // 组合中直接 requestFocus 时目标节点可能尚未挂上焦点树（如列表首项还没布局），
    // 系统会打印 “FocusRequester is not initialized” 警告且本次请求落空。
    // 推迟到组合应用完成后再请求，并留一次下一帧重试。
    LaunchedEffect(focusRequesterParam) {
        withFrameNanos { }
        if (!runCatching { focusRequesterParam.requestFocus() }.getOrDefault(false)) {
            withFrameNanos { }
            runCatching { focusRequesterParam.requestFocus() }
        }
    }
    return focusRestorer(focusRequesterParam)
}

@OptIn(ExperimentalLayoutApi::class)
@Stable
fun Modifier.clearFocusOnKeyboardDismiss(): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    var keyboardAppearedSinceLastFocused by remember { mutableStateOf(false) }

    if (isFocused) {
        val imeIsVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val focusManager = LocalFocusManager.current

        LaunchedEffect(imeIsVisible) {
            if (imeIsVisible) {
                keyboardAppearedSinceLastFocused = true
            } else if (keyboardAppearedSinceLastFocused) {
                focusManager.clearFocus()
            }
        }
    }

    onFocusEvent {
        if (isFocused != it.isFocused) {
            isFocused = it.isFocused
            if (isFocused) keyboardAppearedSinceLastFocused = false
        }
    }
}

fun FocusRequester.tryRequestFocus(): Boolean = runCatching { requestFocus() }.isSuccess

private fun getConstantForFocusDirection(direction: Int, repeating: Boolean): Int {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) { //API 31
        return SoundEffectConstants.getConstantForFocusDirection(direction, repeating)
    } else {
        return SoundEffectConstants.getContantForFocusDirection (direction)
    }
}
