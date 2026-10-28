package com.github.mytv.android.ui.material

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.backKeyHandler
import com.github.mytv.android.ui.utils.clickableNoIndication
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

class PopupManager {
    private val stack = mutableListOf<StackItem>()

    fun push(focusRequester: FocusRequester, emitter: Boolean = false) {
        stack.add(StackItem(focusRequester, emitter))
    }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        val last = stack.lastOrNull()
        try {
            last?.focusRequester?.requestFocus()
            if (last?.emitter == true) stack.remove(last)
        } catch (ex: Exception) {
            ex.printStackTrace()
            try {
                stack.remove(last)
                stack.lastOrNull()?.focusRequester?.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    class StackItem(
        val focusRequester: FocusRequester,
        val emitter: Boolean = false,
    )
}

val LocalPopupManager = compositionLocalOf { PopupManager() }

fun Modifier.popupable(requestFocus: Boolean = true) = composed {
    val popupManager = LocalPopupManager.current
    val focusRequester = remember { FocusRequester() }

    DisposableEffect(Unit) {
        if (requestFocus) focusRequester.requestFocus()
        popupManager.push(focusRequester)
        onDispose { popupManager.pop() }
    }

    focusRequester(focusRequester).focusable()
}

// 预测性返回跟手动画幅度：面板向滑动边缘位移并轻微缩小，遮罩同步淡出。
private val PredictiveBackMaxShift = 40.dp
private const val PredictiveBackMaxScaleDelta = 0.08f
private const val PredictiveBackMaxAlphaDelta = 0.25f
private const val PredictiveBackScrimFade = 0.5f

@Composable
fun PopupContent(
    modifier: Modifier = Modifier,
    visibleProvider: () -> Boolean,
    onDismissRequest: (() -> Unit)? = null,
    requestFocus: Boolean = true,
    withBackground: Boolean = false,
    backgroundAlpha: Float = LocalDynamicCinemaTokens.current.alpha.scrim,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!visibleProvider()) return

    // 预测性返回：手势进行中面板跟手位移缩小、遮罩淡出，取消回弹，提交即关闭。
    // 组合期注册，晚于根节点，返回优先关闭弹窗；遥控器/三键导航没有进度事件，流立即完成，
    // 等同普通返回。Android ≤12 无系统回调，返回键由下方 backKeyHandler 按键路径处理。
    val backProgress = remember { Animatable(0f) }
    val backEdgeSign = remember { mutableFloatStateOf(1f) }
    val backGestureActive = remember { mutableStateOf(false) }
    // 手势代际：回弹动画被新手势打断时，旧协程不得关闭图形层。
    val gestureId = remember { mutableIntStateOf(0) }

    PredictiveBackHandler { progress ->
        var gesture = 0
        try {
            gesture = ++gestureId.intValue
            progress.collect { event ->
                backEdgeSign.floatValue = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                backGestureActive.value = true
                backProgress.snapTo(event.progress)
            }
            onDismissRequest?.invoke()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    backProgress.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                }
                if (gestureId.intValue == gesture) backGestureActive.value = false
            }
        }
    }

    // 遮罩用 scrim（默认 60%）；预测性返回期间随进度淡出。进度只在绘制期读取，不触发重组。
    val scrimColor = MaterialTheme.colorScheme.scrim

    Box(
        modifier
            .fillMaxSize()
            .then(
                if (backGestureActive.value) {
                    Modifier.graphicsLayer {
                        val p = backProgress.value
                        scaleX = 1f - PredictiveBackMaxScaleDelta * p
                        scaleY = 1f - PredictiveBackMaxScaleDelta * p
                        translationX = PredictiveBackMaxShift.toPx() * backEdgeSign.floatValue * p
                        alpha = 1f - PredictiveBackMaxAlphaDelta * p
                        transformOrigin = TransformOrigin(
                            pivotFractionX = if (backEdgeSign.floatValue > 0f) 0f else 1f,
                            pivotFractionY = 0.5f,
                        )
                    }
                } else {
                    Modifier
                }
            )
            .popupable(requestFocus)
            .clickableNoIndication { onDismissRequest?.invoke() }
            .backKeyHandler { onDismissRequest?.invoke() }
            .drawBehind {
                if (withBackground) {
                    drawRect(
                        scrimColor.copy(
                            alpha = backgroundAlpha * (1f - PredictiveBackScrimFade * backProgress.value),
                        ),
                    )
                }
            },
    ) {
        content()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SimplePopup(
    modifier: Modifier = Modifier,
    visibleProvider: () -> Boolean,
    onDismissRequest: (() -> Unit)? = null,
    requestFocus: Boolean = true,
    backgroundAlpha: Float = LocalDynamicCinemaTokens.current.alpha.scrim,
    content: @Composable BoxScope.() -> Unit,
) {
    val visible = visibleProvider()
    val key = remember { UUID.randomUUID().toString() }
    val popupState = LocalPopupState.current
    // 弹窗在宿主末尾渲染，仍须继承声明位置的主题、设置与其它 CompositionLocal。
    val localContext by rememberUpdatedState(currentCompositionLocalContext)
    val popupContent: @Composable () -> Unit = {
        CompositionLocalProvider(localContext) {
            PopupContent(
                modifier = modifier
                    .focusProperties { onExit = { cancelFocusChange() } },
                visibleProvider = visibleProvider,
                onDismissRequest = onDismissRequest,
                requestFocus = requestFocus,
                withBackground = true,
                backgroundAlpha = backgroundAlpha,
                content = content,
            )
        }
    }
    val currentContent by rememberUpdatedState(popupContent)

    if (visible) {
        DisposableEffect(popupState, key) {
            val popup = PopupState(key = key, composableReference = { currentContent() })
            popupState.register(popup)
            onDispose { popupState.unregister(popup) }
        }
    }
}

class PopupState(
    val key: String = UUID.randomUUID().toString(),
    val composableReference: @Composable () -> Unit = {},
)

class PopupRegistry {
    private val entries = mutableStateListOf<PopupState>()
    val popups: List<PopupState> get() = entries.toList()

    fun register(popup: PopupState) {
        val index = entries.indexOfFirst { it.key == popup.key }
        if (index < 0) entries.add(popup) else entries[index] = popup
    }

    fun unregister(popup: PopupState) {
        val index = entries.indexOfFirst { it === popup }
        if (index >= 0) entries.removeAt(index)
    }
}

val LocalPopupState = compositionLocalOf { PopupRegistry() }

@Composable
fun PopupHandleableApplication(
    applicationContent: @Composable () -> Unit
) {
    val popupState = remember { PopupRegistry() }
    val popupManager = remember { PopupManager() }

    CompositionLocalProvider(
        LocalPopupState provides popupState,
        LocalPopupManager provides popupManager,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            applicationContent()

            popupState.popups.forEach { popup ->
                key(popup.key) { popup.composableReference() }
            }
        }
    }
}