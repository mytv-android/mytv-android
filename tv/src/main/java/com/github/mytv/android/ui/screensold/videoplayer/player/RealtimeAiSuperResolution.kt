package com.github.mytv.android.ui.screensold.videoplayer.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import com.github.mytv.android.ui.utils.Configs
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 单帧异步推理器。
 *
 * GL 线程只负责抓取受限尺寸的 RGBA 帧并提交；模型下载、PNG 编解码和 ONNX 推理全部在单独
 * 工作线程完成。队列深度保持为 1，模型处理跟不上输入时丢弃待处理帧，显示线程始终保留
 * 当前解码画面。
 */
class RealtimeAiSuperResolution(
    private val onFrameReady: (Bitmap, Long) -> Unit,
    private val onError: (Throwable) -> Unit = {},
) : Closeable {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mytv-realtime-sr").apply { isDaemon = true }
    }
    private val closed = AtomicBoolean(false)
    private val inFlight = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val environment by lazy { OrtEnvironment.getEnvironment() }

    private var session: OrtSession? = null
    private var sessionPath: String? = null
    private var sessionBackend: Configs.VideoPlayerAiExecutionBackend? = null

    enum class ActiveBackend {
        NNAPI,
        CPU,
    }

    fun canAccept(): Boolean = !closed.get() && !inFlight.get()

    fun reset() {
        generation.incrementAndGet()
    }

    fun submit(frame: Bitmap, timestampNs: Long): Boolean {
        if (closed.get() || !inFlight.compareAndSet(false, true)) {
            frame.recycle()
            return false
        }

        val requestGeneration = generation.get()
        try {
            executor.execute {
                try {
                    check(
                        runBlocking {
                            NativeLibraryManager.ensureDownloadedAndLoaded(
                                NativeComponent.ONNX_RUNTIME_AI,
                            )
                        },
                    ) { "AI Lite ONNX运行库不可用" }
                    val modelFile = RealtimeSuperResolutionModelManager.ensureDownloadedBlocking()
                    val modelSession = getOrCreateSession(modelFile)
                    val outputBitmap = runModel(modelSession, frame)
                    if (!closed.get() && requestGeneration == generation.get()) {
                        onFrameReady(outputBitmap, timestampNs)
                    } else {
                        outputBitmap.recycle()
                    }
                } catch (error: Throwable) {
                    if (!closed.get() && requestGeneration == generation.get()) {
                        onError(error)
                    }
                } finally {
                    frame.recycle()
                    inFlight.set(false)
                }
            }
        } catch (error: Throwable) {
            inFlight.set(false)
            frame.recycle()
            onError(error)
            return false
        }
        return true
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        generation.incrementAndGet()
        executor.shutdownNow()
        session?.close()
        session = null
        sessionPath = null
        sessionBackend = null
        _activeBackend.value = null
    }

    private fun getOrCreateSession(modelFile: File): OrtSession {
        val currentSession = session
        val requestedBackend = Configs.videoPlayerAiExecutionBackend
        if (currentSession != null && sessionPath == modelFile.absolutePath &&
            sessionBackend == requestedBackend
        ) {
            return currentSession
        }

        currentSession?.close()
        session = null
        sessionPath = null
        sessionBackend = null
        _activeBackend.value = null
        val (createdSession, activeBackend) = when (requestedBackend) {
            Configs.VideoPlayerAiExecutionBackend.CPU -> {
                createSession(modelFile, useNnapi = false) to ActiveBackend.CPU
            }

            Configs.VideoPlayerAiExecutionBackend.NNAPI -> {
                createSession(modelFile, useNnapi = true) to ActiveBackend.NNAPI
            }

            Configs.VideoPlayerAiExecutionBackend.AUTO -> {
                try {
                    createSession(modelFile, useNnapi = true) to ActiveBackend.NNAPI
                } catch (error: Throwable) {
                    Log.w(TAG, "NNAPI session creation failed; falling back to CPU", error)
                    createSession(modelFile, useNnapi = false) to ActiveBackend.CPU
                }
            }
        }
        return createdSession.also {
            session = it
            sessionPath = modelFile.absolutePath
            sessionBackend = requestedBackend
            _activeBackend.value = activeBackend
        }
    }

    private fun createSession(modelFile: File, useNnapi: Boolean): OrtSession {
        val options = OrtSession.SessionOptions()
        val customOpLibrary = NativeLibraryManager.installedFile(
            NativeComponent.ONNX_RUNTIME_AI,
            "libortextensions.so",
        )
        check(customOpLibrary.isFile) {
            "AI Lite ONNX Extensions运行库不可用：${customOpLibrary.absolutePath}"
        }
        options.registerCustomOpLibrary(customOpLibrary.absolutePath)
        if (useNnapi) options.addNnapi()
        return environment.createSession(modelFile.absolutePath, options)
    }

    private fun runModel(modelSession: OrtSession, frame: Bitmap): Bitmap {
        val encodedFrame = ByteArrayOutputStream().use { output ->
            check(frame.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                "Unable to encode realtime super-resolution frame"
            }
            output.toByteArray()
        }
        val inputBuffer = ByteBuffer.allocateDirect(encodedFrame.size)
            .put(encodedFrame)
            .apply { flip() }
        val inputTensor = OnnxTensor.createTensor(
            environment,
            inputBuffer,
            longArrayOf(encodedFrame.size.toLong()),
            OnnxJavaType.UINT8,
        )
        inputTensor.use { tensor ->
            modelSession.run(mapOf(INPUT_NAME to tensor)).use { result ->
                val encodedOutput = result[0]?.value as? ByteArray
                    ?: error("Realtime super-resolution model returned an unexpected output")
                val decodedOutput = BitmapFactory.decodeByteArray(
                    encodedOutput,
                    0,
                    encodedOutput.size,
                ) ?: error("Unable to decode realtime super-resolution output")
                return try {
                    decodedOutput.copy(Bitmap.Config.ARGB_8888, false)
                        ?: error("Unable to copy realtime super-resolution output")
                } finally {
                    decodedOutput.recycle()
                }
            }
        }
    }

    companion object {
        const val TAG = "RealtimeAiSuperResolution"
        const val INPUT_NAME = "image"
        private val _activeBackend = MutableStateFlow<ActiveBackend?>(null)

        val activeBackend: StateFlow<ActiveBackend?> = _activeBackend.asStateFlow()
    }
}
