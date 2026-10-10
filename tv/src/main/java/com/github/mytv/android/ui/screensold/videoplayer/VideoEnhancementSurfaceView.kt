package com.github.mytv.android.ui.screensold.videoplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.GLSurfaceView
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.view.Surface
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeAiSuperResolution
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanFrameProcessor
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.utils.Configs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A shared GL output path for Media3, IJK and VLC.
 *
 * The player writes decoded frames into [inputSurface]. The renderer samples that external
 * texture and draws the processed frame to GLSurfaceView's output surface. The currently
 * runnable modes are AMD FSR 1 EASU/RCAS spatial upscaling, SGSR1's mobile spatial path,
 * SGSR2 and Arm ASR current/history fallbacks, Anime4K's lightweight DoG line-deblur shader,
 * an optional asynchronous ONNX model, and a low-latency blend between adjacent decoded frames.
 * All enhancement modes run after decoding and before the frame reaches the display surface.
 */
class VideoEnhancementSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {
    private val renderer = EnhancementRenderer()

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setPreserveEGLContextOnPause(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setEnhancementModes(
        superResolution: Configs.VideoPlayerSuperResolutionMode,
        frameInterpolation: Configs.VideoPlayerFrameInterpolationMode,
        interpolationTargetFps: Configs.VideoPlayerInterpolationTargetFps =
            Configs.VideoPlayerInterpolationTargetFps.AUTO,
    ) {
        renderer.setEnhancementModes(superResolution, frameInterpolation, interpolationTargetFps)
        post { renderer.applyOutputFrameRateHint() }
        requestRender()
    }

    fun setVideoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        renderer.sourceWidth = width
        renderer.sourceHeight = height
        queueEvent { renderer.applySourceSize() }
    }

    fun setInputSurfaceListener(listener: ((Surface?) -> Unit)?) {
        renderer.inputSurfaceListener = listener
        val callback = listener ?: return
        val currentSurface = renderer.currentSurface ?: return
        post { callback(currentSurface) }
    }

    fun setOutputSizeListener(listener: ((Int, Int) -> Unit)?) {
        renderer.outputSizeListener = listener
        val callback = listener ?: return
        val width = renderer.outputWidth
        val height = renderer.outputHeight
        if (width > 0 && height > 0) post { callback(width, height) }
    }

    override fun onDetachedFromWindow() {
        renderer.inputSurfaceListener?.let { listener ->
            post { listener(null) }
        }
        queueEvent { renderer.releaseInputSurface() }
        super.onDetachedFromWindow()
    }

    private data class PendingAiFrame(
        val bitmap: Bitmap,
        val timestampNs: Long,
    )

    private data class PendingNativeFrame(
        val buffer: ByteBuffer,
        val width: Int,
        val height: Int,
        val timestampNs: Long,
        val kind: RealtimeVulkanFrameProcessor.OutputKind,
    )

    private inner class EnhancementRenderer : GLSurfaceView.Renderer {
        @Volatile
        var inputSurfaceListener: ((Surface?) -> Unit)? = null

        @Volatile
        var outputSizeListener: ((Int, Int) -> Unit)? = null

        @Volatile
        var superResolutionMode = Configs.VideoPlayerSuperResolutionMode.OFF

        @Volatile
        var frameInterpolationMode = Configs.VideoPlayerFrameInterpolationMode.OFF

        @Volatile
        var interpolationTargetFps = Configs.VideoPlayerInterpolationTargetFps.AUTO

        fun setEnhancementModes(
            superResolution: Configs.VideoPlayerSuperResolutionMode,
            frameInterpolation: Configs.VideoPlayerFrameInterpolationMode,
            targetFps: Configs.VideoPlayerInterpolationTargetFps,
        ) {
            val wasAiMode = superResolutionMode == Configs.VideoPlayerSuperResolutionMode.AI_LITE
            val wasSuperResolutionMode = superResolutionMode
            val wasInterpolationMode = frameInterpolationMode
            val wasTargetFps = interpolationTargetFps
            superResolutionMode = superResolution
            frameInterpolationMode = frameInterpolation
            interpolationTargetFps = targetFps
            if (superResolution == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN) {
                RealtimeVulkanEnhancementRuntimeManager.requestDownload(
                    RealtimeVulkanRuntimeKind.REAL_ESRGAN,
                )
            }
            if (frameInterpolation == Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN) {
                RealtimeVulkanEnhancementRuntimeManager.requestDownload(
                    RealtimeVulkanRuntimeKind.RIFE,
                )
            }
            val isAiMode = superResolution == Configs.VideoPlayerSuperResolutionMode.AI_LITE
            if (wasAiMode != isAiMode) {
                aiEngine?.reset()
            }
            if (wasInterpolationMode != frameInterpolationMode ||
                wasTargetFps != targetFps ||
                wasSuperResolutionMode != superResolution
            ) {
                hasPreviousFrame = false
                hasAiPreviousFrame = false
                hasFsrEasuOutput = false
                blendStartNs = 0L
            }
            if (wasInterpolationMode != frameInterpolationMode ||
                wasAiMode != isAiMode ||
                wasSuperResolutionMode != superResolution
            ) {
                nativeRifeProcessor?.reset()
                nativeEsrganProcessor?.reset()
                clearPendingNativeFrame()
                hasNativeOutput = false
                nativeOutputKind = null
            }
        }

        @Volatile
        var sourceWidth = 0

        @Volatile
        var sourceHeight = 0

        @Volatile
        var outputWidth = 0

        @Volatile
        var outputHeight = 0

        @Volatile
        var currentSurface: Surface? = null

        private val frameAvailable = AtomicBoolean(false)
        private val vertexBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(QUAD_DATA.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(QUAD_DATA)
                position(0)
            }
        private val currentTransform = FloatArray(16)

        private var surfaceTexture: SurfaceTexture? = null
        private var externalTexture = 0
        private var previousTexture = 0
        private var frameBuffer = 0
        private var copyProgram = 0
        private var textureCopyProgram = 0
        private var processedTextureCopyProgram = 0
        private var fsrEasuProgram = 0
        private var mobileGpuProgram = 0
        private var renderProgram = 0
        private var hasCurrentFrame = false
        private var hasPreviousFrame = false
        private var previousFrameTimestampNs = 0L
        private var currentFrameTimestampNs = 0L
        private var blendStartNs = 0L
        private var blendDurationNs = DEFAULT_FRAME_INTERVAL_NS
        private var allocatedWidth = 0
        private var allocatedHeight = 0

        private var fsrEasuTexture = 0
        private var fsrEasuFrameBuffer = 0
        private var fsrEasuWidth = 0
        private var fsrEasuHeight = 0
        private var hasFsrEasuOutput = false

        private var aiCaptureTexture = 0
        private var aiCaptureFrameBuffer = 0
        private var aiCaptureWidth = 0
        private var aiCaptureHeight = 0
        private var aiReadBuffer: ByteBuffer? = null
        private var aiOutputTexture = 0
        private var aiOutputWidth = 0
        private var aiOutputHeight = 0
        private var hasAiOutput = false
        private var hasAiPreviousFrame = false
        private var aiOutputReceivedNs = 0L
        private var lastAiCaptureNs = 0L
        @Volatile
        private var aiRetryAfterNs = 0L
        private var aiModeWasEnabled = false
        private var aiEngine: RealtimeAiSuperResolution? = null
        private val pendingAiFrameLock = Any()
        private var pendingAiFrame: PendingAiFrame? = null

        private var nativeCaptureTexture = 0
        private var nativeCaptureFrameBuffer = 0
        private var nativeCaptureWidth = 0
        private var nativeCaptureHeight = 0
        private var nativeReadBuffer: ByteBuffer? = null
        private var nativeOutputTexture = 0
        private var nativeOutputWidth = 0
        private var nativeOutputHeight = 0
        private var nativeOutputKind: RealtimeVulkanFrameProcessor.OutputKind? = null
        private var hasNativeOutput = false
        private var nativeOutputReceivedNs = 0L
        private var lastNativeCaptureNs = 0L
        private var nativeModeWasEnabled = false
        private var nativeRifeProcessor: RealtimeVulkanFrameProcessor? = null
        private var nativeEsrganProcessor: RealtimeVulkanFrameProcessor? = null
        private val pendingNativeFrameLock = Any()
        private var pendingNativeFrame: PendingNativeFrame? = null

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            inputSurfaceListener?.invoke(null)
            releaseInputSurface()
            deleteGlResources()

            externalTexture = createExternalTexture()
            copyProgram = createProgram(VERTEX_SHADER, COPY_FRAGMENT_SHADER)
            textureCopyProgram = createProgram(VERTEX_SHADER, TEXTURE_COPY_FRAGMENT_SHADER)
            processedTextureCopyProgram = createProgram(
                VERTEX_SHADER,
                PROCESSED_TEXTURE_COPY_FRAGMENT_SHADER,
            )
            fsrEasuProgram = createProgram(VERTEX_SHADER, Fsr1Shaders.EASU_FRAGMENT_SHADER)
            mobileGpuProgram = createProgram(
                VERTEX_SHADER,
                MobileGpuShaders.SGSR_FRAGMENT_SHADER,
            )
            renderProgram = createProgram(VERTEX_SHADER, RENDER_FRAGMENT_SHADER)

            val createdTexture = SurfaceTexture(externalTexture)
            createdTexture.setOnFrameAvailableListener {
                frameAvailable.set(true)
                requestRender()
            }
            surfaceTexture = createdTexture
            val createdSurface = Surface(createdTexture)
            currentSurface = createdSurface
            applySourceSize()
            applyOutputFrameRateHint()
            inputSurfaceListener?.invoke(createdSurface)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            outputWidth = width
            outputHeight = height
            allocatedWidth = 0
            allocatedHeight = 0
            hasAiPreviousFrame = false
            hasFsrEasuOutput = false
            GLES20.glViewport(0, 0, width, height)
            applyOutputFrameRateHint()
            outputSizeListener?.invoke(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val texture = surfaceTexture
            if (texture == null || outputWidth <= 0 || outputHeight <= 0) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }

            ensurePreviousTexture()
            updateAiModeState()
            updateNativeModeState()
            uploadPendingAiFrame()
            uploadPendingNativeFrame()
            if (frameAvailable.compareAndSet(true, false)) {
                val frameInterpolationEnabled =
                    shaderFrameInterpolationMode() ==
                        Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
                val aiMode = superResolutionMode == Configs.VideoPlayerSuperResolutionMode.AI_LITE
                val temporalSuperResolutionEnabled = !isNativeOutputActive() &&
                    isTemporalMobileGpuShaderMode(shaderSuperResolutionMode())
                if (!aiMode && hasCurrentFrame && previousTexture != 0 &&
                    (frameInterpolationEnabled || temporalSuperResolutionEnabled)
                ) {
                    copyCurrentFrame()
                    if (frameInterpolationEnabled) {
                        hasPreviousFrame = true
                        previousFrameTimestampNs = currentFrameTimestampNs
                    }
                } else if (!frameInterpolationEnabled) {
                    hasPreviousFrame = false
                }

                texture.updateTexImage()
                texture.getTransformMatrix(currentTransform)
                currentFrameTimestampNs = texture.timestamp
                val observedInterval = currentFrameTimestampNs - previousFrameTimestampNs
                val continuousFrameSequence =
                    observedInterval in MIN_FRAME_INTERVAL_NS..MAX_FRAME_INTERVAL_NS
                blendDurationNs = if (continuousFrameSequence) {
                    observedInterval
                } else {
                    configuredFrameIntervalNs()
                }
                if (!continuousFrameSequence) {
                    hasPreviousFrame = false
                }
                blendStartNs = System.nanoTime()
                hasCurrentFrame = true

                if (aiMode) {
                    captureAiFrame()
                }
                captureNativeFrame()
            }

            if (!hasCurrentFrame) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }

            drawCurrentFrame()
        }

        fun applySourceSize() {
            val texture = surfaceTexture ?: return
            if (sourceWidth > 0 && sourceHeight > 0) {
                texture.setDefaultBufferSize(sourceWidth, sourceHeight)
            }
        }

        fun applyOutputFrameRateHint() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val outputSurface = holder.surface.takeIf { it.isValid } ?: return
            val frameRate = if (
                shaderFrameInterpolationMode() != Configs.VideoPlayerFrameInterpolationMode.OFF
            ) {
                interpolationTargetFps.fps
            } else {
                0f
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    outputSurface.setFrameRate(
                        frameRate,
                        Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                        Surface.CHANGE_FRAME_RATE_ALWAYS,
                    )
                } else {
                    outputSurface.setFrameRate(
                        frameRate,
                        Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    )
                }
            } catch (error: Exception) {
                Log.w(TAG, "Unable to set enhancement output frame rate: $frameRate", error)
            }
        }

        fun releaseInputSurface() {
            aiEngine?.close()
            aiEngine = null
            nativeRifeProcessor?.close()
            nativeRifeProcessor = null
            nativeEsrganProcessor?.close()
            nativeEsrganProcessor = null
            clearPendingAiFrame()
            clearPendingNativeFrame()
            currentSurface?.release()
            currentSurface = null
            surfaceTexture?.release()
            surfaceTexture = null
            frameAvailable.set(false)
            hasCurrentFrame = false
            hasPreviousFrame = false
            hasAiOutput = false
            hasAiPreviousFrame = false
            hasNativeOutput = false
            nativeOutputKind = null
            aiModeWasEnabled = false
            nativeModeWasEnabled = false
        }

        private fun updateAiModeState() {
            val aiModeEnabled = superResolutionMode == Configs.VideoPlayerSuperResolutionMode.AI_LITE
            if (aiModeEnabled == aiModeWasEnabled) return

            aiModeWasEnabled = aiModeEnabled
            aiEngine?.reset()
            clearPendingAiFrame()
            hasAiOutput = false
            hasAiPreviousFrame = false
            hasPreviousFrame = false
            lastAiCaptureNs = 0L
            aiRetryAfterNs = 0L
        }

        private fun ensureAiEngine(): RealtimeAiSuperResolution {
            return aiEngine ?: RealtimeAiSuperResolution(
                onFrameReady = { bitmap, timestampNs ->
                    synchronized(pendingAiFrameLock) {
                        pendingAiFrame?.bitmap?.recycle()
                        pendingAiFrame = PendingAiFrame(bitmap, timestampNs)
                    }
                    requestRender()
                },
                onError = { error ->
                    aiRetryAfterNs = System.nanoTime() + AI_RETRY_DELAY_NS
                    Log.w(TAG, "Realtime AI super-resolution is unavailable", error)
                },
            ).also { aiEngine = it }
        }

        private fun clearPendingAiFrame() {
            synchronized(pendingAiFrameLock) {
                pendingAiFrame?.bitmap?.recycle()
                pendingAiFrame = null
            }
        }

        private fun updateNativeModeState() {
            val rifeEnabled = frameInterpolationMode ==
                Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN &&
                RealtimeVulkanEnhancementRuntimeManager.isReady(RealtimeVulkanRuntimeKind.RIFE)
            val esrganEnabled = superResolutionMode ==
                Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN &&
                RealtimeVulkanEnhancementRuntimeManager.isReady(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
            val nativeEnabled = rifeEnabled || esrganEnabled

            if (rifeEnabled && nativeRifeProcessor == null) {
                nativeRifeProcessor = RealtimeVulkanFrameProcessor(
                    onFrameReady = { buffer, width, height, timestampNs, kind ->
                        synchronized(pendingNativeFrameLock) {
                            pendingNativeFrame = PendingNativeFrame(
                                buffer,
                                width,
                                height,
                                timestampNs,
                                kind,
                            )
                        }
                        this@VideoEnhancementSurfaceView.requestRender()
                    },
                    onError = { error ->
                        Log.w(TAG, "RIFE Vulkan frame processing failed", error)
                    },
                )
            } else if (!rifeEnabled) {
                nativeRifeProcessor?.reset()
            }

            if (esrganEnabled && nativeEsrganProcessor == null) {
                nativeEsrganProcessor = RealtimeVulkanFrameProcessor(
                    onFrameReady = { buffer, width, height, timestampNs, kind ->
                        synchronized(pendingNativeFrameLock) {
                            pendingNativeFrame = PendingNativeFrame(
                                buffer,
                                width,
                                height,
                                timestampNs,
                                kind,
                            )
                        }
                        this@VideoEnhancementSurfaceView.requestRender()
                    },
                    onError = { error ->
                        Log.w(TAG, "Real-ESRGAN Vulkan frame processing failed", error)
                    },
                )
            } else if (!esrganEnabled) {
                nativeEsrganProcessor?.reset()
            }

            if (!nativeEnabled && nativeModeWasEnabled) {
                clearPendingNativeFrame()
                hasNativeOutput = false
                nativeOutputKind = null
            }
            nativeModeWasEnabled = nativeEnabled
        }

        private fun clearPendingNativeFrame() {
            synchronized(pendingNativeFrameLock) {
                pendingNativeFrame = null
            }
        }

        private fun uploadPendingNativeFrame() {
            val pending = synchronized(pendingNativeFrameLock) {
                pendingNativeFrame.also { pendingNativeFrame = null }
            } ?: return

            val selectedKind = when {
                superResolutionMode == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN ->
                    RealtimeVulkanFrameProcessor.OutputKind.REAL_ESRGAN
                frameInterpolationMode == Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN ->
                    RealtimeVulkanFrameProcessor.OutputKind.RIFE
                else -> null
            }
            if (selectedKind != pending.kind) return

            if (nativeOutputTexture == 0 || nativeOutputWidth != pending.width ||
                nativeOutputHeight != pending.height
            ) {
                if (nativeOutputTexture != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(nativeOutputTexture), 0)
                }
                nativeOutputTexture = createTexture2d(pending.width, pending.height)
                nativeOutputWidth = pending.width
                nativeOutputHeight = pending.height
            }

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, nativeOutputTexture)
            pending.buffer.position(0)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                pending.width,
                pending.height,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                pending.buffer,
            )
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            hasNativeOutput = true
            nativeOutputKind = pending.kind
            nativeOutputReceivedNs = System.nanoTime()
            blendStartNs = nativeOutputReceivedNs
            blendDurationNs = DEFAULT_FRAME_INTERVAL_NS
        }

        private fun captureNativeFrame() {
            val rifeEnabled = frameInterpolationMode ==
                Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN &&
                RealtimeVulkanEnhancementRuntimeManager.isReady(RealtimeVulkanRuntimeKind.RIFE)
            val esrganEnabled = superResolutionMode ==
                Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN &&
                RealtimeVulkanEnhancementRuntimeManager.isReady(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
            if (!rifeEnabled && !esrganEnabled) return

            val nowNs = System.nanoTime()
            if (nowNs - lastNativeCaptureNs < NATIVE_CAPTURE_INTERVAL_NS) return
            val (width, height) = nativeCaptureDimensions()
            ensureNativeCaptureResources(width, height)
            val readBuffer = nativeReadBuffer ?: return

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, nativeCaptureFrameBuffer)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(copyProgram)
            bindQuad(copyProgram)
            bindExternalTexture(copyProgram, "uTexture", externalTexture, 0)
            setMatrix(copyProgram, "uTexMatrix", currentTransform)
            drawQuad()
            readBuffer.position(0)
            GLES20.glReadPixels(
                0,
                0,
                width,
                height,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                readBuffer,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            lastNativeCaptureNs = nowNs

            if (rifeEnabled) {
                nativeRifeProcessor?.submitRife(readBuffer, width, height, currentFrameTimestampNs)
            }
            if (esrganEnabled) {
                nativeEsrganProcessor?.submitRealEsrgan(
                    readBuffer,
                    width,
                    height,
                    currentFrameTimestampNs,
                )
            }
        }

        private fun nativeCaptureDimensions(): Pair<Int, Int> {
            val inputWidth = if (sourceWidth > 0) sourceWidth else outputWidth
            val inputHeight = if (sourceHeight > 0) sourceHeight else outputHeight
            val scale = min(
                1f,
                min(
                    NATIVE_MAX_INPUT_WIDTH.toFloat() / max(1, inputWidth),
                    NATIVE_MAX_INPUT_HEIGHT.toFloat() / max(1, inputHeight),
                ),
            )
            return Pair(
                max(1, (inputWidth * scale).roundToInt()),
                max(1, (inputHeight * scale).roundToInt()),
            )
        }

        private fun ensureNativeCaptureResources(width: Int, height: Int) {
            if (nativeCaptureTexture != 0 && nativeCaptureWidth == width &&
                nativeCaptureHeight == height
            ) return

            if (nativeCaptureTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(nativeCaptureTexture), 0)
            }
            if (nativeCaptureFrameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(nativeCaptureFrameBuffer), 0)
            }
            nativeCaptureTexture = createTexture2d(width, height)
            nativeCaptureFrameBuffer = createFrameBuffer(nativeCaptureTexture)
            nativeCaptureWidth = width
            nativeCaptureHeight = height
            nativeReadBuffer = ByteBuffer
                .allocateDirect(width * height * BYTES_PER_PIXEL)
                .order(ByteOrder.nativeOrder())
        }

        private fun uploadPendingAiFrame() {
            val pending = synchronized(pendingAiFrameLock) {
                pendingAiFrame.also { pendingAiFrame = null }
            } ?: return

            if (superResolutionMode != Configs.VideoPlayerSuperResolutionMode.AI_LITE) {
                pending.bitmap.recycle()
                return
            }

            if (aiOutputTexture == 0 || aiOutputWidth != pending.bitmap.width ||
                aiOutputHeight != pending.bitmap.height
            ) {
                if (aiOutputTexture != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(aiOutputTexture), 0)
                }
                aiOutputTexture = createTexture2d(pending.bitmap.width, pending.bitmap.height)
                aiOutputWidth = pending.bitmap.width
                aiOutputHeight = pending.bitmap.height
            }

            val previousAiOutputIsFresh = hasAiOutput &&
                System.nanoTime() - aiOutputReceivedNs <= AI_OUTPUT_MAX_AGE_NS
            if (previousAiOutputIsFresh && previousTexture != 0 && textureCopyProgram != 0) {
                copyAiOutputToPrevious()
                hasAiPreviousFrame = true
            } else {
                hasAiPreviousFrame = false
            }

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, aiOutputTexture)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, pending.bitmap, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            pending.bitmap.recycle()
            hasAiOutput = true
            aiOutputReceivedNs = System.nanoTime()
            blendStartNs = aiOutputReceivedNs
            blendDurationNs = DEFAULT_FRAME_INTERVAL_NS
        }

        private fun copyAiOutputToPrevious() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameBuffer)
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            GLES20.glUseProgram(textureCopyProgram)
            bindQuad(textureCopyProgram)
            bindTexture2d(textureCopyProgram, "uTexture", aiOutputTexture, 0)
            drawQuad()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }

        private fun captureAiFrame() {
            val nowNs = System.nanoTime()
            if (nowNs < aiRetryAfterNs || nowNs - lastAiCaptureNs < AI_CAPTURE_INTERVAL_NS) {
                return
            }

            val engine = ensureAiEngine()
            if (!engine.canAccept()) return

            val (width, height) = aiCaptureDimensions()
            ensureAiCaptureResources(width, height)
            val readBuffer = aiReadBuffer ?: return

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, aiCaptureFrameBuffer)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(copyProgram)
            bindQuad(copyProgram)
            bindExternalTexture(copyProgram, "uTexture", externalTexture, 0)
            setMatrix(copyProgram, "uTexMatrix", currentTransform)
            drawQuad()
            readBuffer.position(0)
            GLES20.glReadPixels(
                0,
                0,
                width,
                height,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                readBuffer,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

            lastAiCaptureNs = nowNs
            engine.submit(readBufferToBitmap(readBuffer, width, height), currentFrameTimestampNs)
        }

        private fun aiCaptureDimensions(): Pair<Int, Int> {
            val inputWidth = if (sourceWidth > 0) sourceWidth else outputWidth
            val inputHeight = if (sourceHeight > 0) sourceHeight else outputHeight
            return Pair(
                max(1, inputWidth),
                max(1, inputHeight),
            )
        }

        private fun ensureAiCaptureResources(width: Int, height: Int) {
            if (aiCaptureTexture != 0 && aiCaptureWidth == width && aiCaptureHeight == height) {
                return
            }

            if (aiCaptureTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(aiCaptureTexture), 0)
            }
            if (aiCaptureFrameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(aiCaptureFrameBuffer), 0)
            }
            aiCaptureTexture = createTexture2d(width, height)
            aiCaptureFrameBuffer = createFrameBuffer(aiCaptureTexture)
            aiCaptureWidth = width
            aiCaptureHeight = height
            aiReadBuffer = ByteBuffer
                .allocateDirect(width * height * BYTES_PER_PIXEL)
                .order(ByteOrder.nativeOrder())
        }

        private fun readBufferToBitmap(buffer: ByteBuffer, width: Int, height: Int): Bitmap {
            buffer.position(0)
            val captured = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            captured.copyPixelsFromBuffer(buffer)
            buffer.position(0)
            val flipMatrix = Matrix().apply {
                setScale(1f, -1f, width / 2f, height / 2f)
            }
            val upright = Bitmap.createBitmap(
                captured,
                0,
                0,
                width,
                height,
                flipMatrix,
                true,
            )
            captured.recycle()
            return upright
        }

        private fun ensurePreviousTexture() {
            if (allocatedWidth == outputWidth && allocatedHeight == outputHeight && previousTexture != 0) {
                return
            }

            if (previousTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(previousTexture), 0)
                previousTexture = 0
            }
            if (frameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(frameBuffer), 0)
                frameBuffer = 0
            }

            previousTexture = createTexture2d(outputWidth, outputHeight)
            frameBuffer = createFrameBuffer(previousTexture)
            allocatedWidth = outputWidth
            allocatedHeight = outputHeight
            hasPreviousFrame = false
        }

        private fun copyCurrentFrame() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameBuffer)
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            val useProcessedOutput = !isNativeOutputActive() &&
                isProcessedShaderMode(shaderSuperResolutionMode()) &&
                hasFsrEasuOutput && fsrEasuTexture != 0
            val program = if (useProcessedOutput) processedTextureCopyProgram else copyProgram
            GLES20.glUseProgram(program)
            bindQuad(program)
            if (useProcessedOutput) {
                bindTexture2d(program, "uTexture", fsrEasuTexture, 0)
            } else {
                bindExternalTexture(program, "uTexture", externalTexture, 0)
                setMatrix(program, "uTexMatrix", currentTransform)
            }
            drawQuad()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }

        private fun drawCurrentFrame() {
            val nativeOutputActive = isNativeOutputActive()
            val shaderSuperResolution = if (nativeOutputActive) {
                Configs.VideoPlayerSuperResolutionMode.OFF
            } else {
                shaderSuperResolutionMode()
            }
            val fsrOutputActive = !nativeOutputActive &&
                shaderSuperResolution == Configs.VideoPlayerSuperResolutionMode.GPU_FSR
            val mobileGpuOutputActive = !nativeOutputActive &&
                isMobileGpuShaderMode(shaderSuperResolution)
            if (fsrOutputActive) {
                drawFsrEasuPass()
            } else if (mobileGpuOutputActive) {
                drawMobileGpuPass(shaderSuperResolution)
            } else {
                hasFsrEasuOutput = false
            }

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            GLES20.glUseProgram(renderProgram)
            bindQuad(renderProgram)
            bindExternalTexture(renderProgram, "uCurrentTexture", externalTexture, 0)
            bindTexture2d(renderProgram, "uPreviousTexture", previousTexture, 1)
            bindTexture2d(renderProgram, "uAiTexture", aiOutputTexture, 2)
            bindTexture2d(renderProgram, "uNativeTexture", nativeOutputTexture, 3)
            bindTexture2d(renderProgram, "uFsrTexture", fsrEasuTexture, 4)
            setMatrix(renderProgram, "uTexMatrix", currentTransform)

            val nativeInterpolationActive = nativeOutputActive &&
                nativeOutputKind == RealtimeVulkanFrameProcessor.OutputKind.RIFE
            val frameInterpolationEnabled = !nativeInterpolationActive &&
                shaderFrameInterpolationMode() == Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
            val aiOutputActive = !nativeOutputActive &&
                superResolutionMode == Configs.VideoPlayerSuperResolutionMode.AI_LITE &&
                hasAiOutput && System.nanoTime() - aiOutputReceivedNs <= AI_OUTPUT_MAX_AGE_NS
            val hasInterpolationFrame = if (aiOutputActive) {
                hasAiPreviousFrame
            } else {
                hasPreviousFrame
            }
            val blend = if (frameInterpolationEnabled && hasInterpolationFrame) {
                ((System.nanoTime() - blendStartNs).toFloat() / blendDurationNs)
                    .coerceIn(0f, 1f)
            } else {
                1f
            }
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uHasPrevious"),
                if (frameInterpolationEnabled && hasInterpolationFrame) 1 else 0,
            )
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(renderProgram, "uBlend"),
                blend,
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uUseAi"),
                if (aiOutputActive) 1 else 0,
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uUseNative"),
                if (nativeOutputActive) 1 else 0,
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uNativeInterpolation"),
                if (nativeInterpolationActive) 1 else 0,
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uAnime4K"),
                if (shaderSuperResolution == Configs.VideoPlayerSuperResolutionMode.ANIME4K) 1 else 0,
            )
            val processedOutputReady =
                (fsrOutputActive || mobileGpuOutputActive) && hasFsrEasuOutput
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uUseProcessed"),
                if (processedOutputReady) 1 else 0,
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uUseFsr"),
                if (fsrOutputActive && hasFsrEasuOutput) 1 else 0,
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(renderProgram, "uTexelSize"),
                1f / max(1, if (sourceWidth > 0) sourceWidth else outputWidth),
                1f / max(1, if (sourceHeight > 0) sourceHeight else outputHeight),
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(renderProgram, "uFsrTexelSize"),
                1f / max(1, outputWidth),
                1f / max(1, outputHeight),
            )
            drawQuad()
        }

        private fun drawFsrEasuPass() {
            if (outputWidth <= 0 || outputHeight <= 0 || fsrEasuProgram == 0) {
                hasFsrEasuOutput = false
                return
            }

            val inputWidth = max(1, if (sourceWidth > 0) sourceWidth else outputWidth)
            val inputHeight = max(1, if (sourceHeight > 0) sourceHeight else outputHeight)
            ensureFsrEasuResources(outputWidth, outputHeight)
            if (fsrEasuTexture == 0 || fsrEasuFrameBuffer == 0) {
                hasFsrEasuOutput = false
                return
            }

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fsrEasuFrameBuffer)
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            GLES20.glUseProgram(fsrEasuProgram)
            bindQuad(fsrEasuProgram)
            bindExternalTexture(fsrEasuProgram, "uInputTexture", externalTexture, 0)
            setMatrix(fsrEasuProgram, "uTexMatrix", currentTransform)
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(fsrEasuProgram, "uInputSize"),
                inputWidth.toFloat(),
                inputHeight.toFloat(),
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(fsrEasuProgram, "uOutputSize"),
                outputWidth.toFloat(),
                outputHeight.toFloat(),
            )
            drawQuad()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            hasFsrEasuOutput = true
        }

        private fun drawMobileGpuPass(mode: Configs.VideoPlayerSuperResolutionMode) {
            if (outputWidth <= 0 || outputHeight <= 0 || mobileGpuProgram == 0) {
                hasFsrEasuOutput = false
                return
            }

            val inputWidth = max(1, if (sourceWidth > 0) sourceWidth else outputWidth)
            val inputHeight = max(1, if (sourceHeight > 0) sourceHeight else outputHeight)
            val hasHistory = hasFsrEasuOutput && previousTexture != 0
            ensureFsrEasuResources(outputWidth, outputHeight)
            if (fsrEasuTexture == 0 || fsrEasuFrameBuffer == 0) {
                hasFsrEasuOutput = false
                return
            }

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fsrEasuFrameBuffer)
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            GLES20.glUseProgram(mobileGpuProgram)
            bindQuad(mobileGpuProgram)
            bindExternalTexture(mobileGpuProgram, "uInputTexture", externalTexture, 0)
            bindTexture2d(mobileGpuProgram, "uHistoryTexture", previousTexture, 1)
            setMatrix(mobileGpuProgram, "uTexMatrix", currentTransform)
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(mobileGpuProgram, "uInputSize"),
                inputWidth.toFloat(),
                inputHeight.toFloat(),
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(mobileGpuProgram, "uOutputSize"),
                outputWidth.toFloat(),
                outputHeight.toFloat(),
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(mobileGpuProgram, "uMode"),
                mobileGpuShaderMode(mode),
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(mobileGpuProgram, "uHasHistory"),
                if (hasHistory && mode != Configs.VideoPlayerSuperResolutionMode.SGSR1) 1 else 0,
            )
            drawQuad()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            hasFsrEasuOutput = true
        }

        private fun ensureFsrEasuResources(width: Int, height: Int) {
            if (fsrEasuTexture != 0 && fsrEasuWidth == width && fsrEasuHeight == height) {
                return
            }

            if (fsrEasuTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(fsrEasuTexture), 0)
            }
            if (fsrEasuFrameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(fsrEasuFrameBuffer), 0)
            }
            fsrEasuTexture = createTexture2d(width, height)
            fsrEasuFrameBuffer = createFrameBuffer(fsrEasuTexture)
            fsrEasuWidth = width
            fsrEasuHeight = height
            hasFsrEasuOutput = false
        }

        private fun isNativeOutputActive(): Boolean {
            if (!hasNativeOutput || nativeOutputKind == null) return false
            if (System.nanoTime() - nativeOutputReceivedNs > NATIVE_OUTPUT_MAX_AGE_NS) {
                hasNativeOutput = false
                return false
            }
            return when (nativeOutputKind) {
                RealtimeVulkanFrameProcessor.OutputKind.RIFE ->
                    frameInterpolationMode == Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN
                RealtimeVulkanFrameProcessor.OutputKind.REAL_ESRGAN ->
                    superResolutionMode == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN
                null -> false
            }
        }

        private fun shaderSuperResolutionMode(): Configs.VideoPlayerSuperResolutionMode {
            return when (superResolutionMode) {
                // The GLES surface uses the native output texture when a Vulkan result is ready.
                // During runtime download or model warm-up, keep a runnable GPU path visible.
                Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN ->
                    Configs.VideoPlayerSuperResolutionMode.GPU_FSR
                else -> superResolutionMode
            }
        }

        private fun isMobileGpuShaderMode(
            mode: Configs.VideoPlayerSuperResolutionMode,
        ): Boolean {
            return mode == Configs.VideoPlayerSuperResolutionMode.SGSR1 ||
                mode == Configs.VideoPlayerSuperResolutionMode.SGSR2 ||
                mode == Configs.VideoPlayerSuperResolutionMode.ARM_ASR
        }

        private fun isTemporalMobileGpuShaderMode(
            mode: Configs.VideoPlayerSuperResolutionMode,
        ): Boolean {
            return mode == Configs.VideoPlayerSuperResolutionMode.SGSR2 ||
                mode == Configs.VideoPlayerSuperResolutionMode.ARM_ASR
        }

        private fun isProcessedShaderMode(
            mode: Configs.VideoPlayerSuperResolutionMode,
        ): Boolean {
            return mode == Configs.VideoPlayerSuperResolutionMode.GPU_FSR ||
                isMobileGpuShaderMode(mode)
        }

        private fun mobileGpuShaderMode(
            mode: Configs.VideoPlayerSuperResolutionMode,
        ): Int {
            return when (mode) {
                Configs.VideoPlayerSuperResolutionMode.SGSR1 -> 1
                Configs.VideoPlayerSuperResolutionMode.SGSR2 -> 2
                Configs.VideoPlayerSuperResolutionMode.ARM_ASR -> 3
                else -> 1
            }
        }

        private fun shaderFrameInterpolationMode(): Configs.VideoPlayerFrameInterpolationMode {
            return when (frameInterpolationMode) {
                // GPU blend remains the active renderer until a native RIFE result is available.
                Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN ->
                    Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
                else -> frameInterpolationMode
            }
        }

        private fun configuredFrameIntervalNs(): Long {
            return interpolationTargetFps.fps
                .takeIf { it > 0f }
                ?.let { (1_000_000_000f / it).toLong() }
                ?.coerceIn(MIN_FRAME_INTERVAL_NS, MAX_FRAME_INTERVAL_NS)
                ?: DEFAULT_FRAME_INTERVAL_NS
        }

        private fun bindQuad(program: Int) {
            val positionLocation = GLES20.glGetAttribLocation(program, "aPosition")
            val texCoordLocation = GLES20.glGetAttribLocation(program, "aTexCoord")
            vertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(positionLocation)
            GLES20.glVertexAttribPointer(
                positionLocation,
                2,
                GLES20.GL_FLOAT,
                false,
                QUAD_STRIDE_BYTES,
                vertexBuffer,
            )
            vertexBuffer.position(2)
            GLES20.glEnableVertexAttribArray(texCoordLocation)
            GLES20.glVertexAttribPointer(
                texCoordLocation,
                2,
                GLES20.GL_FLOAT,
                false,
                QUAD_STRIDE_BYTES,
                vertexBuffer,
            )
        }

        private fun drawQuad() {
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        private fun bindExternalTexture(program: Int, name: String, texture: Int, unit: Int) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, name), unit)
        }

        private fun bindTexture2d(program: Int, name: String, texture: Int, unit: Int) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, name), unit)
        }

        private fun setMatrix(program: Int, name: String, matrix: FloatArray) {
            GLES20.glUniformMatrix4fv(
                GLES20.glGetUniformLocation(program, name),
                1,
                false,
                matrix,
                0,
            )
        }

        private fun createExternalTexture(): Int {
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0])
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE,
            )
            return textures[0]
        }

        private fun createTexture2d(width: Int, height: Int): Int {
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                width,
                height,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null,
            )
            return textures[0]
        }

        private fun createFrameBuffer(texture: Int): Int {
            val frameBuffers = IntArray(1)
            GLES20.glGenFramebuffers(1, frameBuffers, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameBuffers[0])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                texture,
                0,
            )
            check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) {
                "Video enhancement framebuffer is incomplete"
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            return frameBuffers[0]
        }

        private fun createProgram(vertexSource: String, fragmentSource: String): Int {
            val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
            val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
            val program = GLES20.glCreateProgram()
            check(program != 0) { "Unable to create video enhancement GL program" }
            GLES20.glAttachShader(program, vertexShader)
            GLES20.glAttachShader(program, fragmentShader)
            GLES20.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
            check(linkStatus[0] != 0) {
                "Unable to link video enhancement GL program: \${GLES20.glGetProgramInfoLog(program)}"
            }
            GLES20.glDeleteShader(vertexShader)
            GLES20.glDeleteShader(fragmentShader)
            return program
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            check(shader != 0) { "Unable to create video enhancement GL shader" }
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compileStatus = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
            check(compileStatus[0] != 0) {
                "Unable to compile video enhancement GL shader: \${GLES20.glGetShaderInfoLog(shader)}"
            }
            return shader
        }

        private fun deleteGlResources() {
            if (copyProgram != 0) GLES20.glDeleteProgram(copyProgram)
            if (textureCopyProgram != 0) GLES20.glDeleteProgram(textureCopyProgram)
            if (processedTextureCopyProgram != 0) GLES20.glDeleteProgram(processedTextureCopyProgram)
            if (fsrEasuProgram != 0) GLES20.glDeleteProgram(fsrEasuProgram)
            if (mobileGpuProgram != 0) GLES20.glDeleteProgram(mobileGpuProgram)
            if (renderProgram != 0) GLES20.glDeleteProgram(renderProgram)
            if (previousTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(previousTexture), 0)
            if (frameBuffer != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(frameBuffer), 0)
            if (fsrEasuTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(fsrEasuTexture), 0)
            if (fsrEasuFrameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(fsrEasuFrameBuffer), 0)
            }
            if (aiCaptureTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(aiCaptureTexture), 0)
            if (aiCaptureFrameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(aiCaptureFrameBuffer), 0)
            }
            if (aiOutputTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(aiOutputTexture), 0)
            if (nativeCaptureTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(nativeCaptureTexture), 0)
            }
            if (nativeCaptureFrameBuffer != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(nativeCaptureFrameBuffer), 0)
            }
            if (nativeOutputTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(nativeOutputTexture), 0)
            }
            if (externalTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(externalTexture), 0)
            copyProgram = 0
            textureCopyProgram = 0
            processedTextureCopyProgram = 0
            fsrEasuProgram = 0
            mobileGpuProgram = 0
            renderProgram = 0
            previousTexture = 0
            frameBuffer = 0
            fsrEasuTexture = 0
            fsrEasuFrameBuffer = 0
            fsrEasuWidth = 0
            fsrEasuHeight = 0
            hasFsrEasuOutput = false
            aiCaptureTexture = 0
            aiCaptureFrameBuffer = 0
            aiCaptureWidth = 0
            aiCaptureHeight = 0
            aiReadBuffer = null
            aiOutputTexture = 0
            aiOutputWidth = 0
            aiOutputHeight = 0
            hasAiOutput = false
            hasAiPreviousFrame = false
            nativeCaptureTexture = 0
            nativeCaptureFrameBuffer = 0
            nativeCaptureWidth = 0
            nativeCaptureHeight = 0
            nativeReadBuffer = null
            nativeOutputTexture = 0
            nativeOutputWidth = 0
            nativeOutputHeight = 0
            nativeOutputKind = null
            hasNativeOutput = false
            externalTexture = 0
            allocatedWidth = 0
            allocatedHeight = 0
        }
    }

    private companion object {
        const val TAG = "VideoEnhancementSurfaceView"
        const val QUAD_STRIDE_BYTES = 4 * 4
        const val BYTES_PER_PIXEL = 4
        const val DEFAULT_FRAME_INTERVAL_NS = 16_666_667L
        const val MIN_FRAME_INTERVAL_NS = 5_000_000L
        const val MAX_FRAME_INTERVAL_NS = 250_000_000L
        const val AI_CAPTURE_INTERVAL_NS = 100_000_000L
        const val AI_OUTPUT_MAX_AGE_NS = 500_000_000L
        const val AI_RETRY_DELAY_NS = 5_000_000_000L
        const val NATIVE_MAX_INPUT_WIDTH = 960
        const val NATIVE_MAX_INPUT_HEIGHT = 540
        const val NATIVE_CAPTURE_INTERVAL_NS = 50_000_000L
        const val NATIVE_OUTPUT_MAX_AGE_NS = 750_000_000L
        val QUAD_DATA = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f,
        )
        const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """
        const val COPY_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                vec2 texCoord = (uTexMatrix * vec4(vTexCoord, 0.0, 1.0)).xy;
                gl_FragColor = texture2D(uTexture, texCoord);
            }
        """
        const val TEXTURE_COPY_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            varying vec2 vTexCoord;
            void main() {
                gl_FragColor = texture2D(uTexture, vec2(vTexCoord.x, 1.0 - vTexCoord.y));
            }
        """
        const val PROCESSED_TEXTURE_COPY_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            varying vec2 vTexCoord;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """
        const val RENDER_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uCurrentTexture;
            uniform sampler2D uPreviousTexture;
            uniform sampler2D uAiTexture;
            uniform sampler2D uNativeTexture;
            uniform sampler2D uFsrTexture;
            uniform mat4 uTexMatrix;
            uniform int uHasPrevious;
            uniform int uUseAi;
            uniform int uUseNative;
            uniform int uUseProcessed;
            uniform int uUseFsr;
            uniform int uNativeInterpolation;
            uniform float uBlend;
            uniform int uAnime4K;
            uniform vec2 uTexelSize;
            uniform vec2 uFsrTexelSize;
            varying vec2 vTexCoord;

            vec4 sampleRaw(vec2 position) {
                vec2 texCoord = (uTexMatrix * vec4(position, 0.0, 1.0)).xy;
                return texture2D(uCurrentTexture, texCoord);
            }

            vec4 sampleCurrent(vec2 position) {
                if (uUseNative == 1) {
                    return texture2D(uNativeTexture, vec2(position.x, 1.0 - position.y));
                }
                if (uUseAi == 1) {
                    return texture2D(uAiTexture, vec2(position.x, 1.0 - position.y));
                }
                if (uUseProcessed == 1) {
                    return texture2D(uFsrTexture, position);
                }
                return sampleRaw(position);
            }

            float lumaAt(vec2 position) {
                return dot(sampleCurrent(position), vec4(0.299, 0.587, 0.114, 0.0));
            }

            float anime4kHorizontalGaussian(vec2 position) {
                float horizontal0 = lumaAt(position + vec2(-2.0 * uTexelSize.x, 0.0));
                float horizontal1 = lumaAt(position + vec2(-uTexelSize.x, 0.0));
                float horizontal2 = lumaAt(position);
                float horizontal3 = lumaAt(position + vec2(uTexelSize.x, 0.0));
                float horizontal4 = lumaAt(position + vec2(2.0 * uTexelSize.x, 0.0));
                return (horizontal0 + horizontal4) * 0.06136 +
                    (horizontal1 + horizontal3) * 0.24477 + horizontal2 * 0.38774;
            }

            float anime4kGaussian(vec2 position) {
                float vertical0 = anime4kHorizontalGaussian(
                    position + vec2(0.0, -2.0 * uTexelSize.y));
                float vertical1 = anime4kHorizontalGaussian(
                    position + vec2(0.0, -uTexelSize.y));
                float vertical2 = anime4kHorizontalGaussian(position);
                float vertical3 = anime4kHorizontalGaussian(
                    position + vec2(0.0, uTexelSize.y));
                float vertical4 = anime4kHorizontalGaussian(
                    position + vec2(0.0, 2.0 * uTexelSize.y));
                return (vertical0 + vertical4) * 0.06136 +
                    (vertical1 + vertical3) * 0.24477 + vertical2 * 0.38774;
            }

            vec2 anime4kLocalRange(vec2 position) {
                float center = lumaAt(position);
                float left = lumaAt(position - vec2(uTexelSize.x, 0.0));
                float right = lumaAt(position + vec2(uTexelSize.x, 0.0));
                float up = lumaAt(position + vec2(0.0, uTexelSize.y));
                float down = lumaAt(position - vec2(0.0, uTexelSize.y));
                float minimum = min(center, min(min(left, right), min(up, down)));
                float maximum = max(center, max(max(left, right), max(up, down)));
                return vec2(minimum, maximum);
            }

            vec3 anime4kDeblur(vec2 position, vec3 color) {
                float luma = lumaAt(position);
                float blur = anime4kGaussian(position);
                float correction = (luma - blur) * 0.6;
                float magnitude = abs(correction);
                const float noiseThreshold = 0.001;
                const float blurThreshold = 0.1;
                if (magnitude > noiseThreshold && magnitude < blurThreshold) {
                    magnitude = (magnitude - noiseThreshold) /
                        (blurThreshold - noiseThreshold);
                    magnitude = pow(magnitude, 0.6) *
                        (blurThreshold - noiseThreshold) + noiseThreshold;
                    correction = sign(correction) * magnitude;
                }
                vec2 range = anime4kLocalRange(position);
                float correctedLuma = clamp(luma + correction, range.x, range.y);
                return clamp(color + vec3(correctedLuma - luma), 0.0, 1.0);
            }

            float fsrRcasSafeReciprocal(float value) {
                if (abs(value) < 0.000001) {
                    return value < 0.0 ? -1000000.0 : 1000000.0;
                }
                return 1.0 / value;
            }

            float fsrRcasLuma(vec3 color) {
                return color.b * 0.5 + (color.r * 0.5 + color.g);
            }

            vec3 fsrRcasSample(vec2 position) {
                return texture2D(
                    uFsrTexture,
                    clamp(position, vec2(0.0), vec2(1.0))
                ).rgb;
            }

            vec3 fsrRcasSharpen(vec2 position, vec3 centerColor) {
                // AMD RCAS uses a 5-tap cross over the EASU output.
                vec3 b = fsrRcasSample(position + vec2(0.0, -uFsrTexelSize.y));
                vec3 d = fsrRcasSample(position - vec2(uFsrTexelSize.x, 0.0));
                vec3 e = centerColor;
                vec3 f = fsrRcasSample(position + vec2(uFsrTexelSize.x, 0.0));
                vec3 h = fsrRcasSample(position + vec2(0.0, uFsrTexelSize.y));

                float bL = fsrRcasLuma(b);
                float dL = fsrRcasLuma(d);
                float eL = fsrRcasLuma(e);
                float fL = fsrRcasLuma(f);
                float hL = fsrRcasLuma(h);

                // RCAS noise detection reduces sharpening on isolated grain.
                float noise = 0.25 * (bL + dL + fL + hL) - eL;
                float lumaRange = max(max(bL, dL), max(eL, max(fL, hL))) -
                    min(min(bL, dL), min(eL, min(fL, hL)));
                noise = clamp(abs(noise) / max(lumaRange, 0.000001), 0.0, 1.0);
                noise = 1.0 - 0.5 * noise;

                vec3 minimumColor = min(min(b, d), min(f, h));
                vec3 maximumColor = max(max(b, d), max(f, h));
                // The limiter solves the no-clipping weight independently per
                // channel, matching FsrRcasF's high-precision reciprocal path.
                vec3 hitMin = min(minimumColor, e) * vec3(
                    fsrRcasSafeReciprocal(4.0 * maximumColor.r),
                    fsrRcasSafeReciprocal(4.0 * maximumColor.g),
                    fsrRcasSafeReciprocal(4.0 * maximumColor.b)
                );
                vec3 hitMax = (vec3(1.0) - max(maximumColor, e)) * vec3(
                    fsrRcasSafeReciprocal(4.0 * minimumColor.r - 4.0),
                    fsrRcasSafeReciprocal(4.0 * minimumColor.g - 4.0),
                    fsrRcasSafeReciprocal(4.0 * minimumColor.b - 4.0)
                );
                vec3 lobeByChannel = max(-hitMin, hitMax);
                float lobe = max(-0.1875, min(
                    max(lobeByChannel.r, max(lobeByChannel.g, lobeByChannel.b)),
                    0.0
                ));
                lobe *= noise;

                float reciprocalLuma = 1.0 / (4.0 * lobe + 1.0);
                return clamp(
                    (lobe * (b + d + h + f) + e) * reciprocalLuma,
                    0.0,
                    1.0
                );
            }

            void main() {
                vec4 current = sampleCurrent(vTexCoord);
                if (uNativeInterpolation == 1) {
                    gl_FragColor = current;
                    return;
                }
                if (uHasPrevious == 1) {
                    vec4 previous = texture2D(uPreviousTexture, vTexCoord);
                    current = mix(previous, current, uBlend);
                }

                if (uUseFsr == 1) {
                    current.rgb = fsrRcasSharpen(vTexCoord, current.rgb);
                } else if (uAnime4K == 1) {
                    current.rgb = anime4kDeblur(vTexCoord, current.rgb);
                }
                gl_FragColor = current;
            }
        """
    }
}
