package com.github.mytv.android.ui.screensold.videoplayer.player

import android.util.Log
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps native inference away from the GLSurfaceView thread.
 *
 * A one-slot policy is used for Real-ESRGAN. RIFE keeps the newest decoded frame as the right
 * endpoint while one inference is running, so the renderer never waits for a model invocation.
 */
internal class RealtimeVulkanFrameProcessor(
    private val onFrameReady: (ByteBuffer, Int, Int, Long, OutputKind) -> Unit,
    private val onError: (Throwable) -> Unit = {},
) : Closeable {
    enum class OutputKind {
        RIFE,
        REAL_ESRGAN,
    }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mytv-realtime-vulkan").apply { isDaemon = true }
    }
    private val closed = AtomicBoolean(false)
    private val inFlight = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val rifeLock = Any()
    private var previousRifeFrame: Frame? = null

    private data class Frame(
        val buffer: ByteBuffer,
        val width: Int,
        val height: Int,
        val timestampNs: Long,
    )

    fun reset() {
        generation.incrementAndGet()
        synchronized(rifeLock) {
            previousRifeFrame = null
        }
    }

    fun submitRife(frame: ByteBuffer, width: Int, height: Int, timestampNs: Long): Boolean {
        if (closed.get()) return false
        val current = copyFrame(frame, width, height, timestampNs)
        val previous: Frame
        synchronized(rifeLock) {
            previous = previousRifeFrame ?: run {
                previousRifeFrame = current
                return false
            }
            previousRifeFrame = current
        }

        if (!inFlight.compareAndSet(false, true)) return false
        val requestGeneration = generation.get()
        return enqueue {
            val output = ByteBuffer
                .allocateDirect(width * height * BYTES_PER_PIXEL)
                .order(ByteOrder.nativeOrder())
            try {
                check(
                    RealtimeVulkanEnhancementRuntimeManager.processRife(
                        previous.buffer,
                        current.buffer,
                        width,
                        height,
                        output,
                    )
                ) { "RIFE Vulkan inference failed" }
                output.position(0)
                if (!closed.get() && requestGeneration == generation.get()) {
                    onFrameReady(output, width, height, timestampNs, OutputKind.RIFE)
                }
            } catch (error: Throwable) {
                if (!closed.get() && requestGeneration == generation.get()) onError(error)
            } finally {
                inFlight.set(false)
            }
        }
    }

    fun submitRealEsrgan(frame: ByteBuffer, width: Int, height: Int, timestampNs: Long): Boolean {
        if (closed.get() || !inFlight.compareAndSet(false, true)) return false
        val input = copyFrame(frame, width, height, timestampNs)
        val requestGeneration = generation.get()
        return enqueue {
            val output = ByteBuffer
                .allocateDirect(width * height * BYTES_PER_PIXEL * 16)
                .order(ByteOrder.nativeOrder())
            try {
                check(
                    RealtimeVulkanEnhancementRuntimeManager.processRealEsrgan(
                        input.buffer,
                        width,
                        height,
                        output,
                    )
                ) { "Real-ESRGAN Vulkan inference failed" }
                output.position(0)
                if (!closed.get() && requestGeneration == generation.get()) {
                    onFrameReady(
                        output,
                        width * REAL_ESRGAN_SCALE,
                        height * REAL_ESRGAN_SCALE,
                        timestampNs,
                        OutputKind.REAL_ESRGAN,
                    )
                }
            } catch (error: Throwable) {
                if (!closed.get() && requestGeneration == generation.get()) onError(error)
            } finally {
                inFlight.set(false)
            }
        }
    }

    private fun enqueue(task: () -> Unit): Boolean {
        return try {
            executor.execute(task)
            true
        } catch (error: Throwable) {
            inFlight.set(false)
            if (!closed.get()) {
                Log.w(TAG, "Unable to queue realtime Vulkan inference", error)
                onError(error)
            }
            false
        }
    }

    private fun copyFrame(frame: ByteBuffer, width: Int, height: Int, timestampNs: Long): Frame {
        val copy = ByteBuffer
            .allocateDirect(width * height * BYTES_PER_PIXEL)
            .order(ByteOrder.nativeOrder())
        val source = frame.duplicate()
        source.position(0)
        source.limit(width * height * BYTES_PER_PIXEL)
        copy.put(source)
        copy.position(0)
        return Frame(copy, width, height, timestampNs)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        generation.incrementAndGet()
        synchronized(rifeLock) {
            previousRifeFrame = null
        }
        executor.shutdownNow()
    }

    private companion object {
        const val TAG = "RealtimeVulkanFrameProcessor"
        const val BYTES_PER_PIXEL = 4
        const val REAL_ESRGAN_SCALE = 4
    }
}
