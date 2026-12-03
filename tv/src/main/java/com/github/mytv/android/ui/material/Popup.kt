package com.github.mytv.android.ui.material

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.HandlePredictiveBack
import com.github.mytv.android.ui.utils.backKeyHandler
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.predictiveBackLayer
import com.github.mytv.android.ui.utils.rememberPredictiveBackVisuals
import com.github.mytv.android.ui.utils.tryRequestFocus
import java.util.UUID

/** 浮层初始焦点请求的重试帧数（冷启动首帧很重，组合期那次请求可能还没生效） */
private const val FOCUS_REQUEST_RETRY_FRAMES = 3

class PopupManager {
    private val stack = mutableListOf<StackItem>()

    /** 登记一层浮层；返回值交给 [pop]，关闭时按项出栈，避免两层同时存在时弹错 */
    fun push(focusRequester: FocusRequester, emitter: Boolean = false): StackItem =
        StackItem(focusRequester, emitter).also { stack.add(it) }

    /**
     * 关闭 [item] 这一层并让焦点回到仍在栈内的上一层。
     * 关闭时该层的焦点节点随即卸载，对它请求焦点只会抛异常；所以先按项出栈，
     * 再从栈顶往下找第一个还能接住焦点的层，一直失败就把失效的项摘掉。
     * 不按「栈顶」出栈：两层叠加时先关下面那层会让栈错位，焦点交还给不可见的浮层。
     */
    fun pop(item: StackItem? = null) {
        if (item != null) stack.remove(item) else if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        var last = stack.lastOrNull()
        while (last != null) {
            if (last.focusRequester.tryRequestFocus()) {
                if (last.emitter) stack.remove(last)
                return
            }
            stack.remove(last)
            last = stack.lastOrNull()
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
    var hasFocus by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val stackItem = popupManager.push(focusRequester)
        onDispose { popupManager.pop(stackItem) }
    }
    if (requestFocus) {
        // 浮层拿不到焦点时，遥控按键与返回都会留在下层页面：浮层既不响应也关不掉（只有触摸能关）。
        // 组合期那一次请求在冷启动重帧下可能落空（页面根节点同样要补一帧），这里重试到真正拿到焦点：
        // 先让出一帧给浮层里自己请求初始焦点的子项，之后仍没有焦点（含子项）才由本层接住。
        LaunchedEffect(Unit) {
            withFrameNanos { }
            repeat(FOCUS_REQUEST_RETRY_FRAMES) {
                if (hasFocus) return@LaunchedEffect
                focusRequester.tryRequestFocus()
                withFrameNanos { }
            }
        }
    }

    focusRequester(focusRequester)
        .onFocusChanged { hasFocus = it.hasFocus }
        .focusable()
}

// 预测性返回期间遮罩随进度淡出的比例。
private const val PredictiveBackScrimFade = 0.5f

@OptIn(ExperimentalComposeUiApi::class)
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
            // 模态层：焦点只在浮层内移动，不能退回下面的页面。否则遥控按键和返回会被下层接走，
            // 浮层留在屏幕上却既不响应也关不掉（只有触摸能关）。
            .focusProperties { onExit = { cancelFocusChange() } }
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
                modifier = modifier,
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