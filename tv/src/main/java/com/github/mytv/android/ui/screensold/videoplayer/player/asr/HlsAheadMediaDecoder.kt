package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import androidx.media3.common.util.UnstableApi
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Logger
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
    /** 与可见播放器共用的分片缓存：下完的完整媒体分片放进去，可见播放器不再重复下载 */
    private val segmentCache: AheadSegmentCache? = null,
) : MediaAheadDecoder {
    private val logger = Logger.create("HlsAheadMediaDecoder")
    private val segmentCacheGeneration = segmentCache?.generation ?: 0L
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
    private val requestLock = Any()
    private val processedSequences = linkedSetOf<Long>()
    private val initSegmentCache = mutableMapOf<String, ByteArray>()
    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)
    private var job: Job? = null
    private var consecutiveEmptyIterations = 0
    private var resetGeneration = 0L
    private var requestEpoch = 0L
    private var closed = false
    private var inFlightResponse: AheadHttpResponse? = null

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
    override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()

    override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
        val newJob = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            while (isActive && currentUnsupportedReason() == null) {
                runIteration(frameSink)
                delay(1_000L)
            }
        }
        val accepted = synchronized(requestLock) {
            if (closed || job?.isActive == true) {
                false
            } else {
                job = newJob
                true
            }
        }
        if (!accepted) {
            newJob.cancel()
            return
        }
        _events.tryEmit(AheadDecoderEvent.Active)
        newJob.start()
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
        val response = synchronized(requestLock) {
            if (closed) return
            closed = true
            requestEpoch++
            inFlightResponse.also { inFlightResponse = null }
        }
        // Cancel the in-flight response first so a blocked read wakes up before the decode job is cancelled.
        response?.cancel()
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

        val playlistText = fetchBytes(
            playlistUrl,
            byteRange = null,
            mode = AheadRequestMode.BLOCKING_PLAYLIST,
        )?.toString(Charsets.UTF_8)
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
            val encrypted = playlist.segments.any { it.encryption != null } ||
                reason?.contains("encrypt", ignoreCase = true) == true
            if (!setUnsupportedReason(reason, iterationGeneration, encrypted)) return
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
            val segmentBytes = fetchBytes(segment.url, segment.byteRange, cacheAsSegment = true)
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

    private suspend fun getCachedInitBytes(init: HlsInitSegment, generation: Long): ByteArray? {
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

    private fun setUnsupportedReason(
        reason: String?,
        generation: Long,
        encrypted: Boolean = false,
    ): Boolean = synchronized(stateLock) {
        if (resetGeneration != generation) {
            false
        } else {
            unsupportedReason = reason
            if (reason != null) {
                // 加密单独报类型：Media3 内核据此改走能解密的旁路，而不是回退
                val failure = if (encrypted) EncryptionOrDrmFailure(reason) else UnsupportedMediaFailure(reason)
                _events.tryEmit(AheadDecoderEvent.Failure(failure))
            }
            true
        }
    }

    private fun currentUnsupportedReason(): String? = synchronized(stateLock) { unsupportedReason }

    private fun isCurrentGeneration(generation: Long): Boolean = synchronized(stateLock) {
        resetGeneration == generation
    }

    internal suspend fun fetchBytes(
        url: String,
        byteRange: HlsByteRange?,
        mode: AheadRequestMode = AheadRequestMode.NORMAL,
        cacheAsSegment: Boolean = false,
    ): ByteArray? {
        val range = byteRange?.toAheadByteRange() ?: if (byteRange == null) null else return null
        val requestEpoch = synchronized(requestLock) {
            if (closed || inFlightResponse != null) return null
            this.requestEpoch++
            this.requestEpoch
        }
        val request = try {
            AheadHttpRequest(
                uri = URI(url),
                range = range,
                inheritedHeaders = source.inheritedHeaders,
                sensitiveHeaderNames = source.sensitiveHeaderNames,
                mode = mode,
            )
        } catch (_: Exception) {
            return null
        }
        var response: AheadHttpResponse? = null
        try {
            val returned = source.httpClient.request(request)
            if (!registerResponse(requestEpoch, returned)) return null
            response = returned
            val bytes = readResponseBytes(returned, range) ?: return null
            if (!ownsResponse(requestEpoch, returned)) return null
            if (cacheAsSegment) {
                // 键用请求地址（可见播放器按播放列表里的同一地址请求）；只存媒体分片，播放列表与初始化段不存
                segmentCache?.put(
                    generation = segmentCacheGeneration,
                    url = url,
                    offset = range?.offset ?: 0L,
                    body = bytes,
                    completeResource = range == null,
                    contentType = singleHeaderValue(returned, "Content-Type"),
                )
            }
            return bytes
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        } finally {
            response?.let {
                clearResponse(it)
                closeSafely(it)
            }
        }
    }

    private fun HlsByteRange.toAheadByteRange(): AheadByteRange? {
        val start = offset ?: 0L
        if (start < 0L || length <= 0L || length > Int.MAX_VALUE.toLong()) return null
        if (start > Long.MAX_VALUE - (length - 1L)) return null
        return AheadByteRange(offset = start, length = length)
    }

    private fun registerResponse(epoch: Long, response: AheadHttpResponse): Boolean {
        val accepted = synchronized(requestLock) {
            if (!closed && requestEpoch == epoch && inFlightResponse == null) {
                inFlightResponse = response
                true
            } else {
                false
            }
        }
        if (!accepted) {
            response.cancel()
            closeSafely(response)
        }
        return accepted
    }

    private fun ownsResponse(epoch: Long, response: AheadHttpResponse): Boolean = synchronized(requestLock) {
        !closed && requestEpoch == epoch && inFlightResponse === response
    }

    private fun clearResponse(response: AheadHttpResponse) {
        synchronized(requestLock) {
            if (inFlightResponse === response) inFlightResponse = null
        }
    }

    private fun readResponseBytes(
        response: AheadHttpResponse,
        range: AheadByteRange?,
    ): ByteArray? {
        return if (range == null) {
            if (response.status !in 200..299 || response.status == 206) return null
            readToEnd(response.byteStream)?.takeIf { body ->
                hasExpectedContentLength(response, body.size.toLong())
            }
        } else {
            when (response.status) {
                206 -> readExactPartialResponse(response, range)
                200 -> readRangeFromFullResponse(response, range)
                else -> null
            }
        }
    }

    private fun readExactPartialResponse(
        response: AheadHttpResponse,
        range: AheadByteRange,
    ): ByteArray? {
        val end = range.offset + range.length - 1L
        val contentRange = singleHeaderValue(response, "Content-Range") ?: return null
        val match = CONTENT_RANGE_PATTERN.matchEntire(contentRange.trim()) ?: return null
        if (match.groupValues[1].toLongOrNull() != range.offset ||
            match.groupValues[2].toLongOrNull() != end ||
            !hasExpectedContentLength(response, range.length)
        ) return null
        return readExactly(response.byteStream, range.length, requireEof = true)
    }

    private fun readRangeFromFullResponse(
        response: AheadHttpResponse,
        range: AheadByteRange,
    ): ByteArray? {
        val minimumBodyLength = range.offset + range.length
        if (!declaredContentLengthCovers(response, minimumBodyLength)) return null
        if (!skipExactly(response.byteStream, range.offset)) return null
        return readExactly(response.byteStream, range.length, requireEof = false)
    }

    private fun readToEnd(input: java.io.InputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return output.toByteArray()
            if (read > 0) output.write(buffer, 0, read)
        }
    }

    private fun readExactly(
        input: java.io.InputStream,
        length: Long,
        requireEof: Boolean,
    ): ByteArray? {
        val output = ByteArray(length.toInt())
        var offset = 0
        while (offset < output.size) {
            val read = input.read(output, offset, output.size - offset)
            if (read < 0) return null
            if (read > 0) offset += read
        }
        if (requireEof && input.read() >= 0) return null
        return output
    }

    private fun skipExactly(input: java.io.InputStream, length: Long): Boolean {
        var remaining = length
        val buffer = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) return false
            if (read > 0) remaining -= read
        }
        return true
    }

    private fun hasExpectedContentLength(response: AheadHttpResponse, expected: Long): Boolean {
        val values = headerValues(response, "Content-Length") ?: return true
        return values.singleOrNull()?.trim()?.toLongOrNull() == expected
    }

    private fun declaredContentLengthCovers(response: AheadHttpResponse, minimum: Long): Boolean {
        val values = headerValues(response, "Content-Length") ?: return true
        val declared = values.singleOrNull()?.trim()?.toLongOrNull() ?: return false
        return declared >= minimum
    }

    private fun singleHeaderValue(response: AheadHttpResponse, name: String): String? =
        headerValues(response, name)?.singleOrNull()

    private fun headerValues(response: AheadHttpResponse, name: String): List<String>? =
        response.responseHeaders.entries.firstOrNull { (headerName, _) ->
            headerName.equals(name, ignoreCase = true)
        }?.value

    private fun closeSafely(response: AheadHttpResponse) {
        try {
            response.close()
        } catch (_: Exception) {
            // Response closure is best effort and must not mask cancellation or the fetch result.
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

        private val CONTENT_RANGE_PATTERN = Regex(
            "bytes\\s+(\\d+)-(\\d+)/(?:\\d+|\\*)",
            RegexOption.IGNORE_CASE,
        )
        private const val DEFAULT_MAX_SEGMENTS_PER_ITERATION = 5
    }
}
