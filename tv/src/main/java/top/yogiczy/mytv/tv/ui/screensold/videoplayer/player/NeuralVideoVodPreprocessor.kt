package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.core.net.toUri
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.utils.Configs
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * VOD export entry point shared by Media3, IJK and VLC playback.
 *
 * The export is performed by Media3 Transformer because it owns the decoder, encoder and MP4
 * muxer. Its output is an ordinary local MP4, so the result can be handed to any of the three
 * playback engines. The custom RIFE effect emits the source frame and midpoint for each adjacent
 * pair, so an N-frame source becomes a 2N-1-frame VOD sequence.
 */
@OptIn(UnstableApi::class)
object NeuralVideoVodPreprocessor {
    private const val TAG = "NeuralVideoVod"
    private val DIRECT_VOD_EXTENSIONS = setOf(".mp4", ".m4v", ".mkv", ".webm", ".mov")

    /**
     * Returns a direct finite-media URI that is safe to hand to the VOD exporter.
     *
     * Live HLS/DASH manifests, WebView lines, authenticated lines and replay windows are excluded
     * deliberately: processing those as a complete file would either never finish or lose the
     * caller's request headers/time window.
     */
    fun directVodSource(line: ChannelLine, isReplay: Boolean): Uri? {
        if (isReplay || line.hybridType != ChannelLine.HybridType.None) return null
        if (line.httpUserAgent != null || line.httpReferrer != null || line.httpOrigin != null ||
            line.httpCookie != null || line.hosts.isNotEmpty()
        ) {
            return null
        }
        val source = line.playableUrl.trim()
        if (source.isEmpty()) return null
        val uri = if (source.contains("://")) {
            Uri.parse(source)
        } else {
            File(source).toUri()
        }
        val path = uri.path?.lowercase() ?: return null
        return uri.takeIf { DIRECT_VOD_EXTENSIONS.any(path::endsWith) }
    }

    /**
     * Runs Real-ESRGAN on a VOD media item and returns a playable local MP4.
     *
     * The caller should pass a finite VOD item, not a live HLS/DASH item. The input can be a local
     * file or any URI supported by the Media3 Transformer data source.
     */
    suspend fun preprocessRealEsrgan(
        context: Context,
        source: Uri,
        output: File,
    ): File? = preprocess(
        context = context,
        source = source,
        output = output,
        superResolution = Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN,
        frameInterpolation = Configs.VideoPlayerFrameInterpolationMode.OFF,
    )

    /** Runs the selected neural VOD effects and writes a normal MP4 usable by every player core. */
    suspend fun preprocess(
        context: Context,
        source: Uri,
        output: File,
        superResolution: Configs.VideoPlayerSuperResolutionMode,
        frameInterpolation: Configs.VideoPlayerFrameInterpolationMode,
    ): File? {
        val ready = withContext(Dispatchers.Default) {
            val rifeReady = frameInterpolation != Configs.VideoPlayerFrameInterpolationMode.RIFE ||
                NeuralVideoEnhancementEngine.ensureReady(NeuralVideoEnhancementBackend.RIFE)
            val realEsrganReady =
                superResolution != Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN ||
                    NeuralVideoEnhancementEngine.ensureReady(
                        NeuralVideoEnhancementBackend.REAL_ESRGAN,
                    )
            rifeReady && realEsrganReady
        }
        if (!ready) return null

        output.parentFile?.mkdirs()
        output.delete()
        return try {
            withContext(Dispatchers.Main.immediate) {
                val videoEffects = buildList<androidx.media3.common.Effect> {
                    if (frameInterpolation == Configs.VideoPlayerFrameInterpolationMode.RIFE) {
                        add(NeuralVideoRifeEffect())
                    }
                    if (superResolution == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN) {
                        add(NeuralVideoRealEsrganEffect())
                    }
                }
                exportOnMainLooper(context, source, output, videoEffects)
            }
        } catch (error: Throwable) {
            output.delete()
            Log.e(TAG, "Real-ESRGAN VOD preprocessing failed", error)
            null
        }
    }

    /**
     * Generates a conservative cache file location for a source/backend pair.
     *
     * The cache key includes the model/backend version so a future model update cannot silently
     * reuse an old encoded file.
     */
    fun cacheFile(source: Uri, backend: NeuralVideoEnhancementBackend): File = File(
        top.yogiczy.mytv.core.data.utils.Globals.fileDir,
        "video_enhancement_cache/${sha256(backend.name + ":" + source)}.mp4",
    )

    fun cacheFile(
        source: Uri,
        superResolution: Configs.VideoPlayerSuperResolutionMode,
        frameInterpolation: Configs.VideoPlayerFrameInterpolationMode,
    ): File = File(
        top.yogiczy.mytv.core.data.utils.Globals.fileDir,
        "video_enhancement_cache/${sha256(
            "realesrgan-x4+rife-v4.6:$superResolution:$frameInterpolation:$source",
        )}.mp4",
    )

    private suspend fun exportOnMainLooper(
        context: Context,
        source: Uri,
        output: File,
        videoEffects: List<androidx.media3.common.Effect>,
    ): File = suspendCancellableCoroutine { continuation ->
        val transformer = Transformer.Builder(context.applicationContext)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(
                object : Transformer.Listener {
                    override fun onCompleted(
                        composition: Composition,
                        exportResult: ExportResult,
                    ) {
                        if (continuation.isActive) {
                            if (output.isFile && output.length() > 0L) {
                                continuation.resume(output)
                            } else {
                                continuation.resumeWithException(
                                    IllegalStateException("Transformer produced an empty VOD file"),
                                )
                            }
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(exportException)
                        }
                    }
                },
            )
            .build()
        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(source))
            .setEffects(
                Effects(
                    /* audioProcessors = */ emptyList(),
                    /* videoEffects = */ videoEffects,
                ),
            )
            .build()

        try {
            transformer.start(editedMediaItem, output.absolutePath)
        } catch (error: Throwable) {
            continuation.resumeWithException(error)
            return@suspendCancellableCoroutine
        }

        val mainHandler = Handler(Looper.getMainLooper())
        continuation.invokeOnCancellation {
            mainHandler.post { transformer.cancel() }
        }
    }

    private fun sha256(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return digest.digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}
