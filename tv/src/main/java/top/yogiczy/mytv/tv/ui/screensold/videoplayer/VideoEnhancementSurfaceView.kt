package top.yogiczy.mytv.tv.ui.screensold.videoplayer

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.Surface
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

/**
 * A shared GL output path for Media3, IJK and VLC.
 *
 * The player writes decoded frames into [inputSurface]. The renderer samples that external
 * texture and draws the processed frame to GLSurfaceView's output surface. The currently
 * runnable modes are GPU upscaling plus local detail reconstruction, Anime4K's lightweight
 * DoG line-deblur shader, and a low-latency blend between adjacent decoded frames. Neural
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
    ) {
        renderer.superResolutionMode = superResolution
        renderer.frameInterpolationMode = frameInterpolation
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
        private var renderProgram = 0
        private var hasCurrentFrame = false
        private var hasPreviousFrame = false
        private var previousFrameTimestampNs = 0L
        private var currentFrameTimestampNs = 0L
        private var blendStartNs = 0L
        private var blendDurationNs = DEFAULT_FRAME_INTERVAL_NS
        private var allocatedWidth = 0
        private var allocatedHeight = 0

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            inputSurfaceListener?.invoke(null)
            releaseInputSurface()
            deleteGlResources()

            externalTexture = createExternalTexture()
            copyProgram = createProgram(VERTEX_SHADER, COPY_FRAGMENT_SHADER)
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
            inputSurfaceListener?.invoke(createdSurface)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            outputWidth = width
            outputHeight = height
            allocatedWidth = 0
            allocatedHeight = 0
            GLES20.glViewport(0, 0, width, height)
            outputSizeListener?.invoke(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val texture = surfaceTexture
            if (texture == null || outputWidth <= 0 || outputHeight <= 0) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }

            ensurePreviousTexture()
            if (frameAvailable.compareAndSet(true, false)) {
                val frameInterpolationEnabled =
                    frameInterpolationMode == Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
                if (frameInterpolationEnabled && hasCurrentFrame && previousTexture != 0) {
                    copyCurrentFrame()
                    hasPreviousFrame = true
                    previousFrameTimestampNs = currentFrameTimestampNs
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
                    DEFAULT_FRAME_INTERVAL_NS
                }
                if (!continuousFrameSequence) {
                    hasPreviousFrame = false
                }
                blendStartNs = System.nanoTime()
                hasCurrentFrame = true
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

        fun releaseInputSurface() {
            currentSurface?.release()
            currentSurface = null
            surfaceTexture?.release()
            surfaceTexture = null
            frameAvailable.set(false)
            hasCurrentFrame = false
            hasPreviousFrame = false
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
            GLES20.glUseProgram(copyProgram)
            bindQuad(copyProgram)
            bindExternalTexture(copyProgram, "uTexture", externalTexture, 0)
            setMatrix(copyProgram, "uTexMatrix", currentTransform)
            drawQuad()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }

        private fun drawCurrentFrame() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            GLES20.glUseProgram(renderProgram)
            bindQuad(renderProgram)
            bindExternalTexture(renderProgram, "uCurrentTexture", externalTexture, 0)
            bindTexture2d(renderProgram, "uPreviousTexture", previousTexture, 1)
            setMatrix(renderProgram, "uTexMatrix", currentTransform)

            val frameInterpolationEnabled =
                frameInterpolationMode == Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
            val blend = if (frameInterpolationEnabled && hasPreviousFrame) {
                ((System.nanoTime() - blendStartNs).toFloat() / blendDurationNs)
                    .coerceIn(0f, 1f)
            } else {
                1f
            }
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uHasPrevious"),
                if (frameInterpolationEnabled && hasPreviousFrame) 1 else 0,
            )
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(renderProgram, "uBlend"),
                blend,
            )
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(renderProgram, "uSharpness"),
                if (superResolutionMode == Configs.VideoPlayerSuperResolutionMode.GPU_SPATIAL) {
                    0.32f
                } else {
                    0f
                },
            )
            GLES20.glUniform1i(
                GLES20.glGetUniformLocation(renderProgram, "uAnime4K"),
                if (superResolutionMode == Configs.VideoPlayerSuperResolutionMode.ANIME4K) 1 else 0,
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(renderProgram, "uTexelSize"),
                1f / max(1, if (sourceWidth > 0) sourceWidth else outputWidth),
                1f / max(1, if (sourceHeight > 0) sourceHeight else outputHeight),
            )
            drawQuad()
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
            if (renderProgram != 0) GLES20.glDeleteProgram(renderProgram)
            if (previousTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(previousTexture), 0)
            if (frameBuffer != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(frameBuffer), 0)
            if (externalTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(externalTexture), 0)
            copyProgram = 0
            renderProgram = 0
            previousTexture = 0
            frameBuffer = 0
            externalTexture = 0
            allocatedWidth = 0
            allocatedHeight = 0
        }
    }

    private companion object {
        const val QUAD_STRIDE_BYTES = 4 * 4
        const val DEFAULT_FRAME_INTERVAL_NS = 16_666_667L
        const val MIN_FRAME_INTERVAL_NS = 5_000_000L
        const val MAX_FRAME_INTERVAL_NS = 250_000_000L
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
        const val RENDER_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uCurrentTexture;
            uniform sampler2D uPreviousTexture;
            uniform mat4 uTexMatrix;
            uniform int uHasPrevious;
            uniform float uBlend;
            uniform float uSharpness;
            uniform int uAnime4K;
            uniform vec2 uTexelSize;
            varying vec2 vTexCoord;

            vec4 sampleCurrent(vec2 position) {
                vec2 texCoord = (uTexMatrix * vec4(position, 0.0, 1.0)).xy;
                return texture2D(uCurrentTexture, texCoord);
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

            void main() {
                vec4 current = sampleCurrent(vTexCoord);
                if (uHasPrevious == 1) {
                    vec4 previous = texture2D(uPreviousTexture, vTexCoord);
                    current = mix(previous, current, uBlend);
                }

                if (uAnime4K == 1) {
                    current.rgb = anime4kDeblur(vTexCoord, current.rgb);
                } else if (uSharpness > 0.0) {
                    vec4 north = sampleCurrent(vTexCoord + vec2(0.0, uTexelSize.y));
                    vec4 south = sampleCurrent(vTexCoord - vec2(0.0, uTexelSize.y));
                    vec4 east = sampleCurrent(vTexCoord + vec2(uTexelSize.x, 0.0));
                    vec4 west = sampleCurrent(vTexCoord - vec2(uTexelSize.x, 0.0));
                    vec4 average = (north + south + east + west) * 0.25;
                    current.rgb = clamp(current.rgb + (current.rgb - average.rgb) * uSharpness, 0.0, 1.0);
                }
                gl_FragColor = current;
            }
        """
    }
}
