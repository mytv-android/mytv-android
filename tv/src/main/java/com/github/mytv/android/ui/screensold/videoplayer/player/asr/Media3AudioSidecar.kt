package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Logger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Hidden Media3 audio sidecar for IJK/VLC. Creates a muted, surface-less ExoPlayer that shares the
 * same [DataSource.Factory] / HTTP stack as the visible player, and captures PCM via an
 * [BaseAudioProcessor] inserted into the audio sink.
 *
 * The sidecar implements [MediaAheadDecoder] so the [HlsAheadCoordinator] treats it
 * identically to the old hand-written decoder — same state/cue/contract wiring, no
 * self-parsing of m3u8/tags/segments (Media3's built-in HLS parser handles everything).
 *
 * Lifecycle: [start] creates and prepares the hidden player; [seekTo] repositions it;
 * [close] releases all native resources. Drift sync keeps the sidecar ahead of the
 * visible player by [leadTimeUsProvider]; a backward drift beyond [DRIFT_THRESHOLD_US]
 * triggers a forward seek. On live edge the seek target is clamped by Media3 itself.
 */
@UnstableApi
class Media3AudioSidecar(
    private val context: Context,
    private val dataSourceFactory: DataSource.Factory,
    private val mediaUri: String,
    private val scope: CoroutineScope,
    private val playbackPositionUsProvider: () -> Long,
    private val leadTimeUsProvider: () -> Long,
    private val preferredAudioLanguage: String? = null,
) : MediaAheadDecoder {

    private val logger = Logger.create("Media3AudioSidecar")
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set

    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
    override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()

    @Volatile private var closed = false
    @Volatile private var pendingSeekUs: Long? = null
    @Volatile private var player: ExoPlayer? = null
    private var pcmCapture: SidecarPcmCaptureProcessor? = null
    private var driftJob: Job? = null
    private var frameDispatcher: SidecarFrameDispatcher? = null
    private var playerListener: Player.Listener? = null

    override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
        if (closed) return
        val capture = SidecarPcmCaptureProcessor()
        pcmCapture = capture
        mainHandler.post {
            if (closed) return@post
            try {
                startOnMain(capture, frameSink)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onPlayerFailure("sidecar init failed (${e.javaClass.simpleName})")
            }
        }
    }

    private fun startOnMain(
        capture: SidecarPcmCaptureProcessor,
        frameSink: (suspend (AudioFrame) -> Unit)?,
    ) {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(false)
                .setEnableAudioOutputPlaybackParameters(false)
                .setAudioProcessors(arrayOf(capture))
                .build()
        }

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .apply {
                    val lang = preferredAudioLanguage
                    if (!lang.isNullOrBlank()) setPreferredAudioLanguage(lang)
                }
                .build()
        }

        val mp = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()

        mp.volume = 0f
        mp.setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)

        val mediaItem = MediaItem.Builder()
            .setUri(mediaUri)
            .setMimeType(inferMediaMimeType(mediaUri))
            .build()
        val mediaSource = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)
            .createMediaSource(mediaItem)

        mp.setMediaSource(mediaSource)
        mp.prepare()

        val visiblePos = playbackPositionUsProvider().coerceAtLeast(0L)
        val targetUs = initialTargetUs(
            pendingSeekUs = pendingSeekUs,
            visiblePositionUs = visiblePos,
            leadTimeUs = leadTimeUsProvider(),
        )
        if (targetUs > 1_000L) mp.seekTo(targetUs / 1_000L)
        capture.resetPts(targetUs)
        pendingSeekUs = null

        val dispatcher = frameSink?.let { SidecarFrameDispatcher(scope, it) }
        frameDispatcher = dispatcher
        capture.onFrame = { frame ->
            decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
            if (dispatcher != null) dispatcher.offer(frame) else _frames.tryEmit(frame)
        }

        mp.playWhenReady = true

        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val hasSelectedAudio = tracks.groups.any { group ->
                    group.type == C.TRACK_TYPE_AUDIO &&
                        (0 until group.length).any(group::isTrackSelected)
                }
                if (!hasSelectedAudio) return
                val sidecarPosUs = mp.currentPosition.coerceAtLeast(0L) * 1_000L
                capture.resetPts(sidecarPosUs)
                _events.tryEmit(AheadDecoderEvent.Active)
            }

            override fun onPlayerError(error: PlaybackException) {
                onPlayerFailure("sidecar player error code=${error.errorCode}")
            }
        }
        mp.addListener(listener)
        playerListener = listener
        player = mp

        lastIterationSummary = "sidecar preparing " +
            "preferredAudioLanguage=${preferredAudioLanguage ?: "default"}"
        logger.i(lastIterationSummary)

        driftJob = scope.launch(Dispatchers.IO) {
            while (isActive && !closed) {
                delay(DRIFT_CHECK_INTERVAL_MS)
                syncDrift()
            }
        }
    }

    private fun syncDrift() {
        val mp = player ?: return
        if (closed) return

        val sidecarPosUs = try {
            mp.currentPosition * 1_000L
        } catch (_: Exception) {
            return
        }
        pcmCapture?.syncPtsBase(sidecarPosUs)

        val visiblePosUs = playbackPositionUsProvider().coerceAtLeast(0L)
        val leadTime = leadTimeUsProvider().coerceAtLeast(0L)
        val targetUs = checkedAddUs(visiblePosUs, leadTime) ?: return

        if (shouldResync(sidecarPosUs, targetUs)) {
            mainHandler.post {
                if (!closed && player === mp) mp.seekTo(targetUs / 1_000L)
            }
            pcmCapture?.resetPts(targetUs)
            lastIterationSummary = "drift resync sidecar=${sidecarPosUs}us visible=${visiblePosUs}us " +
                "target=${targetUs}us"
            logger.i(lastIterationSummary)
        }
    }

    private fun onPlayerFailure(reason: String) {
        if (closed) return
        unsupportedReason = reason
        lastIterationSummary = reason
        logger.e(reason)
        _events.tryEmit(AheadDecoderEvent.Failure(UnsupportedMediaFailure(reason)))
    }

    override fun seekTo(positionUs: Long) {
        pendingSeekUs = positionUs
        decodedUntilUs = positionUs
        pcmCapture?.resetPts(positionUs)
        val mp = player ?: return
        mainHandler.post {
            if (!closed && player === mp) mp.seekTo(positionUs / 1_000L)
        }
    }

    override fun close() {
        closed = true
        driftJob?.cancel()
        driftJob = null
        val mp = player
        player = null
        val listener = playerListener
        playerListener = null
        pcmCapture?.onFrame = null
        pcmCapture = null
        frameDispatcher?.close()
        frameDispatcher = null
        if (mp != null) {
            mainHandler.post {
                try {
                    if (listener != null) mp.removeListener(listener)
                    mp.release()
                } catch (_: Exception) {
                    // Best-effort release; must not mask cancellation.
                }
            }
        }
    }

    companion object {
        private const val DRIFT_CHECK_INTERVAL_MS = 1_000L

        /** Drift threshold in microseconds (500 ms). */
        internal const val DRIFT_THRESHOLD_US = 500_000L

        /**
         * Returns true when the sidecar has fallen behind the target position by more than
         * the drift threshold. Forward drift (sidecar ahead) is intentionally tolerated so
         * that live-edge streams are not force-seeked into the future.
         */
        internal fun shouldResync(sidecarPosUs: Long, targetUs: Long): Boolean {
            val behindUs = try {
                Math.subtractExact(targetUs, sidecarPosUs)
            } catch (_: ArithmeticException) {
                return false
            }
            return behindUs > DRIFT_THRESHOLD_US
        }

        internal fun checkedAddUs(firstUs: Long, secondUs: Long): Long? = try {
            Math.addExact(firstUs, secondUs)
        } catch (_: ArithmeticException) {
            null
        }

        internal fun initialTargetUs(
            pendingSeekUs: Long?,
            visiblePositionUs: Long,
            leadTimeUs: Long,
        ): Long = pendingSeekUs?.coerceAtLeast(0L)
            ?: checkedAddUs(
                visiblePositionUs.coerceAtLeast(0L),
                leadTimeUs.coerceAtLeast(0L),
            )?.coerceAtLeast(0L)
            ?: visiblePositionUs.coerceAtLeast(0L)

        internal fun inferMediaMimeType(uri: String): String? {
            val path = uri.substringBefore('?').lowercase()
            return when {
                path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }
    }
}

internal class SidecarFrameDispatcher(
    scope: CoroutineScope,
    private val sink: suspend (AudioFrame) -> Unit,
) : AutoCloseable {
    private val frames = Channel<AudioFrame>(
        capacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        scope.launch(Dispatchers.IO) {
            for (frame in frames) sink(frame)
        }
    }

    fun offer(frame: AudioFrame) {
        frames.trySend(frame)
    }

    override fun close() {
        frames.close()
    }
}

/**
 * Minimal PCM capture processor inserted into the sidecar ExoPlayer's audio sink.
 * Emits [AudioFrame] via [onFrame] on every [queueInput] call; PTS is derived from
 * an externally-set base (sidecar player position) plus accumulated sample count.
 */
@UnstableApi
internal class SidecarPcmCaptureProcessor : BaseAudioProcessor() {

    private var sampleRateHz = 48_000
    private var channelCount = 2
    private var inputEncoding = C.ENCODING_PCM_16BIT
    private var accumulatedFrames = 0L

    @Volatile
    private var ptsBaseUs: Long = -1L

    @Volatile
    private var pendingPtsBaseUs: Long = -1L

    var onFrame: ((AudioFrame) -> Unit)? = null

    /** Called periodically from the drift loop to keep the PTS base fresh. */
    fun syncPtsBase(sidecarPosUs: Long) {
        if (pendingPtsBaseUs < 0) pendingPtsBaseUs = sidecarPosUs
    }

    /** Force-resets the PTS base (used after explicit seek). */
    fun resetPts(ptsUs: Long) {
        ptsBaseUs = ptsUs
        pendingPtsBaseUs = ptsUs
        accumulatedFrames = 0L
    }

    override fun onConfigure(input: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (input.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> {
                inputEncoding = input.encoding
                sampleRateHz = input.sampleRate.takeIf { it > 0 } ?: 48_000
                channelCount = input.channelCount.takeIf { it > 0 } ?: 2
                accumulatedFrames = 0L
                if (ptsBaseUs < 0 && pendingPtsBaseUs >= 0) ptsBaseUs = pendingPtsBaseUs
                AudioProcessor.AudioFormat(
                    sampleRateHz,
                    channelCount,
                    outputEncoding(inputEncoding),
                )
            }

            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val captureCopy = if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            convertFloatPcmTo16Bit(inputBuffer.duplicate().order(ByteOrder.nativeOrder()))
        } else {
            ByteArray(inputBuffer.remaining()).also { inputBuffer.duplicate().get(it) }
        }

        val out = replaceOutputBuffer(captureCopy.size)
        out.put(captureCopy)
        out.flip()
        inputBuffer.position(inputBuffer.limit())

        val frames = captureCopy.size.toLong() / (2L * channelCount)
        val frameStartUs = if (ptsBaseUs >= 0) {
            ptsBaseUs + accumulatedFrames * 1_000_000L / sampleRateHz
        } else {
            0L
        }
        accumulatedFrames += frames
        onFrame?.invoke(AudioFrame(captureCopy, sampleRateHz, channelCount, frameStartUs))
    }

    override fun onFlush() {
        accumulatedFrames = 0L
        if (pendingPtsBaseUs >= 0) ptsBaseUs = pendingPtsBaseUs
    }

    override fun onReset() {
        accumulatedFrames = 0L
        ptsBaseUs = -1L
        pendingPtsBaseUs = -1L
    }

    companion object {
        internal fun outputEncoding(inputEncoding: Int): Int = when (inputEncoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> C.ENCODING_PCM_16BIT
            else -> C.ENCODING_INVALID
        }

        internal fun convertFloatPcmTo16Bit(input: ByteBuffer): ByteArray {
            val sampleCount = input.remaining() / Float.SIZE_BYTES
            val output = ByteBuffer.allocate(sampleCount * Short.SIZE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
            repeat(sampleCount) {
                val sample = input.getFloat().coerceIn(-1f, 1f)
                val pcm16 = if (sample <= -1f) {
                    Short.MIN_VALUE
                } else {
                    (sample * Short.MAX_VALUE).toInt().toShort()
                }
                output.putShort(pcm16)
            }
            return output.array()
        }
    }
}
