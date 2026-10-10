package com.github.mytv.android.ui.screensold.videoplayer.player

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * AI Lite 组件的安装生命周期。
 *
 * ONNX Runtime 原生库和超分模型作为一个可安装组件管理。下载任务使用独立的后台作用域，
 * 设置页退出后仍会继续；播放器首次使用时仍可通过各自的 ensure 方法补齐组件。
 */
object RealtimeAiComponentManager {
    private const val TAG = "RealtimeAiComponent"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val componentLock = Mutex()

    /** 按“运行库 → 模型”顺序下载 AI Lite 组件。 */
    fun download() {
        scope.launch {
            componentLock.withLock {
                val runtimeState = NativeLibraryManager.downloadAndWait(
                    NativeComponent.ONNX_RUNTIME_AI,
                    force = false,
                )
                if (runtimeState !is ComponentState.Ready) return@withLock

                try {
                    RealtimeSuperResolutionModelManager.ensureDownloadedBlocking()
                } catch (error: Throwable) {
                    Log.e(TAG, "Failed to download AI Lite model", error)
                }
            }
        }
    }

    /** 删除 AI Lite 运行库、模型缓存及下载临时文件。 */
    suspend fun delete() = componentLock.withLock {
        try {
            NativeLibraryManager.delete(NativeComponent.ONNX_RUNTIME_AI)
        } finally {
            RealtimeSuperResolutionModelManager.delete()
        }
    }
}
