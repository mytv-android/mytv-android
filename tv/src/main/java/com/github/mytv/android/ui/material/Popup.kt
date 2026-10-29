package com.github.mytv.android.ui.material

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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.HandlePredictiveBack
import com.github.mytv.android.ui.utils.backKeyHandler
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.predictiveBackLayer
import com.github.mytv.android.ui.utils.rememberPredictiveBackVisuals
import java.util.UUID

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

// 预测性返回期间遮罩随进度淡出的比例。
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
    // 组合期注册，晚于根节点，返回优先关闭弹窗；遥控器/三键导航没有进度事件，等同普通返回。
    // Android ≤12 无系统回调，返回键由下方 backKeyHandler 按键路径处理。
    val predictiveBack = rememberPredictiveBackVisuals()
    HandlePredictiveBack(predictiveBack) { onDismissRequest?.invoke() }

    // 遮罩用 scrim（默认 60%）；预测性返回期间随进度淡出。进度只在绘制期读取，不触发重组。
    val scrimColor = MaterialTheme.colorScheme.scrim

    Box(
        modifier
            .fillMaxSize()
            .predictiveBackLayer(predictiveBack)
            .popupable(requestFocus)
            .clickableNoIndication { onDismissRequest?.invoke() }
            .backKeyHandler { onDismissRequest?.invoke() }
            .drawBehind {
                if (withBackground) {
                    drawRect(
                        scrimColor.copy(
                            alpha = backgroundAlpha * (1f - PredictiveBackScrimFade * predictiveBack.progress),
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