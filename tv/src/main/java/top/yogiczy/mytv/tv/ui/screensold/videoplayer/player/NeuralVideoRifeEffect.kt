package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.C
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Media3 Transformer effect that turns each adjacent input pair into two output timestamps:
 * previous source frame, then the RIFE midpoint. The final source frame is flushed when the input
 * stream ends, producing the usual 2N-1 frame sequence for an N-frame VOD. Inference is submitted
 * to a worker, while the Media3 GL call waits for the result so texture allocation and output
 * callbacks remain on the owning GL thread.
 */
@androidx.media3.common.util.UnstableApi
class NeuralVideoRifeEffect : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        check(!useHdr) { "RIFE VOD preprocessing currently accepts SDR input only" }
        return RifeShaderProgram()
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        inputWidth <= 0 || inputHeight <= 0
}

@androidx.media3.common.util.UnstableApi
private class RifeShaderProgram : GlShaderProgram {
    private data class TimedFrame(
        val frame: NeuralVideoRgbaFrame,
        val presentationTimeUs: Long,
    )

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mytv-rife-vod").apply { isDaemon = true }
    }
    private val pendingOutputFrames = ArrayDeque<TimedFrame>()
    private val outputFramesInUse = Collections.newSetFromMap(
        IdentityHashMap<GlTextureInfo, Boolean>(),
    )
    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener = GlShaderProgram.ErrorListener { }
    private var errorExecutor = java.util.concurrent.Executor { runnable -> runnable.run() }
    private var processingFuture: Future<Pair<NeuralVideoRgbaFrame, NeuralVideoRgbaFrame>>? = null
    private var lastGlObjectsProvider: GlObjectsProvider? = null
    private var previousFrame: NeuralVideoRgbaFrame? = null
    private var processing = false
    private var pendingEndOfStream = false
    private var endMarkerAfterOutputs = false
    private var released = false

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        this.inputListener = inputListener
        if (!released && !processing && outputFramesInUse.isEmpty() && pendingOutputFrames.isEmpty()) {
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
        this.outputListener = outputListener
    }

    override fun setErrorListener(
        executor: java.util.concurrent.Executor,
        errorListener: GlShaderProgram.ErrorListener,
    ) {
        this.errorExecutor = executor
        this.errorListener = errorListener
    }

    override fun queueInputFrame(
        glObjectsProvider: GlObjectsProvider,
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long,
    ) {
        check(!released) { "RIFE shader program has been released" }
        lastGlObjectsProvider = glObjectsProvider
        check(!processing) { "RIFE shader program received input while busy" }
        check(outputFramesInUse.isEmpty() && pendingOutputFrames.isEmpty()) {
            "RIFE shader program received input before output frames were released"
        }
        if (inputTexture.fboId == C.INDEX_UNSET) {
            fail(VideoFrameProcessingException("RIFE requires an input framebuffer"))
            return
        }
        if (inputTexture.width > MAX_INPUT_WIDTH || inputTexture.height > MAX_INPUT_HEIGHT) {
            fail(
                VideoFrameProcessingException(
                    "RIFE VOD input is limited to 1080p to bound model memory",
                ),
            )
            return
        }

        val currentFrame = try {
            readFrame(inputTexture, presentationTimeUs)
        } catch (error: Throwable) {
            fail(VideoFrameProcessingException(error))
            return
        }
        inputListener.onInputFrameProcessed(inputTexture)

        val previous = previousFrame
        if (previous == null) {
            previousFrame = currentFrame
            if (pendingEndOfStream) drainOutputFrames(glObjectsProvider)
            else inputListener.onReadyToAcceptInputFrame()
            return
        }

        processing = true
        processingFuture = executor.submit<Pair<NeuralVideoRgbaFrame, NeuralVideoRgbaFrame>> {
            val interpolated = NeuralVideoFrameProcessor(
                NeuralVideoEnhancementBackend.RIFE,
            ).processPair(previous, currentFrame)
                ?: error("RIFE failed to process a VOD frame pair")
            Pair(interpolated, currentFrame)
        }
        try {
            val result = processingFuture?.get()
                ?: error("RIFE processing future disappeared")
            processingFuture = null
            val (interpolated, current) = result
            pendingOutputFrames.addLast(TimedFrame(previous, previous.presentationTimeUs))
            pendingOutputFrames.addLast(TimedFrame(interpolated, interpolated.presentationTimeUs))
            previousFrame = current
            processing = false
            drainOutputFrames(glObjectsProvider)
        } catch (error: Throwable) {
            processingFuture = null
            onPairFailed(error)
        }
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        if (!outputFramesInUse.remove(outputTexture)) return
        try {
            outputTexture.release()
        } catch (error: Throwable) {
            fail(VideoFrameProcessingException(error))
        }
        drainOutputFrames(lastGlObjectsProvider)
    }

    override fun signalEndOfCurrentInputStream() {
        pendingEndOfStream = true
        drainOutputFrames(lastGlObjectsProvider)
    }

    override fun flush() {
        processingFuture?.cancel(false)
        processingFuture = null
        processing = false
        previousFrame = null
        pendingOutputFrames.clear()
        pendingEndOfStream = false
        endMarkerAfterOutputs = false
        outputFramesInUse.toList().forEach { texture ->
            try {
                texture.release()
            } catch (error: Throwable) {
                fail(VideoFrameProcessingException(error))
            }
        }
        outputFramesInUse.clear()
        inputListener.onFlush()
        if (!released) inputListener.onReadyToAcceptInputFrame()
    }

    override fun release() {
        released = true
        processingFuture?.cancel(false)
        processingFuture = null
        previousFrame = null
        pendingOutputFrames.clear()
        outputFramesInUse.toList().forEach { texture ->
            try {
                texture.release()
            } catch (error: Throwable) {
                errorExecutor.execute {
                    errorListener.onError(VideoFrameProcessingException(error))
                }
            }
        }
        outputFramesInUse.clear()
        executor.shutdownNow()
    }

    private fun onPairFailed(error: Throwable) {
        if (released) return
        processing = false
        processingFuture = null
        fail(VideoFrameProcessingException(error.cause ?: error))
        if (!released) inputListener.onReadyToAcceptInputFrame()
    }

    /** Called only on the Media3 GL thread. */
    private fun drainOutputFrames(glObjectsProvider: GlObjectsProvider?) {
        if (released || processing || outputFramesInUse.isNotEmpty()) return
        val next = if (pendingOutputFrames.isEmpty()) {
            null
        } else {
            pendingOutputFrames.removeFirst()
        }
        if (next != null) {
            if (glObjectsProvider == null) {
                // A callback from releaseOutputFrame normally carries the provider through the
                // previous output. If it is unavailable, keep the frame queued until the next
                // GL callback rather than losing a timestamp.
                pendingOutputFrames.addFirst(next)
                return
            }
            try {
                val texture = uploadFrame(glObjectsProvider, next.frame)
                outputFramesInUse.add(texture)
                outputListener.onOutputFrameAvailable(texture, next.presentationTimeUs)
            } catch (error: Throwable) {
                onPairFailed(error)
            }
            return
        }

        if (pendingEndOfStream) {
            previousFrame?.let { lastFrame ->
                pendingOutputFrames.addLast(TimedFrame(lastFrame, lastFrame.presentationTimeUs))
                previousFrame = null
                pendingEndOfStream = false
                endMarkerAfterOutputs = true
                drainOutputFrames(glObjectsProvider)
                return
            }
            pendingEndOfStream = false
            endMarkerAfterOutputs = true
        }
        if (endMarkerAfterOutputs) {
            endMarkerAfterOutputs = false
            outputListener.onCurrentOutputStreamEnded()
            if (!released) inputListener.onReadyToAcceptInputFrame()
        } else if (!released) {
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    private fun readFrame(
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long,
    ): NeuralVideoRgbaFrame {
        val width = inputTexture.width
        val height = inputTexture.height
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        GlUtil.focusFramebufferUsingCurrentContext(inputTexture.fboId, width, height)
        GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
        GLES20.glReadPixels(
            0,
            0,
            width,
            height,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            pixels,
        )
        GlUtil.checkGlError()
        return NeuralVideoRgbaFrame(width, height, pixels, presentationTimeUs)
    }

    private fun uploadFrame(
        glObjectsProvider: GlObjectsProvider,
        frame: NeuralVideoRgbaFrame,
    ): GlTextureInfo {
        val texture = glObjectsProvider.createBuffersForTexture(
            GlUtil.createTexture(frame.width, frame.height, false),
            frame.width,
            frame.height,
        )
        frame.pixels.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.texId)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexSubImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            0,
            0,
            frame.width,
            frame.height,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            frame.pixels,
        )
        GlUtil.checkGlError()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return texture
    }

    private fun fail(error: VideoFrameProcessingException) {
        errorExecutor.execute { errorListener.onError(error) }
    }

    private companion object {
        const val MAX_INPUT_WIDTH = 1920
        const val MAX_INPUT_HEIGHT = 1080
    }
}
