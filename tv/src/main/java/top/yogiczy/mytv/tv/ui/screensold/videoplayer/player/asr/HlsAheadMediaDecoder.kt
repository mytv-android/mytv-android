package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import androidx.media3.common.util.UnstableApi
import java.net.URI
import kotlinx.coroutines.CancellationException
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
    private val source: HlsAheadSource,
    private val playlistUrl: String,
    private val scope: CoroutineScope,
    private val playbackPositionsUsProvider: () -> Pair<Long, Long>,
    private val leadTimeUsProvider: () -> Long,
    private val maxSegmentsPerIteration: Int = DEFAULT_MAX_SEGMENTS_PER_ITERATION,
) : MediaAheadDecoder {
    private val logger = Logger.create("HlsAheadMediaDecoder")
    private val parser = HlsMediaPlaylistParser()
    private val sequencePtsTracker = HlsSequencePtsTracker()
    private val decodeCursor = HlsAheadDecodeCursor()
    private data class CursorPlan(
        val relocating: Boolean,
        val nextSequence: Long?,
    )
    private data class SelectionPlan(
        val processedSequences: Set<Long>,
        val fillingPriority: Boolean,
        val priorityEndUs: Long?,
    )
    private var hasEstablishedSequenceTimeline = false
    // Cursor/tracker access is serialized with generation state; lock order is stateLock -> cursor/tracker.
    private val stateLock = Any()
    private val processedSequences = linkedSetOf<Long>()
    private val initSegmentCache = mutableMapOf<String, ByteArray>()
    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)
    private var job: Job? = null
    private var consecutiveEmptyIterations = 0
    private var resetGeneration = 0L
    @Volatile private var inFlightResponse: AheadHttpResponse? = null

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
    override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()

    override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
        if (job?.isActive == true) return
        _events.tryEmit(AheadDecoderEvent.Active)
        job = scope.launch(Dispatchers.IO) {
            while (isActive && currentUnsupportedReason() == null) {
                runIteration(frameSink)
                delay(1_000L)
            }
        }
    }

    override fun seekTo(positionUs: Long) {
        synchronized(stateLock) {
            processedSequences.clear()
            initSegmentCache.clear()
            hasEstablishedSequenceTimeline = false
            decodedUntilUs = positionUs
            consecutiveEmptyIterations = 0
            resetGeneration++
            decodeCursor.reset()
            sequencePtsTracker.reset()
        }
    }

    override fun close() {
        // Cancel the in-flight response first so a blocked read wakes up before the decode job is cancelled.
        closeInFlightResponse()
        job?.cancel()
        job = null
        synchronized(stateLock) {
            processedSequences.clear()
            initSegmentCache.clear()
            hasEstablishedSequenceTimeline = false
            consecutiveEmptyIterations = 0
            resetGeneration++
            decodeCursor.reset()
            sequencePtsTracker.reset()
        }
    }

    private suspend fun runIteration(frameSink: (suspend (AudioFrame) -> Unit)?) {
        val playbackPositionsUs = playbackPositionsUsProvider()
        val playerPositionUs = playbackPositionsUs.first.coerceAtLeast(0L)
        val selectionPositionUs = playbackPositionsUs.second.coerceAtLeast(0L)
        val leadTimeUs = leadTimeUsProvider().coerceAtLeast(0L)
        val targetUs = playerPositionUs + leadTimeUs
        val iterationGeneration = synchronized(stateLock) { resetGeneration }
        var emittedFrameCount = 0
        var attemptedDecodeCount = 0
        var selectedCount = 0
        var concreteError: String? = null

        val playlistText = fetchBytes(playlistUrl, null)?.toString(Charsets.UTF_8)
        if (!isCurrentGeneration(iterationGeneration)) return
        if (playlistText == null) {
            val reason = "playlist fetch failed"
            val iterationReason = recordEmptyFailedIteration(reason, iterationGeneration) ?: return
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, iterationReason, iterationGeneration)
            return
        }

        val playlist = parser.parse(playlistUrl, playlistText)
        if (!isCurrentGeneration(iterationGeneration)) return
        if (playlist == null) {
            val reason = "invalid HLS playlist"
            if (!setUnsupportedReason(reason, iterationGeneration)) return
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, reason, iterationGeneration)
            return
        }
        if (!playlist.isSupported) {
            val reason = playlist.unsupportedReason
            if (!setUnsupportedReason(reason, iterationGeneration)) return
            recordIteration(playerPositionUs, leadTimeUs, targetUs, playlist.segments.size, 0, 0, 0, reason, iterationGeneration)
            return
        }
        if (playlist.segments.isEmpty()) {
            val reason = "playlist has no full media segments"
            val iterationReason = recordEmptyFailedIteration(reason, iterationGeneration) ?: return
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, iterationReason, iterationGeneration)
            return
        }

        val selectionTargetUs = selectionTargetUs(selectionPositionUs, leadTimeUs)
        val selectionAnchor = HlsAheadTimeline.computeSelectionAnchor(playlist, selectionTargetUs)
        val useSequencePts = synchronized(stateLock) {
            if (resetGeneration != iterationGeneration) return
            shouldUseSequencePts(
                hasEndList = playlist.hasEndList,
                usesProgramDateTime = selectionAnchor.usesProgramDateTime,
                hasEstablishedSequenceTimeline = hasEstablishedSequenceTimeline,
            )
        }
        synchronized(stateLock) {
            if (resetGeneration != iterationGeneration) return
            val shouldReset = useSequencePts && (
                sequencePtsTracker.hasSequenceUrlConflict(playlist) ||
                    sequencePtsTracker.hasSequenceRollback(playlist)
                )
            if (shouldReset) {
                processedSequences.clear()
                decodedUntilUs = sequenceEpochResetHighWaterUs(decodedUntilUs, playerPositionUs)
                decodeCursor.reset()
                sequencePtsTracker.reset()
            }
        }

        val cursorPlan = synchronized(stateLock) {
            if (resetGeneration != iterationGeneration) return
            val plan = decodeCursor.plan(playerPositionUs)
            if (plan == HlsAheadDecodeCursor.Plan.RELOCATE) {
                processedSequences.clear()
                decodeCursor.beginRelocation(playerPositionUs, leadTimeUs)
            }
            CursorPlan(
                relocating = plan == HlsAheadDecodeCursor.Plan.RELOCATE,
                nextSequence = decodeCursor.nextSequence,
            )
        }

        val startSegment = if (cursorPlan.relocating) {
            HlsAheadSegmentSelector.findAtOrAfter(
                playlist = playlist,
                targetUs = selectionAnchor.selectorTargetUs,
                timelineStartUs = selectionAnchor.selectorTimelineStartUs,
            )
        } else {
            cursorPlan.nextSequence?.let { expectedSequence ->
                playlist.segments.firstOrNull { it.sequence == expectedSequence }
            }
        }

        if (startSegment == null) {
            val reason = "next media segment is not available"
            if (!resetEmptyIterations(iterationGeneration)) return
            recordIteration(
                playerPositionUs = playerPositionUs,
                leadTimeUs = leadTimeUs,
                targetUs = targetUs,
                playlistSegmentCount = playlist.segments.size,
                selectedCount = 0,
                attemptedDecodeCount = 0,
                emittedFrameCount = 0,
                reason = reason,
                generation = iterationGeneration,
            )
            return
        }

        val ptsMapping = if (useSequencePts) {
            val timelineStartUs = synchronized(stateLock) {
                if (resetGeneration != iterationGeneration) return
                val mappingTargetUs = sequenceAnchorTargetUs(
                    playerPositionUs = playerPositionUs,
                    selectionPositionUs = selectionPositionUs,
                    anchorStartOffsetUs = startSegment.startOffsetUs,
                )
                sequencePtsTracker.resolveTimelineStartUs(
                    playlist = playlist,
                    anchor = startSegment,
                    targetUs = mappingTargetUs,
                ).also {
                    hasEstablishedSequenceTimeline = true
                }
            }
            HlsAheadTimeline.PtsMapping(
                timelineStartUs = timelineStartUs,
                clampToDecodedUntilUs = false,
            )
        } else {
            HlsAheadTimeline.computePtsMapping(
                playlist = playlist,
                selected = listOf(startSegment),
                targetUs = playerPositionUs,
                selectionAnchor = selectionAnchor,
            )
        }

        val selectionPlan = synchronized(stateLock) {
            if (resetGeneration != iterationGeneration) return
            val firstSequence = playlist.segments.first().sequence
            processedSequences.removeAll { it < firstSequence }
            val fillingPriority = decodeCursor.needsPriorityFill()
            SelectionPlan(
                processedSequences = processedSequences.toSet(),
                fillingPriority = fillingPriority,
                priorityEndUs = if (fillingPriority) decodeCursor.priorityEndUs else null,
            )
        }
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist,
            startSequence = startSegment.sequence,
            timelineStartUs = ptsMapping.timelineStartUs,
            stopAfterUs = selectionPlan.priorityEndUs,
            processedSequences = selectionPlan.processedSequences,
            maxSegments = if (selectionPlan.fillingPriority) maxSegmentsPerIteration else 1,
        )
        selectedCount = selected.size
        if (selected.isEmpty()) {
            val reason = "no unprocessed media segments selected"
            if (!resetEmptyIterations(iterationGeneration)) return
            recordIteration(
                playerPositionUs = playerPositionUs,
                leadTimeUs = leadTimeUs,
                targetUs = targetUs,
                playlistSegmentCount = playlist.segments.size,
                selectedCount = 0,
                attemptedDecodeCount = 0,
                emittedFrameCount = 0,
                reason = reason,
                generation = iterationGeneration,
            )
            return
        }

        for (segment in selected) {
            if (!isCurrentGeneration(iterationGeneration)) return
            attemptedDecodeCount++
            val segmentBytes = fetchBytes(segment.url, segment.byteRange)
            if (!isCurrentGeneration(iterationGeneration)) return
            if (segmentBytes == null) {
                concreteError = "segment fetch failed sequence=${segment.sequence}"
                break
            }
            val initBytes = segment.initSegment?.let { init ->
                getCachedInitBytes(init, iterationGeneration)
            }
            if (!isCurrentGeneration(iterationGeneration)) return
            if (segment.initSegment != null && initBytes == null && !looksLikeTs(segmentBytes)) {
                concreteError = "missing fMP4 init segment sequence=${segment.sequence}"
                break
            }

            var firstRawPtsUs: Long? = null
            var segmentEmitted = 0
            try {
                MediaSegmentAudioDecoder.decodeSegment(
                    segmentBytes = segmentBytes,
                    initSegmentBytes = initBytes,
                    ptsMapper = { rawPtsUs ->
                        val first = firstRawPtsUs ?: rawPtsUs.also { firstRawPtsUs = it }
                        val mapped = ptsMapping.timelineStartUs + segment.startOffsetUs + (rawPtsUs - first)
                        val decodedUntilSnapshot = synchronized(stateLock) { decodedUntilUs }
                        if (ptsMapping.clampToDecodedUntilUs) max(mapped, decodedUntilSnapshot) else mapped
                    },
                ) { frame ->
                    if (!isCurrentGeneration(iterationGeneration)) return@decodeSegment
                    val delivered = if (frameSink != null) {
                        frameSink(frame)
                        true
                    } else {
                        _frames.tryEmit(frame)
                    }
                    val accepted = synchronized(stateLock) {
                        if (delivered && resetGeneration == iterationGeneration) {
                            decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
                            segmentEmitted++
                            true
                        } else {
                            false
                        }
                    }
                    if (!accepted && !isCurrentGeneration(iterationGeneration)) return@decodeSegment
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("Decode failed sequence=${segment.sequence}")
                concreteError = "decode failed sequence=${segment.sequence}"
                break
            }
            if (!isCurrentGeneration(iterationGeneration)) return
            if (segmentEmitted > 0) {
                emittedFrameCount += segmentEmitted
                val segmentStartTimelineUs = ptsMapping.timelineStartUs + segment.startOffsetUs
                val segmentEndTimelineUs = ptsMapping.timelineStartUs + segment.endOffsetUs
                val recorded = synchronized(stateLock) {
                    if (resetGeneration == iterationGeneration) {
                        processedSequences += segment.sequence
                        decodedUntilUs = max(decodedUntilUs, segmentEndTimelineUs)
                        decodeCursor.recordDecoded(
                            sequence = segment.sequence,
                            startUs = segmentStartTimelineUs,
                            endUs = segmentEndTimelineUs,
                        )
                        true
                    } else {
                        false
                    }
                }
                if (!recorded) return
            } else {
                concreteError = "decode produced no audio sequence=${segment.sequence}"
                break
            }
        }

        if (emittedFrameCount == 0 && concreteError != null) {
            concreteError = recordEmptyFailedIteration(concreteError, iterationGeneration) ?: return
        } else if (!resetEmptyIterations(iterationGeneration)) {
            return
        }

        recordIteration(
            playerPositionUs = playerPositionUs,
            leadTimeUs = leadTimeUs,
            targetUs = targetUs,
            playlistSegmentCount = playlist.segments.size,
            selectedCount = selectedCount,
            attemptedDecodeCount = attemptedDecodeCount,
            emittedFrameCount = emittedFrameCount,
            reason = currentUnsupportedReason() ?: concreteError,
            generation = iterationGeneration,
        )
    }

    private fun getCachedInitBytes(init: HlsInitSegment, generation: Long): ByteArray? {
        val key = init.url + "#" + init.byteRange.toString()
        var isStale = false
        val cached = synchronized(stateLock) {
            if (resetGeneration != generation) {
                isStale = true
                null
            } else {
                initSegmentCache[key]?.let { cached ->
                    if (cached.isNotEmpty()) {
                        cached
                    } else {
                        initSegmentCache.remove(key)
                        null
                    }
                }
            }
        }
        if (isStale) return null
        if (cached != null) return cached

        val fetched = fetchBytes(init.url, init.byteRange)?.takeIf { it.isNotEmpty() } ?: return null
        val stored = synchronized(stateLock) {
            if (resetGeneration == generation) {
                initSegmentCache[key] = fetched
                true
            } else {
                false
            }
        }
        return if (stored) fetched else null
    }

    private fun recordEmptyFailedIteration(reason: String, generation: Long): String? = synchronized(stateLock) {
        if (resetGeneration != generation) {
            null
        } else {
            consecutiveEmptyIterations++
            if (consecutiveEmptyIterations >= 3) {
                unsupportedReason = reason
                _events.tryEmit(AheadDecoderEvent.Failure(UnsupportedMediaFailure(reason)))
            }
            unsupportedReason ?: reason
        }
    }

    private fun resetEmptyIterations(generation: Long): Boolean = synchronized(stateLock) {
        if (resetGeneration != generation) {
            false
        } else {
            consecutiveEmptyIterations = 0
            true
        }
    }

    private fun setUnsupportedReason(reason: String?, generation: Long): Boolean = synchronized(stateLock) {
        if (resetGeneration != generation) {
            false
        } else {
            unsupportedReason = reason
            if (reason != null) _events.tryEmit(AheadDecoderEvent.Failure(UnsupportedMediaFailure(reason)))
            true
        }
    }

    private fun currentUnsupportedReason(): String? = synchronized(stateLock) { unsupportedReason }

    private fun isCurrentGeneration(generation: Long): Boolean = synchronized(stateLock) {
        resetGeneration == generation
    }

    private suspend fun fetchBytes(url: String, byteRange: HlsByteRange?): ByteArray? {
        // Reject non-positive byte-range lengths up front: the transport must never form an
        // invalid or empty Range header that could confuse an origin or cache.
        if (byteRange != null && byteRange.length <= 0L) return null
        val aheadRange = byteRange?.let {
            AheadByteRange(offset = it.offset ?: 0L, length = it.length)
        }
        val request = AheadHttpRequest(
            uri = URI(url),
            range = aheadRange,
            inheritedHeaders = source.inheritedHeaders,
            sensitiveHeaderNames = source.sensitiveHeaderNames,
            mode = AheadRequestMode.NORMAL,
        )
        var response: AheadHttpResponse? = null
        try {
            response = withInFlightTracking { source.httpClient.request(request) }
            if (response.status !in 200..299) return null
            val input = response.byteStream
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            response?.let { clearInFlightResponse(it); it.close() }
        }
    }

    /**
     * Registers [response] as the current in-flight read so [close] can cancel it. Returns the
     * same response for assignment. Only one outstanding read is expected per decoder at a time.
     */
    private fun <R : AheadHttpResponse> withInFlightTracking(block: () -> R): R {
        val response = block()
        inFlightResponse = response
        return response
    }

    private fun clearInFlightResponse(response: AheadHttpResponse) {
        if (inFlightResponse === response) inFlightResponse = null
    }

    private fun closeInFlightResponse() {
        val response = inFlightResponse
        inFlightResponse = null
        response?.cancel()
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
        generation: Long,
    ) {
        val summary = synchronized(stateLock) {
            if (resetGeneration == generation) {
                lastIterationSummary = "playerPositionUs=$playerPositionUs leadTimeUs=$leadTimeUs " +
                    "targetUs=$targetUs playlistSegmentCount=$playlistSegmentCount selectedCount=$selectedCount " +
                    "attemptedDecodeCount=$attemptedDecodeCount emittedFrameCount=$emittedFrameCount " +
                    "decodedUntilUs=$decodedUntilUs unsupportedReason=${unsupportedReason ?: ""}"
                lastIterationSummary
            } else {
                null
            }
        } ?: return
        logger.i("ASR ahead iteration: $summary${reason?.let { " reason=$it" } ?: ""}")
    }

    private fun looksLikeTs(bytes: ByteArray): Boolean = bytes.firstOrNull()?.toInt()?.and(0xFF) == 0x47

    companion object {
        internal fun shouldUseSequencePts(
            hasEndList: Boolean,
            usesProgramDateTime: Boolean,
            hasEstablishedSequenceTimeline: Boolean,
        ): Boolean = !usesProgramDateTime && (!hasEndList || hasEstablishedSequenceTimeline)

        internal fun selectionTargetUs(
            selectionPositionUs: Long,
            leadTimeUs: Long,
        ): Long = selectionPositionUs

        internal fun priorityEndUs(
            playerPositionUs: Long,
            leadTimeUs: Long,
        ): Long = playerPositionUs + leadTimeUs.coerceAtLeast(0L)

        internal fun sequenceAnchorTargetUs(
            playerPositionUs: Long,
            selectionPositionUs: Long,
            anchorStartOffsetUs: Long,
        ): Long = playerPositionUs - selectionPositionUs + anchorStartOffsetUs

        @Suppress("UNUSED_PARAMETER")
        internal fun sequenceEpochResetHighWaterUs(
            previousDecodedUntilUs: Long,
            playerPositionUs: Long,
        ): Long = playerPositionUs

        private const val DEFAULT_MAX_SEGMENTS_PER_ITERATION = 5
    }
}
