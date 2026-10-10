package com.github.mytv.android.ui.screensold.videoplayer.player

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.github.mytv.android.ui.utils.Configs
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

enum class RealtimeVulkanRuntimeKind(
    val nativeComponent: NativeComponent,
    val modelDirectoryName: String,
) {
    RIFE(
        nativeComponent = NativeComponent.RIFE_VULKAN,
        modelDirectoryName = "rife",
    ),
    REAL_ESRGAN(
        nativeComponent = NativeComponent.REAL_ESRGAN_VULKAN,
        modelDirectoryName = "real-esrgan",
    );

    val displayName: String
        get() = nativeComponent.displayName
}

/** 与 VLC/IJK 共用下载管理器的状态类型，保证设置页和调试面板使用同一套状态定义。 */
typealias RealtimeVulkanRuntimeState = ComponentState

/**
 * 在线 Vulkan 增强运行库的运行时适配层。
 *
 * ABI 选择、目录、版本、硬编码 Release 地址、SHA-256、下载、解包、状态流和删除都由
 * [NativeLibraryManager] 统一管理。这里仅负责安装完成后的 .so/模型初始化以及推理调用。
 * 运行库包不使用远程 manifest，包信息集中在 [NativeComponent] 中，随应用代码发布。
 */
object RealtimeVulkanEnhancementRuntimeManager {
    private const val TAG = "RealtimeVulkanRuntime"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutexes = ConcurrentHashMap<RealtimeVulkanRuntimeKind, Mutex>()
    private val loadedFlags = ConcurrentHashMap<RealtimeVulkanRuntimeKind, Boolean>()

    private fun mutex(kind: RealtimeVulkanRuntimeKind): Mutex =
        mutexes[kind] ?: Mutex().let { created -> mutexes.putIfAbsent(kind, created) ?: created }

    fun state(kind: RealtimeVulkanRuntimeKind): StateFlow<RealtimeVulkanRuntimeState> =
        NativeLibraryManager.state(kind.nativeComponent)

    fun currentState(kind: RealtimeVulkanRuntimeKind): RealtimeVulkanRuntimeState =
        NativeLibraryManager.currentState(kind.nativeComponent)

    /** 已安装并完成 JNI、GPU 和模型初始化，播放器可以实际调用对应路径。 */
    fun isReady(kind: RealtimeVulkanRuntimeKind): Boolean = loadedFlags[kind] == true

    /** 供设置页使用，行为与 VLC/IJK 的组件下载入口一致。 */
    fun download(kind: RealtimeVulkanRuntimeKind) {
        loadedFlags[kind] = false
        NativeLibraryManager.download(kind.nativeComponent)
    }

    /** 供跨进程页面打开时重新读取磁盘状态。 */
    fun checkStatus(kind: RealtimeVulkanRuntimeKind): RealtimeVulkanRuntimeState {
        val state = NativeLibraryManager.checkStatus(kind.nativeComponent)
        if (state !is ComponentState.Ready) loadedFlags[kind] = false
        return state
    }

    /** 供设置页长按删除，保持与 VLC/IJK 相同的挂起删除接口。 */
    suspend fun delete(kind: RealtimeVulkanRuntimeKind) = mutex(kind).withLock {
        loadedFlags[kind] = false
        NativeLibraryManager.delete(kind.nativeComponent)
    }

    /**
     * 播放器选择在线模型后调用：已安装组件直接加载，未安装组件先下载，完成后初始化模型。
     * 下载由 NativeLibraryManager 的后台 scope 执行；这里等待同一个安装锁，避免重复下载。
     */
    fun requestDownload(kind: RealtimeVulkanRuntimeKind) {
        scope.launch {
            mutex(kind).withLock {
                if (isReady(kind)) return@withLock
                try {
                    val installedState = NativeLibraryManager.checkStatus(kind.nativeComponent)
                    if (installedState !is ComponentState.Ready) {
                        val downloadedState = NativeLibraryManager.downloadAndWait(kind.nativeComponent)
                        if (downloadedState !is ComponentState.Ready) {
                            loadedFlags[kind] = false
                            return@withLock
                        }
                    }
                    loadInstalled(kind)
                } catch (error: Throwable) {
                    loadedFlags[kind] = false
                    NativeLibraryManager.markError(
                        kind.nativeComponent,
                        error.message ?: "${kind.displayName}运行库不可用",
                    )
                    Log.e(TAG, "Failed to prepare ${kind.displayName}", error)
                }
            }
        }
    }

    fun effectiveSuperResolutionMode(
        selected: Configs.VideoPlayerSuperResolutionMode,
    ): Configs.VideoPlayerSuperResolutionMode {
        return when (selected) {
            Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN ->
                if (isReady(RealtimeVulkanRuntimeKind.REAL_ESRGAN)) {
                    selected
                } else {
                    Configs.VideoPlayerSuperResolutionMode.GPU_FSR
                }
            else -> selected
        }
    }

    fun effectiveFrameInterpolationMode(
        selected: Configs.VideoPlayerFrameInterpolationMode,
    ): Configs.VideoPlayerFrameInterpolationMode {
        return when (selected) {
            Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN ->
                if (isReady(RealtimeVulkanRuntimeKind.RIFE)) {
                    selected
                } else {
                    Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
                }
            else -> selected
        }
    }

    fun processRife(
        firstFrame: ByteBuffer,
        secondFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Boolean = isReady(RealtimeVulkanRuntimeKind.RIFE) &&
        RealtimeVulkanEnhancementBridge.nativeProcessRife(
            firstFrame,
            secondFrame,
            width,
            height,
            outputFrame,
        ) == 0

    fun processRealEsrgan(
        inputFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Boolean = isReady(RealtimeVulkanRuntimeKind.REAL_ESRGAN) &&
        RealtimeVulkanEnhancementBridge.nativeProcessRealEsrgan(
            inputFrame,
            width,
            height,
            outputFrame,
        ) == 0

    private suspend fun loadInstalled(kind: RealtimeVulkanRuntimeKind): Boolean {
        if (!NativeLibraryManager.ensureLoaded(kind.nativeComponent)) {
            loadedFlags[kind] = false
            return false
        }

        NativeLibraryManager.markLoading(kind.nativeComponent)
        return try {
            check(RealtimeVulkanEnhancementBridge.nativeIsAvailable(kind.nativeComponent.urlPrefix)) {
                "${kind.displayName} JNI bridge不可用"
            }
            val abiDirectory = NativeLibraryManager.installedAbiDirectory(kind.nativeComponent)
            val modelDirectory = File(abiDirectory, "models/${kind.modelDirectoryName}")
            val initResult = when (kind) {
                RealtimeVulkanRuntimeKind.RIFE ->
                    RealtimeVulkanEnhancementBridge.nativeInitRife(modelDirectory.absolutePath)
                RealtimeVulkanRuntimeKind.REAL_ESRGAN ->
                    RealtimeVulkanEnhancementBridge.nativeInitRealEsrgan(modelDirectory.absolutePath)
            }
            check(initResult == 0) {
                "${kind.displayName}模型初始化失败：$initResult"
            }
            loadedFlags[kind] = true
            NativeLibraryManager.markReady(kind.nativeComponent)
            true
        } catch (error: Throwable) {
            loadedFlags[kind] = false
            NativeLibraryManager.markError(
                kind.nativeComponent,
                error.message ?: "${kind.displayName}运行库加载失败",
            )
            Log.e(TAG, "Failed to load ${kind.displayName} runtime", error)
            false
        }
    }
}

/**
 * Native package contract. The downloaded bridge owns the implementation; Kotlin only calls it
 * after all ABI libraries have been verified and loaded.
 */
internal object RealtimeVulkanEnhancementBridge {
    external fun nativeIsAvailable(runtimeId: String): Boolean
    external fun nativeInitRife(modelDirectory: String): Int
    external fun nativeInitRealEsrgan(modelDirectory: String): Int
    external fun nativeProcessRife(
        firstFrame: ByteBuffer,
        secondFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Int
    external fun nativeProcessRealEsrgan(
        inputFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Int
    external fun nativeRelease()
}
