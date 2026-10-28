package com.github.mytv.android.ui.utils

import android.os.Build
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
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
import kotlinx.coroutines.isActive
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

/**
 * 按键事件的 Modifier.Node 实现：替代原先两层 composed（每处挂载点两次子组合），
 * 行/卡片组合时零子组合开销。按键语义与原实现逐行一致。
 */
private class KeyEventsParams(
    // map 重载直传的按键表；便捷重载走下方原始回调，由 Node 内部建表
    val directOnKeyDown: Map<Int, (() -> Unit)?>? = null,
    val directOnKeyTap: Map<Int, (() -> Unit)?>? = null,
    val directOnKeyLongTap: Map<Int, (() -> Unit)?>? = null,
    val directOnKeyLongPressStart: Map<Int, (() -> Unit)?>? = null,
    val directOnKeyContinuousLongTap: Map<Int, (() -> Unit)?>? = null,
    val onLeft: (() -> Unit)? = null,
    val onLongLeft: (() -> Unit)? = null,
    val onContinuousLongLeft: (() -> Unit)? = null,
    val onRight: (() -> Unit)? = null,
    val onLongRight: (() -> Unit)? = null,
    val onContinuousLongRight: (() -> Unit)? = null,
    val onUp: (() -> Unit)? = null,
    val onLongUp: (() -> Unit)? = null,
    val onContinuousLongUp: (() -> Unit)? = null,
    val onDown: (() -> Unit)? = null,
    val onLongDown: (() -> Unit)? = null,
    val onContinuousLongDown: (() -> Unit)? = null,
    val onSelect: (() -> Unit)? = null,
    val onLongSelect: (() -> Unit)? = null,
    val onContinuousLongSelect: (() -> Unit)? = null,
    val onSettings: (() -> Unit)? = null,
    val onNumber: ((Int) -> Unit)? = null,
    val onLongPressStartLeft: (() -> Unit)? = null,
    val onLongPressStartRight: (() -> Unit)? = null,
    val onLongPressStartUp: (() -> Unit)? = null,
    val onLongPressStartDown: (() -> Unit)? = null,
    val onLongPressEndLeft: (() -> Unit)? = null,
    val onLongPressEndRight: (() -> Unit)? = null,
    val onLongPressEndUp: (() -> Unit)? = null,
    val onLongPressEndDown: (() -> Unit)? = null,
    val interactionSource: MutableInteractionSource? = null,
    val clickableNoIndication: Boolean = false,
    val enableTouch: Boolean = false,
) {
    /** 引用级比较：全等时 Node 无需换参/重建按键表（lambda 经 Strong Skipping 多已稳定）。 */
    fun sameAs(other: KeyEventsParams): Boolean =
        directOnKeyDown === other.directOnKeyDown &&
            directOnKeyTap === other.directOnKeyTap &&
            directOnKeyLongTap === other.directOnKeyLongTap &&
            directOnKeyLongPressStart === other.directOnKeyLongPressStart &&
            directOnKeyContinuousLongTap === other.directOnKeyContinuousLongTap &&
            onLeft === other.onLeft &&
            onLongLeft === other.onLongLeft &&
            onContinuousLongLeft === other.onContinuousLongLeft &&
            onRight === other.onRight &&
            onLongRight === other.onLongRight &&
            onContinuousLongRight === other.onContinuousLongRight &&
            onUp === other.onUp &&
            onLongUp === other.onLongUp &&
            onContinuousLongUp === other.onContinuousLongUp &&
            onDown === other.onDown &&
            onLongDown === other.onLongDown &&
            onContinuousLongDown === other.onContinuousLongDown &&
            onSelect === other.onSelect &&
            onLongSelect === other.onLongSelect &&
            onContinuousLongSelect === other.onContinuousLongSelect &&
            onSettings === other.onSettings &&
            onNumber === other.onNumber &&
            onLongPressStartLeft === other.onLongPressStartLeft &&
            onLongPressStartRight === other.onLongPressStartRight &&
            onLongPressStartUp === other.onLongPressStartUp &&
            onLongPressStartDown === other.onLongPressStartDown &&
            onLongPressEndLeft === other.onLongPressEndLeft &&
            onLongPressEndRight === other.onLongPressEndRight &&
            onLongPressEndUp === other.onLongPressEndUp &&
            onLongPressEndDown === other.onLongPressEndDown &&
            interactionSource === other.interactionSource &&
            clickableNoIndication == other.clickableNoIndication &&
            enableTouch == other.enableTouch
}

private class KeyEventsNode(
    var params: KeyEventsParams = KeyEventsParams(),
) : Modifier.Node(), KeyInputModifierNode, CompositionLocalConsumerModifierNode {
    private val keyDownMap = mutableMapOf<Int, Boolean>()
    private val keyDownLongMap = mutableMapOf<Int, Boolean>()
    private var tapMap: Map<Int, (() -> Unit)?> = emptyMap()
    private var longTapMap: Map<Int, (() -> Unit)?> = emptyMap()
    private var longPressStartMap: Map<Int, (() -> Unit)?> = emptyMap()
    private var continuousLongTapMap: Map<Int, (() -> Unit)?> = emptyMap()
    private var view: View? = null
    private var hapticsJob: kotlinx.coroutines.Job? = null
    private var hapticsSource: MutableInteractionSource? = null

    override fun onAttach() {
        view = currentValueOf(LocalView)
        rebuildMapsIfNeeded()
        startInteractionHapticsIfNeeded()
    }

    fun onParamsUpdated() {
        rebuildMapsIfNeeded()
        startInteractionHapticsIfNeeded()
    }

    private fun rebuildMapsIfNeeded() {
        val p = params
        if (p.directOnKeyTap != null) {
            tapMap = p.directOnKeyTap
            longTapMap = p.directOnKeyLongTap ?: emptyMap()
            longPressStartMap = p.directOnKeyLongPressStart ?: emptyMap()
            continuousLongTapMap = p.directOnKeyContinuousLongTap ?: emptyMap()
            return
        }
        tapMap = buildDirectionalKeyTapMap(
            onLeft = p.onLeft,
            onRight = p.onRight,
            onUp = p.onUp,
            onDown = p.onDown,
            onSelect = p.onSelect,
            onLongLeft = p.onLongLeft,
            onLongRight = p.onLongRight,
            onLongUp = p.onLongUp,
            onLongDown = p.onLongDown,
            onLongSelect = p.onLongSelect,
            onSettings = p.onSettings,
            onNumber = p.onNumber,
        )
        longTapMap = buildDirectionalKeyLongTapMap(
            onLongLeft = p.onLongPressEndLeft ?: p.onLongLeft,
            onLongRight = p.onLongPressEndRight ?: p.onLongRight,
            onLongUp = p.onLongPressEndUp ?: p.onLongUp,
            onLongDown = p.onLongPressEndDown ?: p.onLongDown,
            onLongSelect = p.onLongSelect,
        )
        longPressStartMap = buildDirectionalKeyLongTapMap(
            onLongLeft = p.onLongPressStartLeft,
            onLongRight = p.onLongPressStartRight,
            onLongUp = p.onLongPressStartUp,
            onLongDown = p.onLongPressStartDown,
            onLongSelect = null,
        )
        continuousLongTapMap = buildDirectionalKeyContinuousLongTapMap(
            p.onContinuousLongLeft,
            p.onContinuousLongRight,
            p.onContinuousLongUp,
            p.onContinuousLongDown,
            p.onContinuousLongSelect,
        )
    }

    /** 等价于原 composed 里的 collectIsPressed/collectIsFocused + snapshotFlow 首跳触觉反馈。 */
    private fun startInteractionHapticsIfNeeded() {
        val source = params.interactionSource
        if (source == null || params.clickableNoIndication) return
        if (hapticsSource === source && hapticsJob?.isActive == true) return
        hapticsSource = source
        hapticsJob?.cancel()
        hapticsJob = coroutineScope.launch {
            var pressed = false
            var focused = false
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> if (!pressed) {
                        pressed = true
                        fireTapFeedback()
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                    is FocusInteraction.Focus -> if (!focused) {
                        focused = true
                        fireTapFeedback()
                    }
                    is FocusInteraction.Unfocus -> focused = false
                }
            }
        }
    }

    private fun fireTapFeedback() {
        val v = view ?: return
        coroutineScope.launch {
            v.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
            v.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }

    override fun onKeyEvent(event: androidx.compose.ui.input.key.KeyEvent): Boolean = false

    override fun onPreKeyEvent(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val p = params
        val native = event.nativeKeyEvent
        val direction = toDirection[native.keyCode]
        val v = view

        return when (native.action) {
            KeyEvent.ACTION_DOWN -> {
                if (p.directOnKeyDown?.get(native.keyCode) != null) {
                    if (native.repeatCount == 0) {
                        p.directOnKeyDown?.get(native.keyCode)?.invoke()
                    }
                    true
                } else if (native.repeatCount == 0) {
                    if (tapMap[native.keyCode] != null) {
                        // 仅在有对应事件时才记录按下状态
                        keyDownMap[native.keyCode] = true
                        true
                    } else {
                        false
                    }
                } else if (native.repeatCount == 1) {
                    // repeatCount == 1 是系统确认长按的第一个重复事件：先执行
                    // 长按开始回调，后续 repeatCount >= 2 再持续执行连续回调。
                    if (longTapMap[native.keyCode] != null || longPressStartMap[native.keyCode] != null) {
                        keyDownMap.remove(native.keyCode)
                        keyDownLongMap[native.keyCode] = true
                        coroutineScope.launch {
                            v?.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                            if (direction != null) {
                                v?.playSoundEffect(getConstantForFocusDirection(direction, true))
                            } else {
                                v?.playSoundEffect(SoundEffectConstants.CLICK)
                            }
                        }
                        longPressStartMap[native.keyCode]?.invoke()
                        true
                    } else {
                        // 没有长按回调时保留点按状态，让只注册点按的键在抬起时仍能触发。
                        tapMap[native.keyCode] != null
                    }
                } else if (native.repeatCount >= 2 && keyDownLongMap[native.keyCode] == true) {
                    continuousLongTapMap[native.keyCode]?.invoke()
                    true
                } else {
                    false
                }
            }

            KeyEvent.ACTION_UP -> {
                if (p.directOnKeyDown?.get(native.keyCode) != null) {
                    true // 媒体专用键已在按下时处理，避免抬起事件再次交给播放器。
                } else if (keyDownMap[native.keyCode] == true) {
                    keyDownMap.remove(native.keyCode)
                    tapMap[native.keyCode]?.invoke()

                    if (native.keyCode == KeyEvent.KEYCODE_MENU) {
                        coroutineScope.launch {
                            v?.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            if (direction != null) {
                                v?.playSoundEffect(getConstantForFocusDirection(direction, false))
                            } else {
                                v?.playSoundEffect(SoundEffectConstants.CLICK)
                            }
                        }
                        return true // Consume the event to prevent losing focus
                    }
                    if (tapMap[native.keyCode] != null) {
                        coroutineScope.launch {
                            v?.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            if (direction != null) {
                                v?.playSoundEffect(getConstantForFocusDirection(direction, false))
                            } else {
                                v?.playSoundEffect(SoundEffectConstants.CLICK)
                            }
                        }
                    }
                    false
                } else if (keyDownLongMap[native.keyCode] == true) {
                    keyDownLongMap.remove(native.keyCode)
                    longTapMap[native.keyCode]?.invoke()
                    true // 此抬起关联到长按事件，应该消费该事件
                } else {
                    false
                }
            }

            else -> false
        }
    }
}

private class KeyEventsNodeElement(
    val params: KeyEventsParams,
) : ModifierNodeElement<KeyEventsNode>() {
    override fun create(): KeyEventsNode = KeyEventsNode(params)

    override fun update(node: KeyEventsNode) {
        val changed = !params.sameAs(node.params)
        node.params = params
        if (changed) node.onParamsUpdated()
    }

    override fun equals(other: Any?): Boolean =
        other is KeyEventsNodeElement && params.sameAs(other.params)

    override fun hashCode(): Int = params.identityHash()
}

private fun KeyEventsParams.identityHash(): Int {
    var hash = directOnKeyDown?.let { System.identityHashCode(it) } ?: 0
    hash = hash * 31 + (directOnKeyTap?.let { System.identityHashCode(it) } ?: 0)
    hash = hash * 31 + (onSelect?.let { System.identityHashCode(it) } ?: 0)
    hash = hash * 31 + (enableTouch.hashCode())
    return hash
}

fun Modifier.handleKeyEvents(
    onKeyDown: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyTap: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyLongTap: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyLongPressStart: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyContinuousLongTap: Map<Int, (() -> Unit)?> = emptyMap(),
): Modifier = this.then(
    KeyEventsNodeElement(
        KeyEventsParams(
            directOnKeyDown = onKeyDown,
            directOnKeyTap = onKeyTap,
            directOnKeyLongTap = onKeyLongTap,
            directOnKeyLongPressStart = onKeyLongPressStart,
            directOnKeyContinuousLongTap = onKeyContinuousLongTap,
            enableTouch = false,
        )
    )
)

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
): Modifier = this.then(NoIndicationClickElement(onClick, onLongClick, onDoubleClick))

private data class NoIndicationClickElement(
    val onClick: (() -> Unit)?,
    val onLongClick: (() -> Unit)?,
    val onDoubleClick: (() -> Unit)?,
) : ModifierNodeElement<NoIndicationClickNode>() {
    override fun create() = NoIndicationClickNode(onClick, onLongClick, onDoubleClick)
    override fun update(node: NoIndicationClickNode) = node.update(onClick, onLongClick, onDoubleClick)
}

private class NoIndicationClickNode(
    var onClick: (() -> Unit)?,
    var onLongClick: (() -> Unit)?,
    var onDoubleClick: (() -> Unit)?,
) : DelegatingNode(), CompositionLocalConsumerModifierNode {
    private val pointerInput = delegate(SuspendingPointerInputModifierNode {
        detectTapGestures(
            onDoubleTap = if (onDoubleClick != null) {
                { _: Offset -> onDoubleClick?.invoke(); feedback(HapticFeedbackConstantsCompat.LONG_PRESS) }
            } else null,
            onLongPress = if (onLongClick != null) {
                { _: Offset -> onLongClick?.invoke(); feedback(HapticFeedbackConstantsCompat.LONG_PRESS) }
            } else null,
            onTap = if (onClick != null) {
                { _: Offset -> onClick?.invoke(); feedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP) }
            } else null,
        )
    })

    fun update(click: (() -> Unit)?, longClick: (() -> Unit)?, doubleClick: (() -> Unit)?) {
        val gesturesChanged = (onClick == null) != (click == null) ||
            (onLongClick == null) != (longClick == null) ||
            (onDoubleClick == null) != (doubleClick == null)
        onClick = click
        onLongClick = longClick
        onDoubleClick = doubleClick
        // Keep an in-flight gesture when only captures change; callbacks read node fields on use.
        if (gesturesChanged) pointerInput.resetPointerInputHandler()
    }

    private fun feedback(type: Int) {
        if (!isAttached) return
        val view = currentValueOf(LocalView)
        coroutineScope.launch {
            view.performHapticFeedback(type)
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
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
): Modifier {
    // Modifier.Node 实现：不再经过 composed 子组合。按键表由 Node 在参数变化时重建，
    // 触觉反馈由 Node 监听 interactionSource（与原 collect*AsState + snapshotFlow 等价）。
    val params = KeyEventsParams(
        onLeft = onLeft,
        onLongLeft = onLongLeft,
        onContinuousLongLeft = onContinuousLongLeft,
        onRight = onRight,
        onLongRight = onLongRight,
        onContinuousLongRight = onContinuousLongRight,
        onUp = onUp,
        onLongUp = onLongUp,
        onContinuousLongUp = onContinuousLongUp,
        onDown = onDown,
        onLongDown = onLongDown,
        onContinuousLongDown = onContinuousLongDown,
        onSelect = onSelect,
        onLongSelect = onLongSelect,
        onContinuousLongSelect = onContinuousLongSelect,
        onSettings = onSettings,
        onNumber = onNumber,
        onLongPressStartLeft = onLongPressStartLeft,
        onLongPressStartRight = onLongPressStartRight,
        onLongPressStartUp = onLongPressStartUp,
        onLongPressStartDown = onLongPressStartDown,
        onLongPressEndLeft = onLongPressEndLeft,
        onLongPressEndRight = onLongPressEndRight,
        onLongPressEndUp = onLongPressEndUp,
        onLongPressEndDown = onLongPressEndDown,
        interactionSource = interactionSource,
        clickableNoIndication = clickableNoIndication,
        enableTouch = enableTouch,
    )
    val keyModifier = this.then(KeyEventsNodeElement(params))
    if (!enableTouch) {
        return keyModifier
    }
    return keyModifier.ifElse(
        clickableNoIndication,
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

// 仅处理按键阶段的返回。dispatcher 需要按组合顺序注册的场景（根节点、PopupContent）
// 应另行直接调用 BackHandler，避免 composed 在布局阶段注册导致优先级不可控。
fun Modifier.backKeyHandler(onBackPressed: () -> Unit) = onPreviewKeyEvent {
    if (it.key == Key.Back && it.type == KeyEventType.KeyUp) {
        onBackPressed()
        true
    } else {
        false
    }
}

fun Modifier.backKeyHandler(
    condition: () -> Boolean,
    onBackPressed: () -> Unit,
) = onPreviewKeyEvent {
    if (it.key == Key.Back && it.type == KeyEventType.KeyUp && condition()) {
        onBackPressed()
        true
    } else {
        false
    }
}

// 两条路径并存：按键设备上 KEYCODE_BACK 可能在到达 Activity 前被视图消费，必须在 Compose
// 按键阶段拦截；Android 16 起 target 36 不再分发 KEYCODE_BACK，则依赖 OnBackPressedDispatcher。
fun Modifier.backHandler(onBackPressed: () -> Unit) = composed {
    BackHandler(onBack = onBackPressed)
    onPreviewKeyEvent {
        if (it.key == Key.Back && it.type == KeyEventType.KeyUp) {
            onBackPressed()
            true
        } else {
            false
        }
    }
}

fun Modifier.backHandler(
    condition: () -> Boolean,
    onBackPressed: () -> Unit,
) = composed {
    BackHandler(enabled = condition(), onBack = onBackPressed)
    onPreviewKeyEvent {
        if (it.key == Key.Back && it.type == KeyEventType.KeyUp && condition()) {
            onBackPressed()
            true
        } else {
            false
        }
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
