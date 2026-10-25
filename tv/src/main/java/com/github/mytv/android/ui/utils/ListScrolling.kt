package com.github.mytv.android.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 由可滚动的列表容器在子树里提供"当前是否在滚动"的快照。
 * 注意提供的是 () -> Boolean 而不是 State<Boolean>：
 * 子组件用 snapshotFlow 读取它，可以仅触发 LaunchedEffect，不会因为滚动状态变化而引起重组。
 * 默认实现返回 false，没包裹 Provider 的调用方维持原行为（立即加载）。
 */
val LocalListScrolling = staticCompositionLocalOf<() -> Boolean> { { false } }

/** A nested row must also wait for its outer list to stop scrolling. */
@Composable
fun ProvideListScrolling(isScrolling: () -> Boolean, content: @Composable () -> Unit) {
    val parent = LocalListScrolling.current
    val current = rememberUpdatedState(isScrolling)
    val combined = remember(parent) { { parent() || current.value() } }
    CompositionLocalProvider(LocalListScrolling provides combined, content = content)
}
