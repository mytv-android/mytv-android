package com.github.mytv.android.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.metrics.performance.PerformanceMetricsState

/**
 * 给 JankStats 注入当前场景标签。每帧的 FrameData.states 会带上 "screen=<name>"，
 * 便于按屏幕维度聚合卡顿统计（如"在 channels 屏幕期间的 jank 数"）。
 *
 * 新 Screen 进入时同名 key 自动覆盖旧值，无需在 onDispose 中清理。
 * 用 LaunchedEffect 延迟到 view attach 之后调用 getHolderForHierarchy，避免提前调用返回空 holder。
 */
@Composable
fun TrackScreen(name: String) {
    val view = LocalView.current
    LaunchedEffect(name) {
        PerformanceMetricsState.getHolderForHierarchy(view).state?.putState("screen", name)
    }
}
