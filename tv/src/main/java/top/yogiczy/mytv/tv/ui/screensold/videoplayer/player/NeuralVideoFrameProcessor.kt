package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** A decoded RGBA frame owned by a VOD processor. The buffer must be direct. */
data class NeuralVideoRgbaFrame(
    val width: Int,
    val height: Int,
    val pixels: ByteBuffer,
    val presentationTimeUs: Long,
)

/**
 * Resizes an RGBA frame while keeping the OpenGL bottom-left row order used by Media3 effects.
 *
 * Real-ESRGAN's bundled model is an x4 model. The VOD path caps its model input at 960x540, so a
 * 1080p source is inferred at x4 and directly produces a 3840x2160 frame instead of allocating
 * an 8K intermediate frame.
 */
fun resizeNeuralVideoRgbaFrame(
    frame: NeuralVideoRgbaFrame,
    targetWidth: Int,
    targetHeight: Int,
): NeuralVideoRgbaFrame {
    require(targetWidth > 0 && targetHeight > 0) { "Target frame dimensions must be positive" }
    if (frame.width == targetWidth && frame.height == targetHeight) return frame

    val output = ByteBuffer.allocateDirect(targetWidth * targetHeight * 4)
    val source = frame.pixels
    for (targetY in 0 until targetHeight) {
        val sourceY = ((targetY + 0.5f) * frame.height / targetHeight - 0.5f)
            .coerceIn(0f, (frame.height - 1).toFloat())
        val sourceY0 = sourceY.toInt()
        val sourceY1 = (sourceY0 + 1).coerceAtMost(frame.height - 1)
        val yFraction = sourceY - sourceY0
        for (targetX in 0 until targetWidth) {
            val sourceX = ((targetX + 0.5f) * frame.width / targetWidth - 0.5f)
                .coerceIn(0f, (frame.width - 1).toFloat())
            val sourceX0 = sourceX.toInt()
            val sourceX1 = (sourceX0 + 1).coerceAtMost(frame.width - 1)
            val xFraction = sourceX - sourceX0
            val topIndex = (sourceY0 * frame.width + sourceX0) * 4
            val topRightIndex = (sourceY0 * frame.width + sourceX1) * 4
            val bottomIndex = (sourceY1 * frame.width + sourceX0) * 4
            val bottomRightIndex = (sourceY1 * frame.width + sourceX1) * 4
            val outputIndex = (targetY * targetWidth + targetX) * 4
            for (channel in 0 until 4) {
                val top = lerp(
                    source.get(topIndex + channel).toInt() and 0xff,
                    source.get(topRightIndex + channel).toInt() and 0xff,
                    xFraction,
                )
                val bottom = lerp(
                    source.get(bottomIndex + channel).toInt() and 0xff,
                    source.get(bottomRightIndex + channel).toInt() and 0xff,
                    xFraction,
                )
                output.put(outputIndex + channel, lerp(top, bottom, yFraction).toByte())
            }
        }
    }
    return NeuralVideoRgbaFrame(targetWidth, targetHeight, output, frame.presentationTimeUs)
}

private fun lerp(first: Int, second: Int, fraction: Float): Int =
    (first + (second - first) * fraction).toInt().coerceIn(0, 255)

/**
 * Small frame-level adapter between MediaCodec/Media3 VOD code and the ncnn backend.
 *
 * It deliberately does not own a decoder or muxer: the caller keeps the source audio/timestamps
 * and decides whether to cache a processed VOD file or stream the resulting frames into an
 * encoder. This prevents the live player from blocking its decode thread on model inference.
 */
class NeuralVideoFrameProcessor(
    private val backend: NeuralVideoEnhancementBackend,
) {
    suspend fun prepare(): Boolean = NeuralVideoEnhancementEngine.ensureReady(backend)

    fun processPair(
        first: NeuralVideoRgbaFrame,
        second: NeuralVideoRgbaFrame,
    ): NeuralVideoRgbaFrame? {
        require(first.width == second.width && first.height == second.height) {
            "RIFE frames must have identical dimensions"
        }
        require(backend == NeuralVideoEnhancementBackend.RIFE) {
            "processPair is only valid for RIFE"
        }
        val output = directBuffer(first.width * first.height * 4)
        if (!NeuralVideoEnhancementEngine.processRife(
                first.pixels,
                second.pixels,
                first.width,
                first.height,
                output,
            )
        ) {
            return null
        }
        return NeuralVideoRgbaFrame(
            width = first.width,
            height = first.height,
            pixels = output,
            presentationTimeUs = (first.presentationTimeUs + second.presentationTimeUs) / 2,
        )
    }

    fun processSuperResolution(frame: NeuralVideoRgbaFrame): NeuralVideoRgbaFrame? {
        require(backend == NeuralVideoEnhancementBackend.REAL_ESRGAN) {
            "processSuperResolution is only valid for Real-ESRGAN"
        }
        val modelScale = minOf(
            1f,
            REAL_ESRGAN_MAX_INPUT_WIDTH.toFloat() / frame.width,
            REAL_ESRGAN_MAX_INPUT_HEIGHT.toFloat() / frame.height,
        )
        val modelInputWidth = (frame.width * modelScale).roundToInt().coerceAtLeast(1)
        val modelInputHeight = (frame.height * modelScale).roundToInt().coerceAtLeast(1)
        val modelInput = resizeNeuralVideoRgbaFrame(frame, modelInputWidth, modelInputHeight)
        val outputWidth = modelInput.width * REAL_ESRGAN_SCALE
        val outputHeight = modelInput.height * REAL_ESRGAN_SCALE
        val output = directBuffer(outputWidth * outputHeight * 4)
        if (!NeuralVideoEnhancementEngine.processRealEsrgan(
                modelInput.pixels,
                modelInput.width,
                modelInput.height,
                output,
            )
        ) {
            return null
        }
        return NeuralVideoRgbaFrame(
            width = outputWidth,
            height = outputHeight,
            pixels = output,
            presentationTimeUs = frame.presentationTimeUs,
        )
    }

    private fun directBuffer(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size)

    private companion object {
        const val REAL_ESRGAN_SCALE = 4
        const val REAL_ESRGAN_MAX_INPUT_WIDTH = 960
        const val REAL_ESRGAN_MAX_INPUT_HEIGHT = 540
    }
}
