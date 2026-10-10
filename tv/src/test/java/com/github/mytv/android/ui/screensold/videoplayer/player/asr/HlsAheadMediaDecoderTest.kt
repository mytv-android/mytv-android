package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAheadMediaDecoderTest {
    @Test
    fun rangeRequestCarriesSourceHeadersSensitiveNamesAndExactRange() = runBlocking {
        val response = response(
            status = 206,
            body = byteArrayOf(2, 3),
            headers = mapOf(
                "cOnTeNt-RaNgE" to listOf("bytes 2-3/8"),
                "Content-Length" to listOf("2"),
            ),
        )
        val transport = RecordingTransport(response)
        val source = source(
            transport = transport,
            inheritedHeaders = mapOf("Authorization" to "Bearer secret", "X-Custom" to "value"),
            sensitiveHeaderNames = setOf("Authorization"),
        )
        val decoder = decoder(source)

        val bytes = decoder.fetchBytes(
            "https://cdn.example.com/segment.ts",
            HlsByteRange(length = 2L, offset = 2L),
        )

        assertArrayEquals(byteArrayOf(2, 3), checkNotNull(bytes))
        assertEquals(1, transport.requests.size)
        assertEquals(source.inheritedHeaders, transport.requests.single().inheritedHeaders)
        assertEquals(source.sensitiveHeaderNames, transport.requests.single().sensitiveHeaderNames)
        assertEquals(AheadByteRange(offset = 2L, length = 2L), transport.requests.single().range)
        assertTrue(response.closed)
    }

    @Test
    fun range206RequiresExactContentRangeAndBodyLength() = runBlocking {
        val wrongRange = response(
            status = 206,
            body = byteArrayOf(2, 3),
            headers = mapOf("Content-Range" to listOf("bytes 1-2/8")),
        )
        val truncated = response(
            status = 206,
            body = byteArrayOf(2),
            headers = mapOf("Content-Range" to listOf("bytes 2-3/8")),
        )

        assertNull(
            decoder(source(RecordingTransport(wrongRange))).fetchBytes(
                "https://cdn.example.com/segment.ts",
                HlsByteRange(length = 2L, offset = 2L),
            ),
        )
        assertNull(
            decoder(source(RecordingTransport(truncated))).fetchBytes(
                "https://cdn.example.com/segment.ts",
                HlsByteRange(length = 2L, offset = 2L),
            ),
        )
        assertTrue(wrongRange.closed)
        assertTrue(truncated.closed)
    }

    @Test
    fun range200FallbackSkipsOffsetAndReadsOnlyRequestedLength() = runBlocking {
        val response = response(
            status = 200,
            body = byteArrayOf(0, 1, 2, 3, 4),
            headers = mapOf("Content-Length" to listOf("5")),
        )

        val bytes = decoder(source(RecordingTransport(response))).fetchBytes(
            "https://cdn.example.com/segment.ts",
            HlsByteRange(length = 2L, offset = 2L),
        )

        assertArrayEquals(byteArrayOf(2, 3), checkNotNull(bytes))
        assertTrue(response.closed)
    }

    @Test
    fun malformedRangesAreRejectedBeforeTransport() = runBlocking {
        val transport = RecordingTransport(response(status = 206, body = byteArrayOf(1)))
        val decoder = decoder(source(transport))

        assertNull(
            decoder.fetchBytes(
                "https://cdn.example.com/segment.ts",
                HlsByteRange(length = 1L, offset = -1L),
            ),
        )
        assertNull(
            decoder.fetchBytes(
                "https://cdn.example.com/segment.ts",
                HlsByteRange(length = 0L, offset = 0L),
            ),
        )
        assertNull(
            decoder.fetchBytes(
                "https://cdn.example.com/segment.ts",
                HlsByteRange(length = 2L, offset = Long.MAX_VALUE),
            ),
        )
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun unexpectedPartialAndNonSuccessResponsesAreClosed() = runBlocking {
        val unexpectedPartial = response(
            status = 206,
            body = byteArrayOf(1),
            headers = mapOf("Content-Range" to listOf("bytes 0-0/1")),
        )
        val nonSuccess = response(status = 404, body = byteArrayOf(1))

        assertNull(
            decoder(source(RecordingTransport(unexpectedPartial))).fetchBytes(
                "https://cdn.example.com/playlist.m3u8",
                null,
            ),
        )
        assertNull(
            decoder(source(RecordingTransport(nonSuccess))).fetchBytes(
                "https://cdn.example.com/playlist.m3u8",
                null,
            ),
        )
        assertTrue(unexpectedPartial.closed)
        assertTrue(nonSuccess.closed)
    }

    @Test
    fun declaredContentLengthMismatchIsRejectedAndClosed() = runBlocking {
        val response = response(
            status = 200,
            body = byteArrayOf(1),
            headers = mapOf("Content-Length" to listOf("2")),
        )

        assertNull(
            decoder(source(RecordingTransport(response))).fetchBytes(
                "https://cdn.example.com/playlist.m3u8",
                null,
            ),
        )
        assertTrue(response.closed)
    }

    @Test
    fun closeCancelsAndClosesBlockedResponseBody() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val response = RecordingResponse(
            status = 200,
            body = BlockingInputStream(entered, release),
        )
        val decoder = decoder(source(RecordingTransport(response)))
        val fetch = async(Dispatchers.Default) {
            decoder.fetchBytes("https://cdn.example.com/playlist.m3u8", null)
        }
        assertTrue(entered.await(1, TimeUnit.SECONDS))

        decoder.close()

        assertNull(fetch.await())
        assertTrue(response.cancelled)
        assertTrue(response.closed)
    }

    @Test
    fun responseReturnedAfterCloseIsRejectedCancelledAndClosed() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val response = response(status = 200, body = byteArrayOf(1))
        val transport = DelayedTransport(response, entered, release)
        val decoder = decoder(source(transport))
        val fetch = async(Dispatchers.Default) {
            decoder.fetchBytes("https://cdn.example.com/playlist.m3u8", null)
        }
        assertTrue(entered.await(1, TimeUnit.SECONDS))

        decoder.close()
        release.countDown()

        assertNull(fetch.await())
        assertTrue(response.cancelled)
        assertTrue(response.closed)
    }

    @Test
    fun keepsEstablishedSequenceTimelineWhenLivePlaylistEnds() {
        assertTrue(
            HlsAheadMediaDecoder.shouldUseSequencePts(
                hasEndList = true,
                usesProgramDateTime = false,
                hasEstablishedSequenceTimeline = true,
            ),
        )
    }

    @Test
    fun initiallyEndedPlaylistKeepsPlaylistRelativeMapping() {
        assertFalse(
            HlsAheadMediaDecoder.shouldUseSequencePts(
                hasEndList = true,
                usesProgramDateTime = false,
                hasEstablishedSequenceTimeline = false,
            ),
        )
    }

    @Test
    fun programDateTimePlaylistDoesNotUseSequenceTimeline() {
        assertFalse(
            HlsAheadMediaDecoder.shouldUseSequencePts(
                hasEndList = false,
                usesProgramDateTime = true,
                hasEstablishedSequenceTimeline = true,
            ),
        )
    }

    @Test
    fun relocationUsesRawPlayerPositionForSelectionTarget() {
        assertEquals(
            10_000_000L,
            HlsAheadMediaDecoder.selectionTargetUs(
                selectionPositionUs = 10_000_000L,
                leadTimeUs = 2_700_000L,
            ),
        )
    }

    @Test
    fun relocationUsesPlaylistRelativePositionForSelectionTarget() {
        val selectionPositionUs = 2_386_000L

        assertEquals(
            selectionPositionUs,
            HlsAheadMediaDecoder.selectionTargetUs(
                selectionPositionUs = selectionPositionUs,
                leadTimeUs = 2_700_000L,
            ),
        )
    }

    @Test
    fun rolledNoPdtRelocationSelectsWindowSegmentAndAnchorsPeriodTimeline() {
        val playlist = HlsMediaPlaylist(
            mediaSequence = 100L,
            targetDurationUs = 4_000_000L,
            hasEndList = false,
            segments = List(3) { index ->
                HlsMediaSegment(
                    url = "https://example.com/${100 + index}.ts",
                    sequence = 100L + index,
                    durationUs = 4_000_000L,
                    startOffsetUs = index * 4_000_000L,
                    programDateTimeUs = null,
                    byteRange = null,
                    initSegment = null,
                    encryption = null,
                )
            },
        )
        val playerPositionUs = 11_535_000L
        val selectionPositionUs = 2_386_000L
        val startSegment = HlsAheadSegmentSelector.findAtOrAfter(
            playlist = playlist,
            targetUs = selectionPositionUs,
            timelineStartUs = 0L,
        )!!
        val mappingTargetUs = HlsAheadMediaDecoder.sequenceAnchorTargetUs(
            playerPositionUs = playerPositionUs,
            selectionPositionUs = selectionPositionUs,
            anchorStartOffsetUs = startSegment.startOffsetUs,
        )

        assertEquals(100L, startSegment.sequence)
        assertEquals(9_149_000L, mappingTargetUs)
        assertEquals(
            9_149_000L,
            HlsSequencePtsTracker().resolveTimelineStartUs(
                playlist = playlist,
                anchor = startSegment,
                targetUs = mappingTargetUs,
            ),
        )
    }

    @Test
    fun relocationUsesLeadTimeOnlyForPriorityEnd() {
        assertEquals(
            12_700_000L,
            HlsAheadMediaDecoder.priorityEndUs(
                playerPositionUs = 10_000_000L,
                leadTimeUs = 2_700_000L,
            ),
        )
    }

    @Test
    fun sequenceAnchorPreservesPlayerOffsetWithinSelectedSegment() {
        assertEquals(
            9_149_000L,
            HlsAheadMediaDecoder.sequenceAnchorTargetUs(
                playerPositionUs = 11_535_000L,
                selectionPositionUs = 2_386_000L,
                anchorStartOffsetUs = 0L,
            ),
        )
        assertEquals(
            9_149_000L,
            HlsAheadMediaDecoder.sequenceAnchorTargetUs(
                playerPositionUs = 11_535_000L,
                selectionPositionUs = 6_386_000L,
                anchorStartOffsetUs = 4_000_000L,
            ),
        )
    }

    @Test
    fun sequenceEpochResetReanchorsOldHighWaterAtRawPlayerPosition() {
        val oldDecodedUntilUs = 30_000_000L
        val playerPositionUs = 10_000_000L

        assertTrue(oldDecodedUntilUs > playerPositionUs)
        assertEquals(
            playerPositionUs,
            HlsAheadMediaDecoder.sequenceEpochResetHighWaterUs(
                previousDecodedUntilUs = oldDecodedUntilUs,
                playerPositionUs = playerPositionUs,
            ),
        )
    }

    private fun decoder(source: HlsAheadSource) = HlsAheadMediaDecoder(
        source = source,
        playlistUrl = source.uri,
        scope = CoroutineScope(Dispatchers.Unconfined),
        playbackPositionsUsProvider = { 0L to 0L },
        leadTimeUsProvider = { 0L },
    )

    private fun source(
        transport: AheadHttpTransport,
        inheritedHeaders: Map<String, String> = emptyMap(),
        sensitiveHeaderNames: Set<String> = emptySet(),
    ) = HlsAheadSource(
        uri = "https://cdn.example.com/playlist.m3u8",
        httpClient = AheadHttpClient(transport),
        hasLicenseOrDrm = false,
        hlsEvidence = true,
        inheritedHeaders = inheritedHeaders,
        sensitiveHeaderNames = sensitiveHeaderNames,
    )

    private fun response(
        status: Int,
        body: ByteArray,
        headers: Map<String, List<String>> = emptyMap(),
    ) = RecordingResponse(
        status = status,
        body = ByteArrayInputStream(body),
        headers = headers,
    )

    private class RecordingTransport(
        private val response: AheadHttpResponse,
    ) : AheadHttpTransport {
        val requests = mutableListOf<AheadHttpRequest>()

        override suspend fun execute(request: AheadHttpRequest): AheadHttpResponse {
            requests += request
            return response
        }
    }

    private class DelayedTransport(
        private val response: AheadHttpResponse,
        private val entered: CountDownLatch,
        private val release: CountDownLatch,
    ) : AheadHttpTransport {
        override suspend fun execute(request: AheadHttpRequest): AheadHttpResponse {
            entered.countDown()
            release.await(1, TimeUnit.SECONDS)
            return response
        }
    }

    private class RecordingResponse(
        override val status: Int,
        private val body: InputStream,
        private val headers: Map<String, List<String>> = emptyMap(),
    ) : AheadHttpResponse {
        override val finalUri: URI = URI("https://cdn.example.com/final")
        override val responseHeaders: Map<String, List<String>> get() = headers
        override val byteStream: InputStream get() = body
        var cancelled = false
            private set
        var closed = false
            private set

        override fun cancel() {
            cancelled = true
            body.close()
        }

        override fun close() {
            closed = true
            body.close()
        }
    }

    private class BlockingInputStream(
        private val entered: CountDownLatch,
        private val release: CountDownLatch,
    ) : InputStream() {
        override fun read(): Int {
            entered.countDown()
            release.await(1, TimeUnit.SECONDS)
            if (release.count == 0L) throw java.io.IOException("cancelled")
            return -1
        }

        override fun close() {
            release.countDown()
        }
    }
}
