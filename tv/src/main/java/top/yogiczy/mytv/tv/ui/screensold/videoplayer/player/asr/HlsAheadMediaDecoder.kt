package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.ByteArrayOutputStream
import kotlin.math.max

@UnstableApi
class HlsAheadMediaDecoder(
    private val playlistUrl: String,
    private val dataSourceFactory: DataSource.Factory,
    private val scope: CoroutineScope,
    private val playerPositionUsProvider: () -> Long,
    private val leadTimeUsProvider: () -> Long,
    private val maxSegmentsPerIteration: Int = DEFAULT_MAX_SEGMENTS_PER_ITERATION,
) : MediaAheadDecoder {
    private val logger = Logger.create("HlsAheadMediaDecoder")
    private val parser = HlsMediaPlaylistParser()
    private val processedSequences = linkedSetOf<Long>()
    private val initSegmentCache = mutableMapOf<String, ByteArray>()
    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private var job: Job? = null
    private var consecutiveEmptyIterations = 0

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()

    private data class PlaylistSelectionAnchor(
        val selectorTargetUs: Long,
        val selectorTimelineStartUs: Long,
        val normalizedTargetRelativeUs: Long,
        val usesProgramDateTime: Boolean,
    )

    override fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive && unsupportedReason == null) {
                runIteration()
                delay(1_000L)
            }
        }
    }

    override fun seekTo(positionUs: Long) {
        processedSequences.clear()
        decodedUntilUs = positionUs
        consecutiveEmptyIterations = 0
    }

    override fun close() {
        job?.cancel()
        job = null
        processedSequences.clear()
        initSegmentCache.clear()
    }

    private suspend fun runIteration() {
        val playerPositionUs = playerPositionUsProvider().coerceAtLeast(0L)
        val leadTimeUs = leadTimeUsProvider().coerceAtLeast(0L)
        val targetUs = playerPositionUs + leadTimeUs
        var emittedFrameCount = 0
        var attemptedDecodeCount = 0
        var selectedCount = 0
        var concreteError: String? = null

        val playlistText = fetchBytes(playlistUrl, null)?.toString(Charsets.UTF_8)
        if (playlistText == null) {
            val reason = "playlist fetch failed"
            recordEmptyFailedIteration(reason)
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, unsupportedReason ?: reason)
            return
        }

        val playlist = parser.parse(playlistUrl, playlistText)
        if (playlist == null) {
            unsupportedReason = "invalid HLS playlist"
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, unsupportedReason)
            return
        }
        if (!playlist.isSupported) {
            unsupportedReason = playlist.unsupportedReason
            recordIteration(playerPositionUs, leadTimeUs, targetUs, playlist.segments.size, 0, 0, 0, unsupportedReason)
            return
        }
        if (playlist.segments.isEmpty()) {
            val reason = "playlist has no full media segments"
            recordEmptyFailedIteration(reason)
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, unsupportedReason ?: reason)
            return
        }

        val selectionAnchor = computePlaylistSelectionAnchor(playlist, targetUs)
        val selected = HlsAheadSegmentSelector.select(
            playlist = playlist,
            targetUs = selectionAnchor.selectorTargetUs,
            timelineStartUs = selectionAnchor.selectorTimelineStartUs,
            processedSequences = processedSequences,
            maxSegments = maxSegmentsPerIteration,
        )
        selectedCount = selected.size
        if (selected.isEmpty()) {
            val reason = "no unprocessed media segments selected"
            recordEmptyFailedIteration(reason)
            recordIteration(
                playerPositionUs = playerPositionUs,
                leadTimeUs = leadTimeUs,
                targetUs = targetUs,
                playlistSegmentCount = playlist.segments.size,
                selectedCount = 0,
                attemptedDecodeCount = 0,
                emittedFrameCount = 0,
                reason = unsupportedReason ?: reason,
            )
            return
        }
        val playlistTimelineStartUs = computePlaylistTimelineStartUs(
            playlist = playlist,
            selected = selected,
            targetUs = targetUs,
            selectionAnchor = selectionAnchor,
        )

        for (segment in selected) {
            attemptedDecodeCount++
            val segmentBytes = fetchBytes(segment.url, segment.byteRange)
            if (segmentBytes == null) {
                concreteError = "segment fetch failed sequence=${segment.sequence}"
                continue
            }
            val initBytes = segment.initSegment?.let { init ->
                getCachedInitBytes(init)
            }
            if (segment.initSegment != null && initBytes == null && !looksLikeTs(segmentBytes)) {
                concreteError = "missing fMP4 init segment sequence=${segment.sequence}"
                continue
            }

            var firstRawPtsUs: Long? = null
            val segmentEmitted = MediaSegmentAudioDecoder.decodeSegment(
                segmentBytes = segmentBytes,
                initSegmentBytes = initBytes,
                ptsMapper = { rawPtsUs ->
                    val first = firstRawPtsUs ?: rawPtsUs.also { firstRawPtsUs = it }
                    val mapped = playlistTimelineStartUs + segment.startOffsetUs + (rawPtsUs - first)
                    max(mapped, decodedUntilUs)
                },
            ) { frame ->
                decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
                _frames.tryEmit(frame)
            }
            if (segmentEmitted > 0) {
                emittedFrameCount += segmentEmitted
                processedSequences += segment.sequence
                val segmentEndTimelineUs = playlistTimelineStartUs + segment.endOffsetUs
                decodedUntilUs = max(decodedUntilUs, segmentEndTimelineUs)
            } else {
                concreteError = "decode produced no audio sequence=${segment.sequence}"
            }
        }

        if (emittedFrameCount == 0 && concreteError != null) {
            recordEmptyFailedIteration(concreteError)
        } else {
            consecutiveEmptyIterations = 0
        }

        recordIteration(
            playerPositionUs = playerPositionUs,
            leadTimeUs = leadTimeUs,
            targetUs = targetUs,
            playlistSegmentCount = playlist.segments.size,
            selectedCount = selectedCount,
            attemptedDecodeCount = attemptedDecodeCount,
            emittedFrameCount = emittedFrameCount,
            reason = unsupportedReason ?: concreteError,
        )
    }

    private fun computePlaylistSelectionAnchor(
        playlist: HlsMediaPlaylist,
        targetUs: Long,
    ): PlaylistSelectionAnchor {
        val pdtAnchorSegment = playlist.segments.firstOrNull { it.programDateTimeUs != null }
        val pdtTimelineStartUs = pdtAnchorSegment?.let { segment ->
            segment.programDateTimeUs!! - segment.startOffsetUs
        }
        if (pdtTimelineStartUs != null && isEpochMediaTimeUs(targetUs) && isEpochMediaTimeUs(pdtTimelineStartUs)) {
            return PlaylistSelectionAnchor(
                selectorTargetUs = targetUs,
                selectorTimelineStartUs = pdtTimelineStartUs,
                normalizedTargetRelativeUs = targetUs - pdtTimelineStartUs,
                usesProgramDateTime = true,
            )
        }

        val playlistEndUs = playlist.segments.lastOrNull()?.endOffsetUs ?: 0L
        val normalizedTargetRelativeUs = targetUs.coerceIn(0L, playlistEndUs)
        return PlaylistSelectionAnchor(
            selectorTargetUs = normalizedTargetRelativeUs,
            selectorTimelineStartUs = 0L,
            normalizedTargetRelativeUs = normalizedTargetRelativeUs,
            usesProgramDateTime = false,
        )
    }

    private fun isEpochMediaTimeUs(valueUs: Long): Boolean = valueUs >= EPOCH_TIMEBASE_THRESHOLD_US

    private fun computePlaylistTimelineStartUs(
        playlist: HlsMediaPlaylist,
        selected: List<HlsMediaSegment>,
        targetUs: Long,
        selectionAnchor: PlaylistSelectionAnchor,
    ): Long {
        if (selectionAnchor.usesProgramDateTime) {
            return selectionAnchor.selectorTimelineStartUs
        }

        val targetAnchor = playlist.segments.firstOrNull { segment ->
            selectionAnchor.normalizedTargetRelativeUs in segment.startOffsetUs until segment.endOffsetUs ||
                segment.startOffsetUs >= selectionAnchor.normalizedTargetRelativeUs
        }
        val anchor = targetAnchor ?: selected.firstOrNull() ?: return targetUs
        return targetUs - anchor.startOffsetUs
    }

    private fun getCachedInitBytes(init: HlsInitSegment): ByteArray? {
        val key = init.url + "#" + init.byteRange.toString()
        initSegmentCache[key]?.let { cached ->
            if (cached.isNotEmpty()) return cached
            initSegmentCache.remove(key)
        }

        val fetched = fetchBytes(init.url, init.byteRange)?.takeIf { it.isNotEmpty() } ?: return null
        initSegmentCache[key] = fetched
        return fetched
    }

    private fun recordEmptyFailedIteration(reason: String) {
        consecutiveEmptyIterations++
        if (consecutiveEmptyIterations >= 3) {
            unsupportedReason = reason
        }
    }

    private fun fetchBytes(url: String, byteRange: HlsByteRange?): ByteArray? {
        val dataSource = dataSourceFactory.createDataSource()
        return try {
            val specBuilder = DataSpec.Builder().setUri(Uri.parse(url))
            if (byteRange != null) {
                specBuilder.setPosition(byteRange.offset ?: 0L)
                specBuilder.setLength(byteRange.length)
            }
            DataSourceInputStream(dataSource, specBuilder.build()).use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
        } catch (e: Exception) {
            logger.e("Fetch failed url=$url reason=${e.message}")
            null
        } finally {
            try { dataSource.close() } catch (_: Exception) {}
        }
    }

    private fun recordIteration(
        playerPositionUs: Long,
        leadTimeUs: Long,
        targetUs: Long,
        playlistSegmentCount: Int,
        selectedCount: Int,
        attemptedDecodeCount: Int,
        emittedFrameCount: Int,
        reason: String?,
    ) {
        lastIterationSummary = "playerPositionUs=$playerPositionUs leadTimeUs=$leadTimeUs " +
            "targetUs=$targetUs playlistSegmentCount=$playlistSegmentCount selectedCount=$selectedCount " +
            "attemptedDecodeCount=$attemptedDecodeCount emittedFrameCount=$emittedFrameCount " +
            "decodedUntilUs=$decodedUntilUs unsupportedReason=${unsupportedReason ?: ""}"
        logger.i("ASR ahead iteration: $lastIterationSummary${reason?.let { " reason=$it" } ?: ""}")
    }

    private fun looksLikeTs(bytes: ByteArray): Boolean = bytes.firstOrNull()?.toInt()?.and(0xFF) == 0x47

    companion object {
        private const val DEFAULT_MAX_SEGMENTS_PER_ITERATION = 5
        private const val EPOCH_TIMEBASE_THRESHOLD_US = 946_684_800_000_000L
    }
}
