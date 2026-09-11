package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.extensions.OrtxPackage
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
    }

    private fun getOrCreateSession(modelFile: File): OrtSession {
        val currentSession = session
        if (currentSession != null && sessionPath == modelFile.absolutePath) {
            return currentSession
        }

        currentSession?.close()
        val options = OrtSession.SessionOptions()
        options.registerCustomOpLibrary(OrtxPackage.getLibraryPath())
        return environment.createSession(modelFile.absolutePath, options).also {
            session = it
            sessionPath = modelFile.absolutePath
        }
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

    private companion object {
        const val INPUT_NAME = "image"
    }
}
