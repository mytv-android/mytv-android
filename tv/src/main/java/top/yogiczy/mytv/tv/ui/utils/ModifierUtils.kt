package top.yogiczy.mytv.tv.ui.utils

import android.os.Build
import android.view.KeyEvent
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.navigation.NavHostController
import android.view.View
import android.view.SoundEffectConstants
import top.yogiczy.mytv.tv.ui.theme.LAYOUT_GRID_SPACING
import top.yogiczy.mytv.tv.ui.theme.LAYOUT_GRID_WIDTH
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
    onKeyTap: Map<Int, (() -> Unit)?> = emptyMap(),
    onKeyLongTap: Map<Int, (() -> Unit)?> = emptyMap(),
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
                if (it.nativeKeyEvent.repeatCount == 0) {
                    if(onKeyTap[it.nativeKeyEvent.keyCode] != null) {
                        // 仅在有对应事件时才记录按下状态
                        keyDownMap[it.nativeKeyEvent.keyCode] = true
                        true
                    }else{
                        false
                    }
                } else if (it.nativeKeyEvent.repeatCount == 1) {
                    keyDownMap.remove(it.nativeKeyEvent.keyCode)
                    // onKeyLongTap[it.nativeKeyEvent.keyCode]?.invoke()

                    if(onKeyLongTap[it.nativeKeyEvent.keyCode] != null){
                        keyDownLongMap[it.nativeKeyEvent.keyCode] = true
                        scope.launch {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                            if(direction != null)
                                view.playSoundEffect(getConstantForFocusDirection(direction, true))
                            else
                                view.playSoundEffect(SoundEffectConstants.CLICK)
                        }
                    }
                    onKeyLongTap[it.nativeKeyEvent.keyCode] != null
                }else if(it.nativeKeyEvent.repeatCount >= 2 &&
                    keyDownLongMap[it.nativeKeyEvent.keyCode] == true) {
                    onKeyContinuousLongTap[it.nativeKeyEvent.keyCode]?.invoke()
                    true
                }else{
                    false
                }
            }

            KeyEvent.ACTION_UP -> {
                if (keyDownMap[it.nativeKeyEvent.keyCode] == true) {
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
                    true // 此抬起关联到长按事件，应该消费该事件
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

    val speedThreshold = 100.dp
    val distanceThreshold = 10.dp

    val verticalTracker = VelocityTracker()
    var verticalDragOffset = 0f
    val horizontalTracker = VelocityTracker()
    var horizontalDragOffset = 0f
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = {
                if (verticalDragOffset.absoluteValue > distanceThreshold.toPx()) {
                    if (verticalTracker.calculateVelocity().y > speedThreshold.toPx()) {
                        scope.launch {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                        }
                        currentOnSwipeDown()
                    } else if (verticalTracker.calculateVelocity().y < -speedThreshold.toPx()) {
                        scope.launch {
                            view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                        }
                        currentOnSwipeUp()
                    }
                }
            },
        ) { change, dragAmount ->
            verticalDragOffset += dragAmount
            verticalTracker.addPosition(change.uptimeMillis, change.position)
        }
    }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (horizontalDragOffset.absoluteValue > distanceThreshold.toPx()) {
                        if (horizontalTracker.calculateVelocity().x > speedThreshold.toPx()) {
                            scope.launch {
                                view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            }
                            currentOnSwipeRight()
                        } else if (horizontalTracker.calculateVelocity().x < -speedThreshold.toPx()) {
                            scope.launch {
                                view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                            }
                            currentOnSwipeLeft()
                        }
                    }
                },
            ) { change, dragAmount ->
                horizontalDragOffset += dragAmount
                horizontalTracker.addPosition(change.uptimeMillis, change.position)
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
    pointerInput(Unit) {
        detectTapGestures(
            onDoubleTap = currentOnDoubleClick?.let {
                { _ -> 
                    it()
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                }
            },
            onLongPress = currentOnLongClick?.let {
                { _ -> 
                    it()
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.LONG_PRESS)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                }
            },
            onTap = currentOnClick?.let {
                { _ -> 
                    it()
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP) 
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                }
            },
        )
    }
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
    clickableNoIndication: Boolean = true,
    role: Role? = null,
    interactionSource: MutableInteractionSource? = null,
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
    Modifier.handleKeyEvents(
        onKeyTap = mapOf(
            KeyEvent.KEYCODE_DPAD_LEFT to onLeft,
            KeyEvent.KEYCODE_DPAD_RIGHT to onRight,
            KeyEvent.KEYCODE_DPAD_UP to onUp,
            KeyEvent.KEYCODE_CHANNEL_UP to onUp,
            KeyEvent.KEYCODE_DPAD_DOWN to onDown,
            KeyEvent.KEYCODE_CHANNEL_DOWN to onDown,

            // 外接遥控器/USB 遥控器：频道+ 与 CHANNEL_UP 同走 onUp
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to onUp,
            KeyEvent.KEYCODE_PAGE_UP to onUp,
            KeyEvent.KEYCODE_PLUS to onUp,
            KeyEvent.KEYCODE_NUMPAD_ADD to onUp,
            // 外接遥控器/USB 遥控器：频道- 与 CHANNEL_DOWN 同走 onDown
            KeyEvent.KEYCODE_MEDIA_NEXT to onDown,
            KeyEvent.KEYCODE_PAGE_DOWN to onDown,
            KeyEvent.KEYCODE_MINUS to onDown,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT to onDown,

            KeyEvent.KEYCODE_DPAD_CENTER to onSelect,
            KeyEvent.KEYCODE_ENTER to onSelect,
            KeyEvent.KEYCODE_NUMPAD_ENTER to onSelect,

            KeyEvent.KEYCODE_MENU to onSettings,
            KeyEvent.KEYCODE_SETTINGS to onSettings,
            KeyEvent.KEYCODE_HELP to onSettings,
            KeyEvent.KEYCODE_H to onSettings,

            KeyEvent.KEYCODE_L to onLongSelect,
            KeyEvent.KEYCODE_W to onLongUp,
            KeyEvent.KEYCODE_S to onLongDown,
            KeyEvent.KEYCODE_A to onLongLeft,
            KeyEvent.KEYCODE_D to onLongRight,

            KeyEvent.KEYCODE_0 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(0) } },
            KeyEvent.KEYCODE_1 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(1) } },
            KeyEvent.KEYCODE_2 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(2) } },
            KeyEvent.KEYCODE_3 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(3) } },
            KeyEvent.KEYCODE_4 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(4) } },
            KeyEvent.KEYCODE_5 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(5) } },
            KeyEvent.KEYCODE_6 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(6) } },
            KeyEvent.KEYCODE_7 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(7) } },
            KeyEvent.KEYCODE_8 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(8) } },
            KeyEvent.KEYCODE_9 to onNumber?.let<(Int) -> Unit, () -> Unit> { { it(9) } },
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT to onLeft
                KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT to onRight
                KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP to onUp
                KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN to onDown
            }
        },
        onKeyLongTap = mapOf(
            KeyEvent.KEYCODE_DPAD_LEFT to onLongLeft,
            KeyEvent.KEYCODE_DPAD_RIGHT to onLongRight,
            KeyEvent.KEYCODE_DPAD_UP to onLongUp,
            KeyEvent.KEYCODE_CHANNEL_UP to onLongUp,
            KeyEvent.KEYCODE_DPAD_DOWN to onLongDown,
            KeyEvent.KEYCODE_CHANNEL_DOWN to onLongDown,

            // 外接遥控器/USB 遥控器：长按对齐 CHANNEL_UP/DOWN 现有行为
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to onLongUp,
            KeyEvent.KEYCODE_PAGE_UP to onLongUp,
            KeyEvent.KEYCODE_PLUS to onLongUp,
            KeyEvent.KEYCODE_NUMPAD_ADD to onLongUp,
            KeyEvent.KEYCODE_MEDIA_NEXT to onLongDown,
            KeyEvent.KEYCODE_PAGE_DOWN to onLongDown,
            KeyEvent.KEYCODE_MINUS to onLongDown,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT to onLongDown,

            KeyEvent.KEYCODE_ENTER to onLongSelect,
            KeyEvent.KEYCODE_NUMPAD_ENTER to onLongSelect,
            KeyEvent.KEYCODE_DPAD_CENTER to onLongSelect,
        ),
        onKeyContinuousLongTap = mapOf(
            KeyEvent.KEYCODE_DPAD_LEFT to onContinuousLongLeft,
            KeyEvent.KEYCODE_DPAD_RIGHT to onContinuousLongRight,
            KeyEvent.KEYCODE_DPAD_UP to onContinuousLongUp,
            KeyEvent.KEYCODE_CHANNEL_UP to onContinuousLongUp,
            KeyEvent.KEYCODE_DPAD_DOWN to onContinuousLongDown,
            KeyEvent.KEYCODE_CHANNEL_DOWN to onContinuousLongDown,

            // 外接遥控器/USB 遥控器：连按对齐 CHANNEL_UP/DOWN 现有行为
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to onContinuousLongUp,
            KeyEvent.KEYCODE_PAGE_UP to onContinuousLongUp,
            KeyEvent.KEYCODE_PLUS to onContinuousLongUp,
            KeyEvent.KEYCODE_NUMPAD_ADD to onContinuousLongUp,
            KeyEvent.KEYCODE_MEDIA_NEXT to onContinuousLongDown,
            KeyEvent.KEYCODE_PAGE_DOWN to onContinuousLongDown,
            KeyEvent.KEYCODE_MINUS to onContinuousLongDown,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT to onContinuousLongDown,

            KeyEvent.KEYCODE_ENTER to onContinuousLongSelect,
            KeyEvent.KEYCODE_NUMPAD_ENTER to onContinuousLongSelect,
            KeyEvent.KEYCODE_DPAD_CENTER to onContinuousLongSelect,
        ),
    ).ifElse(clickableNoIndication,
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
 * - 重复键（颜色键 + 媒体键）走同一回调。
 * - 单次点按语义（toggle 由调用方在回调里实现）。
 */
fun Modifier.handleAppRemoteKeys(
    onChannelLine: (() -> Unit)? = null,
    onAudioTracks: (() -> Unit)? = null,
    onSubtitleTracks: (() -> Unit)? = null,
    onInfo: (() -> Unit)? = null,
    onDashboardToggle: (() -> Unit)? = null,
    onProgrammeGuide: (() -> Unit)? = null,
    onGlobalEpgToggle: (() -> Unit)? = null,
): Modifier = handleKeyEvents(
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
    runCatching { focusRequesterParam.requestFocus() }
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

fun FocusRequester.tryRequestFocus() = runCatching { requestFocus() }

private fun getConstantForFocusDirection(direction: Int, repeating: Boolean): Int {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) { //API 31
        return SoundEffectConstants.getConstantForFocusDirection(direction, repeating)
    } else {
        return SoundEffectConstants.getContantForFocusDirection (direction)
    }
}