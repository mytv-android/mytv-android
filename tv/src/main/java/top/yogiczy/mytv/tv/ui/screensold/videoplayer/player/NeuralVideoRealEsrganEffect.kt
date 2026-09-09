package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Media3 Transformer effect for the Real-ESRGAN VOD path.
 *
 * The input frame is read once into a direct RGBA buffer on the Media3 GL thread, inferred by the
 * ncnn backend on a worker thread, and uploaded to a separately allocated output texture. Unlike a
 * plain ByteBufferGlEffect, this program owns the output texture dimensions, so 1080p input can
 * become a real 3840x2160 frame instead of merely receiving an x4 inference that is discarded back
 * into the source-sized texture.
 */
@OptIn(UnstableApi::class)
class NeuralVideoRealEsrganEffect : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        check(!useHdr) { "Real-ESRGAN VOD preprocessing currently accepts SDR input only" }
        return RealEsrganShaderProgram()
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        inputWidth <= 0 || inputHeight <= 0
}

@OptIn(UnstableApi::class)
private class RealEsrganShaderProgram : GlShaderProgram {
    private val executor: ListeningExecutorService = MoreExecutors.listeningDecorator(
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "mytv-realesrgan-vod").apply { isDaemon = true }
        },
    )
    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener =
        GlShaderProgram.ErrorListener { }
    private var errorExecutor = MoreExecutors.directExecutor()
    private var processingFuture: Future<NeuralVideoRgbaFrame>? = null
    private var outputTexture: GlTextureInfo? = null
    private var outputTextureInUse = false
    private var processing = false
    private var pendingEndOfStream = false
    private var released = false

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        this.inputListener = inputListener
        if (!released && !processing && !outputTextureInUse) {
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
        check(!released) { "Real-ESRGAN shader program has been released" }
        check(!processing) { "Real-ESRGAN shader program received input while busy" }
        check(!outputTextureInUse) { "Real-ESRGAN output texture is still in use" }
        if (inputTexture.fboId == androidx.media3.common.C.INDEX_UNSET) {
            fail(VideoFrameProcessingException("Real-ESRGAN requires an input framebuffer"))
            return
        }

        val width = inputTexture.width
        val height = inputTexture.height
        if (width <= 0 || height <= 0) {
            fail(VideoFrameProcessingException("Real-ESRGAN received invalid input dimensions"))
            return
        }
        if (width > MAX_INPUT_WIDTH || height > MAX_INPUT_HEIGHT) {
            fail(
                VideoFrameProcessingException(
                    "Real-ESRGAN VOD input is limited to 1080p to bound x4 model memory",
                ),
            )
            return
        }
        val pixelBuffer = try {
            ByteBuffer.allocateDirect(width * height * 4)
        } catch (error: Throwable) {
            fail(VideoFrameProcessingException(error))
            return
        }

        try {
            GlUtil.focusFramebufferUsingCurrentContext(inputTexture.fboId, width, height)
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
            GLES20.glReadPixels(
                0,
                0,
                width,
                height,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                pixelBuffer,
            )
            GlUtil.checkGlError()
        } catch (error: Throwable) {
            fail(VideoFrameProcessingException(error))
            return
        }

        // The source texture has been copied into pixelBuffer and can immediately return to the
        // upstream frame processor. The model work is independent of that GL texture now.
        inputListener.onInputFrameProcessed(inputTexture)
        processing = true
        val outputSize = cappedOutputSize(width, height)
        processingFuture = executor.submit<NeuralVideoRgbaFrame> {
            val inputFrame = NeuralVideoRgbaFrame(
                width = width,
                height = height,
                pixels = pixelBuffer,
                presentationTimeUs = presentationTimeUs,
            )
            val inferred = NeuralVideoFrameProcessor(
                NeuralVideoEnhancementBackend.REAL_ESRGAN,
            ).processSuperResolution(inputFrame)
                ?: error("Real-ESRGAN failed to process a VOD frame")
            resizeNeuralVideoRgbaFrame(
                inferred,
                outputSize.width,
                outputSize.height,
            )
        }
        try {
            val result = processingFuture?.get()
                ?: error("Real-ESRGAN processing future disappeared")
            processingFuture = null
            onFrameProcessed(glObjectsProvider, presentationTimeUs, result)
        } catch (error: Throwable) {
            processingFuture = null
            onFrameFailed(error)
        }
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        if (this.outputTexture !== outputTexture) return
        try {
            outputTexture.release()
        } catch (error: Throwable) {
            fail(VideoFrameProcessingException(error))
        }
        this.outputTexture = null
        outputTextureInUse = false
        if (pendingEndOfStream && !processing) {
            pendingEndOfStream = false
            outputListener.onCurrentOutputStreamEnded()
        }
        if (!released && !processing) {
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    override fun signalEndOfCurrentInputStream() {
        if (processing || outputTextureInUse) {
            pendingEndOfStream = true
        } else {
            outputListener.onCurrentOutputStreamEnded()
        }
    }

    override fun flush() {
        processingFuture?.cancel(false)
        processingFuture = null
        processing = false
        pendingEndOfStream = false
        outputTexture?.let {
            try {
                it.release()
            } catch (error: Throwable) {
                fail(VideoFrameProcessingException(error))
            }
        }
        outputTexture = null
        outputTextureInUse = false
        inputListener.onFlush()
        if (!released) inputListener.onReadyToAcceptInputFrame()
    }

    override fun release() {
        released = true
        processingFuture?.cancel(false)
        processingFuture = null
        outputTexture?.let {
            try {
                it.release()
            } catch (error: Throwable) {
                errorExecutor.execute {
                    errorListener.onError(VideoFrameProcessingException(error))
                }
            }
        }
        outputTexture = null
        outputTextureInUse = false
        executor.shutdownNow()
    }

    private fun onFrameProcessed(
        glObjectsProvider: GlObjectsProvider,
        presentationTimeUs: Long,
        result: NeuralVideoRgbaFrame,
    ) {
        if (released) return
        try {
            val texture = glObjectsProvider.createBuffersForTexture(
                GlUtil.createTexture(result.width, result.height, false),
                result.width,
                result.height,
            )
            result.pixels.position(0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.texId)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                0,
                0,
                result.width,
                result.height,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                result.pixels,
            )
            GlUtil.checkGlError()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            outputTexture = texture
            outputTextureInUse = true
            processing = false
            processingFuture = null
            outputListener.onOutputFrameAvailable(texture, presentationTimeUs)
            if (pendingEndOfStream) {
                // The downstream owner must release the output texture before the end marker can
                // be delivered; this keeps Transformer from observing an unowned frame.
                return
            }
        } catch (error: Throwable) {
            onFrameFailed(error)
        }
    }

    private fun onFrameFailed(error: Throwable) {
        if (released) return
        processing = false
        processingFuture = null
        fail(VideoFrameProcessingException(error))
        if (!released && !outputTextureInUse) inputListener.onReadyToAcceptInputFrame()
    }

    private fun fail(error: VideoFrameProcessingException) {
        errorExecutor.execute { errorListener.onError(error) }
    }

    private companion object {
        const val MAX_OUTPUT_WIDTH = 3840
        const val MAX_OUTPUT_HEIGHT = 2160
        const val MAX_INPUT_WIDTH = 1920
        const val MAX_INPUT_HEIGHT = 1080

        fun cappedOutputSize(inputWidth: Int, inputHeight: Int): Size {
            val scale = minOf(
                4,
                MAX_OUTPUT_WIDTH / inputWidth,
                MAX_OUTPUT_HEIGHT / inputHeight,
            ).coerceAtLeast(1)
            return Size(inputWidth * scale, inputHeight * scale)
        }
    }
}
