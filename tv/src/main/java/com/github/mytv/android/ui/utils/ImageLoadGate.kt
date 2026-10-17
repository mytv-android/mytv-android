package com.github.mytv.android.ui.utils

import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay

/**
 * 图片统一延迟加载门槛：等界面首帧画完再延后一小段时间才放行，让界面先出来、图片再开始加载，
 * 避免进入界面时成批图片请求/解码与首屏渲染抢资源，被用户感知成应用反应慢。
 * 在 LaunchedEffect 里调用（依赖组合的帧时钟），放在滚动门槛（LocalListScrolling）之后。
 */
suspend fun awaitImageLoadGate() {
    withFrameNanos { }
    delay(IMAGE_LOAD_DEFER_MILLIS)
}

private const val IMAGE_LOAD_DEFER_MILLIS = 300L
