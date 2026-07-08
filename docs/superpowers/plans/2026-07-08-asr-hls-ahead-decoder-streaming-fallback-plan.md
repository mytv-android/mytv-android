# ASR HLS Ahead Decoder + Streaming Fallback Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build Media3 HLS active future-audio decoding for ASR leading subtitles and automatically prefer an already-downloaded streaming ASR model when active HLS ahead decoding is unavailable or fails.

**Architecture:** Keep playback unchanged and add a separate active HLS ahead decoder that fetches playlists, chooses future segments near `currentPosition + leadTime`, decodes up to 5 segments per loop, and feeds `AudioFrame`s into the existing `AsrPipeline`. Keep ASR model fallback playback-local: do not rewrite the user's saved model setting; resolve an effective model for the current playback session. Subtitle display stays PTS-gated in ahead mode and never pauses playback.

**Tech Stack:** Android Kotlin, Media3/ExoPlayer, `MediaExtractor` + `MediaCodec`, Kotlin Coroutines/SharedFlow, Jetpack Compose settings UI, existing `Configs`/`SpState`, sherpa-onnx offline and online ASR engines.

## Global Constraints

- Do not compile the project locally.
- After code changes, re-read every modified file and statically verify imports, types, wiring, Compose context, and unused symbols.
- After a task's static check passes, stage only relevant files and commit on the current branch.
- Do not create or switch branches.
- Keep changes surgical; do not refactor unrelated code.
- TV settings UI interactions must continue using existing `SettingsListItem`/`Surface` `onSelect` patterns, not raw `onClick` buttons.
- `videoPlayerASRLeadTimeMs` means future decode start offset (`current + leadTime`), not subtitle display offset.
- If `current + leadTime` is not available in the current playlist, select the farthest available future segment range.
- Each HLS ahead decode loop must process at most 5 segments.
- Playback must never be automatically paused or held for subtitle alignment.
- If the subtitle for the current PTS is not ready, show no ASR subtitle rather than stale text.

---

## File Structure

- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaAheadDecoder.kt`
  - Defines the active ahead decoder interface consumed by `Media3VideoPlayer`.
- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylist.kt`
  - Holds pure Kotlin data classes for media playlists, segments, byte ranges, init segments, and encryption metadata.
- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParser.kt`
  - Parses HLS media playlists and reports master/encrypted playlists as unsupported metadata.
- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt`
  - Pure Kotlin segment selection logic: target segment, farthest-future fallback, max 5 segments, processed-set skipping.
- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaSegmentAudioDecoder.kt`
  - Reuses the current `Media3SourceTapAudioTap` extractor/codec approach for byte arrays, adds optional fMP4 init bytes and caller-provided PTS mapping.
- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt`
  - Fetches playlist/segments through Media3 `DataSource`, selects future segments, decodes them, emits `AudioFrame`s, and reports fallback reasons.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/Media3SourceTapAudioTap.kt`
  - Replace duplicated private decode code with `MediaSegmentAudioDecoder.decodeSegment`.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/ASRModelManager.kt`
  - Add a helper to find an already-downloaded streaming model.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
  - Add persisted `videoPlayerASRAutoStreamingFallback` defaulting to `true`, including `KEY`, `toPartial`, `fromPartial`, and `Partial`.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt`
  - Add a streaming fallback toggle and update leading/lead-time copy.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`
  - Wire the new fallback setting into the ASR settings screen.
- Modify `tv/src/main/res/values/strings.xml` and `tv/src/main/res/values-en/strings.xml`
  - Add/update strings for active ahead decoding and streaming fallback.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`
  - Orchestrate A vs B: effective ASR model selection, active ahead decoder lifecycle, passive SourceTap fallback, renderer tap restoration, and logs.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`
  - Apply playback-local streaming model fallback when A is not applicable.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt`
  - Apply playback-local streaming model fallback when A is not applicable, without promising VLC PCM improvements.
- Optional test files if adding `testImplementation(libs.junit)` to `tv/build.gradle.kts` is acceptable during implementation:
  - `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParserTest.kt`
  - `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelectorTest.kt`

---

### Task 1: Add HLS playlist model and parser

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylist.kt`
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParser.kt`

**Interfaces:**
- Produces:
  - `data class HlsMediaPlaylist(...)`
  - `data class HlsMediaSegment(...)`
  - `data class HlsByteRange(...)`
  - `data class HlsInitSegment(...)`
  - `data class HlsEncryption(...)`
  - `class HlsMediaPlaylistParser { fun parse(baseUrl: String, text: String): HlsMediaPlaylist? }`

- [ ] **Step 1: Create playlist data classes**

Write `HlsMediaPlaylist.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

data class HlsMediaPlaylist(
    val mediaSequence: Long,
    val targetDurationUs: Long?,
    val hasEndList: Boolean,
    val segments: List<HlsMediaSegment>,
    val unsupportedReason: String? = null,
) {
    val isSupported: Boolean get() = unsupportedReason == null
}

data class HlsMediaSegment(
    val url: String,
    val sequence: Long,
    val durationUs: Long,
    val startOffsetUs: Long,
    val programDateTimeUs: Long?,
    val byteRange: HlsByteRange?,
    val initSegment: HlsInitSegment?,
    val encryption: HlsEncryption?,
) {
    val endOffsetUs: Long get() = startOffsetUs + durationUs
}

data class HlsByteRange(
    val length: Long,
    val offset: Long?,
)

data class HlsInitSegment(
    val url: String,
    val byteRange: HlsByteRange?,
)

data class HlsEncryption(
    val method: String,
)
```

- [ ] **Step 2: Create the parser skeleton and helpers**

Write `HlsMediaPlaylistParser.kt` with this structure:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import java.net.URI
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong

class HlsMediaPlaylistParser {
    fun parse(baseUrl: String, text: String): HlsMediaPlaylist? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != "#EXTM3U") return null
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            return HlsMediaPlaylist(0L, null, false, emptyList(), "master playlist is unsupported")
        }

        var mediaSequence = 0L
        var targetDurationUs: Long? = null
        var hasEndList = false
        var nextDurationUs: Long? = null
        var nextProgramDateTimeUs: Long? = null
        var currentInitSegment: HlsInitSegment? = null
        var nextByteRange: HlsByteRange? = null
        var currentEncryption: HlsEncryption? = null
        var startOffsetUs = 0L
        var lastByteRangeEnd: Long? = null
        val segments = mutableListOf<HlsMediaSegment>()
        var unsupportedReason: String? = null

        for (line in lines.drop(1)) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').toLongOrNull() ?: mediaSequence
                }
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    targetDurationUs = secondsToUs(line.substringAfter(':'))
                }
                line == "#EXT-X-ENDLIST" -> hasEndList = true
                line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> {
                    nextProgramDateTimeUs = parseProgramDateTimeUs(line.substringAfter(':'))
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    currentInitSegment = parseMap(baseUrl, line.substringAfter(':'))
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    nextByteRange = parseByteRange(line.substringAfter(':'), lastByteRangeEnd)
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = parseAttributeList(line.substringAfter(':'))["METHOD"]?.uppercase().orEmpty()
                    currentEncryption = if (method.isBlank() || method == "NONE") null else HlsEncryption(method)
                    if (currentEncryption != null) unsupportedReason = "encrypted HLS is unsupported: $method"
                }
                line.startsWith("#EXTINF:") -> {
                    nextDurationUs = secondsToUs(line.substringAfter(':').substringBefore(','))
                }
                !line.startsWith("#") -> {
                    val durationUs = nextDurationUs ?: 0L
                    val segment = HlsMediaSegment(
                        url = resolveUrl(baseUrl, line),
                        sequence = mediaSequence + segments.size,
                        durationUs = durationUs,
                        startOffsetUs = startOffsetUs,
                        programDateTimeUs = nextProgramDateTimeUs,
                        byteRange = nextByteRange,
                        initSegment = currentInitSegment,
                        encryption = currentEncryption,
                    )
                    segments += segment
                    startOffsetUs += durationUs
                    lastByteRangeEnd = segment.byteRange?.let { range ->
                        (range.offset ?: 0L) + range.length
                    }
                    nextDurationUs = null
                    nextProgramDateTimeUs = null
                    nextByteRange = null
                }
            }
        }

        return HlsMediaPlaylist(
            mediaSequence = mediaSequence,
            targetDurationUs = targetDurationUs,
            hasEndList = hasEndList,
            segments = segments,
            unsupportedReason = unsupportedReason,
        )
    }

    private fun secondsToUs(raw: String): Long = (raw.toDoubleOrNull() ?: 0.0).let {
        (it * 1_000_000.0).roundToLong()
    }

    private fun parseProgramDateTimeUs(raw: String): Long? = try {
        OffsetDateTime.parse(raw).toInstant().toEpochMilli() * 1000L
    } catch (_: DateTimeParseException) {
        null
    }

    private fun parseByteRange(raw: String, previousEnd: Long?): HlsByteRange? {
        val length = raw.substringBefore('@').toLongOrNull() ?: return null
        val explicitOffset = raw.substringAfter('@', missingDelimiterValue = "").toLongOrNull()
        return HlsByteRange(length, explicitOffset ?: previousEnd)
    }

    private fun parseMap(baseUrl: String, raw: String): HlsInitSegment? {
        val attrs = parseAttributeList(raw)
        val uri = attrs["URI"] ?: return null
        val byteRange = attrs["BYTERANGE"]?.let { parseByteRange(it, null) }
        return HlsInitSegment(resolveUrl(baseUrl, uri), byteRange)
    }

    private fun parseAttributeList(raw: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var start = 0
        var inQuotes = false
        for (i in raw.indices) {
            if (raw[i] == '"') inQuotes = !inQuotes
            if (raw[i] == ',' && !inQuotes) {
                putAttribute(raw.substring(start, i), result)
                start = i + 1
            }
        }
        putAttribute(raw.substring(start), result)
        return result
    }

    private fun putAttribute(part: String, target: MutableMap<String, String>) {
        val key = part.substringBefore('=', missingDelimiterValue = "").trim()
        if (key.isBlank()) return
        val value = part.substringAfter('=', missingDelimiterValue = "").trim().trim('"')
        target[key.uppercase()] = value
    }

    private fun resolveUrl(baseUrl: String, child: String): String = try {
        URI(baseUrl).resolve(child).toString()
    } catch (_: Exception) {
        child
    }
}
```

- [ ] **Step 3: Static-check parser behavior**

Re-read both new files and verify:

```text
- `parse` returns null for non-HLS text.
- Master playlists produce `unsupportedReason = "master playlist is unsupported"`.
- `#EXT-X-KEY` methods other than NONE produce non-null `unsupportedReason`.
- Relative segment and map URLs resolve against `baseUrl`.
- Segment `startOffsetUs` accumulates `#EXTINF` durations.
- `programDateTimeUs` uses epoch microseconds.
```

- [ ] **Step 4: Commit Task 1**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylist.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParser.kt"
git commit -m "feat: parse HLS media playlists for ASR ahead decoding"
```

Expected: commit succeeds on the current branch.

---

### Task 2: Add pure segment selection logic

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt`

**Interfaces:**
- Consumes: `HlsMediaPlaylist`, `HlsMediaSegment` from Task 1.
- Produces:
  - `object HlsAheadSegmentSelector`
  - `fun select(playlist: HlsMediaPlaylist, targetUs: Long, timelineStartUs: Long, processedSequences: Set<Long>, maxSegments: Int): List<HlsMediaSegment>`

- [ ] **Step 1: Create selector**

Write `HlsAheadSegmentSelector.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

object HlsAheadSegmentSelector {
    fun select(
        playlist: HlsMediaPlaylist,
        targetUs: Long,
        timelineStartUs: Long,
        processedSequences: Set<Long>,
        maxSegments: Int,
    ): List<HlsMediaSegment> {
        if (maxSegments <= 0) return emptyList()
        val candidates = playlist.segments.filter { it.sequence !in processedSequences }
        if (candidates.isEmpty()) return emptyList()

        val targetRelativeUs = targetUs - timelineStartUs
        val targetIndex = candidates.indexOfFirst { segment ->
            targetRelativeUs in segment.startOffsetUs until segment.endOffsetUs || segment.startOffsetUs >= targetRelativeUs
        }

        val startIndex = if (targetIndex >= 0) {
            targetIndex
        } else {
            (candidates.size - maxSegments).coerceAtLeast(0)
        }

        return candidates.drop(startIndex).take(maxSegments)
    }
}
```

- [ ] **Step 2: Static-check selector semantics**

Re-read the file and verify:

```text
- If `targetUs - timelineStartUs` is inside a segment, selection starts there.
- If `targetUs - timelineStartUs` is before the next available unprocessed segment, selection starts at that next segment.
- If `targetUs - timelineStartUs` is beyond the current playlist horizon, selection starts at the farthest available future range: the last `maxSegments` unprocessed candidates.
- The result never exceeds `maxSegments`.
- Processed sequences are not selected again.
```

- [ ] **Step 3: Commit Task 2**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt"
git commit -m "feat: select future HLS segments for ASR ahead decoding"
```

Expected: commit succeeds.

---

### Task 3: Extract reusable media segment audio decoding

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaSegmentAudioDecoder.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/Media3SourceTapAudioTap.kt`

**Interfaces:**
- Consumes: `AudioFrame`.
- Produces:
  - `object MediaSegmentAudioDecoder`
  - `suspend fun decodeSegment(segmentBytes: ByteArray, initSegmentBytes: ByteArray?, ptsMapper: (rawPtsUs: Long) -> Long, emitFrame: (AudioFrame) -> Unit): Int`

- [ ] **Step 1: Create `MediaSegmentAudioDecoder` from current tap decoder**

Write `MediaSegmentAudioDecoder.kt` by moving the extractor/codec implementation currently inside `Media3SourceTapAudioTap.decodeSegment`, with these differences:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.isActive

object MediaSegmentAudioDecoder {
    suspend fun decodeSegment(
        segmentBytes: ByteArray,
        initSegmentBytes: ByteArray?,
        ptsMapper: (rawPtsUs: Long) -> Long,
        emitFrame: (AudioFrame) -> Unit,
    ): Int {
        val mediaBytes = if (initSegmentBytes != null) initSegmentBytes + segmentBytes else segmentBytes
        if (!looksLikeSupportedMedia(mediaBytes)) return 0

        val extractor = MediaExtractor()
        val dataSource = object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                val pos = position.toInt()
                if (pos >= mediaBytes.size) return -1
                val available = mediaBytes.size - pos
                val toRead = minOf(size, available)
                System.arraycopy(mediaBytes, pos, buffer, offset, toRead)
                return toRead
            }
            override fun getSize(): Long = mediaBytes.size.toLong()
            override fun close() {}
        }

        try {
            extractor.setDataSource(dataSource)
        } catch (_: Exception) {
            extractor.release()
            return 0
        }

        val audioIdx = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }

        if (audioIdx == null) {
            extractor.release()
            return 0
        }

        extractor.selectTrack(audioIdx)
        val format = extractor.getTrackFormat(audioIdx)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: run {
            extractor.release()
            return 0
        }

        val codec = try {
            MediaCodec.createDecoderByType(mime).also {
                it.configure(format, null, null, 0)
                it.start()
            }
        } catch (_: Exception) {
            extractor.release()
            return 0
        }

        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var emitted = 0

        try {
            while (coroutineContext.isActive) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: continue
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outIdx = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (outIdx >= 0) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            codec.releaseOutputBuffer(outIdx, false)
                            break
                        }
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(outIdx) ?: run {
                                codec.releaseOutputBuffer(outIdx, false)
                                continue
                            }
                            val pcm = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.get(pcm)
                            emitFrame(
                                AudioFrame(
                                    data = pcm,
                                    sampleRate = sampleRate,
                                    channelCount = channelCount,
                                    ptsUs = ptsMapper(info.presentationTimeUs),
                                )
                            )
                            emitted++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            extractor.release()
        }
        return emitted
    }

    private fun looksLikeSupportedMedia(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val firstByte = bytes[0].toInt() and 0xFF
        if (firstByte == 0x47) return true
        if (bytes.size < 8) return false
        val boxType = String(bytes, 4, 4, Charsets.US_ASCII)
        return boxType == "moof" || boxType == "ftyp" || boxType == "styp"
    }
}
```

- [ ] **Step 2: Update `Media3SourceTapAudioTap` to delegate decoding**

In `Media3SourceTapAudioTap.decodeSegment`, replace the extractor/codec body with:

```kotlin
    private suspend fun decodeSegment(segmentBytes: ByteArray) {
        MediaSegmentAudioDecoder.decodeSegment(
            segmentBytes = segmentBytes,
            initSegmentBytes = null,
            ptsMapper = ::rebasePts,
        ) { frame ->
            _frames.tryEmit(frame)
        }
    }
```

Then remove imports from `Media3SourceTapAudioTap.kt` that are no longer used:

```kotlin
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.coroutines.coroutineContext
```

Keep `@UnstableApi`, `DataSource`, coroutine, flow, channel, and logger imports.

- [ ] **Step 3: Static-check decoder extraction**

Re-read both files and verify:

```text
- `MediaSegmentAudioDecoder.decodeSegment` returns emitted frame count.
- `Media3SourceTapAudioTap` still implements `DataSource.Factory` and `AudioTap`.
- No deleted import is still referenced.
- No new import is missing.
- SourceTap behavior remains passive and unchanged except for shared decoder reuse.
```

- [ ] **Step 4: Commit Task 3**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaSegmentAudioDecoder.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/Media3SourceTapAudioTap.kt"
git commit -m "refactor: share ASR media segment audio decoder"
```

Expected: commit succeeds.

---

### Task 4: Add `MediaAheadDecoder` and `HlsAheadMediaDecoder`

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaAheadDecoder.kt`
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt`

**Interfaces:**
- Consumes:
  - `HlsMediaPlaylistParser.parse(baseUrl: String, text: String)`
  - `HlsAheadSegmentSelector.select(...)`
  - `MediaSegmentAudioDecoder.decodeSegment(...)`
- Produces:
  - `interface MediaAheadDecoder : AutoCloseable`
  - `class HlsAheadMediaDecoder(...) : MediaAheadDecoder`

- [ ] **Step 1: Create interface**

Write `MediaAheadDecoder.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.SharedFlow

interface MediaAheadDecoder : AutoCloseable {
    val frames: SharedFlow<AudioFrame>
    val decodedUntilUs: Long
    val unsupportedReason: String?
    val lastIterationSummary: String

    fun start()
    fun seekTo(positionUs: Long)
    override fun close()
}
```

- [ ] **Step 2: Create HLS decoder constructor and state**

Write `HlsAheadMediaDecoder.kt` with this header and properties:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import android.net.Uri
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
    private var timelineStartUs: Long? = null

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
```

- [ ] **Step 3: Add lifecycle methods**

Add inside the class:

```kotlin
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
        timelineStartUs = positionUs
    }

    override fun close() {
        job?.cancel()
        job = null
        processedSequences.clear()
        initSegmentCache.clear()
    }
```

- [ ] **Step 4: Add iteration logic**

Add inside the class:

```kotlin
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
            concreteError = "playlist fetch failed"
            recordIteration(playerPositionUs, leadTimeUs, targetUs, 0, 0, 0, 0, concreteError)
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

        val selected = HlsAheadSegmentSelector.select(
            playlist = playlist,
            targetUs = targetUs,
            timelineStartUs = timelineStartUs ?: playerPositionUs.also { timelineStartUs = it },
            processedSequences = processedSequences,
            maxSegments = maxSegmentsPerIteration,
        )
        selectedCount = selected.size

        for (segment in selected) {
            attemptedDecodeCount++
            val segmentBytes = fetchBytes(segment.url, segment.byteRange)
            if (segmentBytes == null) {
                concreteError = "segment fetch failed sequence=${segment.sequence}"
                continue
            }
            val initBytes = segment.initSegment?.let { init ->
                initSegmentCache.getOrPut(init.url + "#" + init.byteRange.toString()) {
                    fetchBytes(init.url, init.byteRange) ?: ByteArray(0)
                }.takeIf { it.isNotEmpty() }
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
                    val timelineBaseUs = timelineStartUs ?: playerPositionUs
                    val mapped = timelineBaseUs + segment.startOffsetUs + (rawPtsUs - first)
                    max(mapped, decodedUntilUs)
                },
            ) { frame ->
                decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
                _frames.tryEmit(frame)
            }
            if (segmentEmitted > 0) {
                emittedFrameCount += segmentEmitted
                processedSequences += segment.sequence
                decodedUntilUs = max(decodedUntilUs, segment.endOffsetUs)
            } else {
                concreteError = "decode produced no audio sequence=${segment.sequence}"
            }
        }

        if (emittedFrameCount == 0 && concreteError != null) {
            consecutiveEmptyIterations++
            if (consecutiveEmptyIterations >= 3) {
                unsupportedReason = concreteError
            }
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
```

- [ ] **Step 5: Add fetch and logging helpers**

Add inside the class:

```kotlin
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
    }
}
```

If the imports suggested in Step 2 include unused entries after implementation, remove them during the static check.

- [ ] **Step 6: Static-check HLS ahead decoder**

Re-read both new files and verify:

```text
- The class implements every `MediaAheadDecoder` member.
- `timelineStartUs` is set on first iteration/seek and used to compare media-timeline `targetUs` against playlist-relative segment offsets.
- `maxSegmentsPerIteration` defaults to 5.
- `targetUs = playerPositionUs + leadTimeUs`.
- The selector receives the processed sequence set and max segment count.
- `unsupportedReason` is set for invalid playlist, parser unsupported reason, or 3 empty failed iterations.
- `seekTo` clears processed state.
- `close` cancels the job and clears caches.
- Logs include all required observability fields from the spec.
- No playback pause/hold API is called.
```

- [ ] **Step 7: Commit Task 4**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaAheadDecoder.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt"
git commit -m "feat: add HLS ASR ahead media decoder"
```

Expected: commit succeeds.

---

### Task 5: Add streaming fallback config and settings UI

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt`
- Modify: `tv/src/main/res/values/strings.xml`
- Modify: `tv/src/main/res/values-en/strings.xml`

**Interfaces:**
- Produces: `Configs.videoPlayerASRAutoStreamingFallback: Boolean` default `true`.
- Produces ASR settings parameters:
  - `autoStreamingFallbackProvider: () -> Boolean = { true }`
  - `onAutoStreamingFallbackChanged: (Boolean) -> Unit = {}`

- [ ] **Step 1: Add config key and property**

In `Configs.KEY`, after `VIDEO_PLAYER_ASR_LEAD_TIME_MS`, add:

```kotlin
        /** 播放器 ASR 非领先路径自动优先流式模型 */
        VIDEO_PLAYER_ASR_AUTO_STREAMING_FALLBACK,
```

Near `videoPlayerASRLeadTimeMs`, add:

```kotlin
    /** 播放器 ASR 非领先路径自动优先流式模型 */
    var videoPlayerASRAutoStreamingFallback by SpState.boolean(
        KEY.VIDEO_PLAYER_ASR_AUTO_STREAMING_FALLBACK.name,
        true,
    )
```

- [ ] **Step 2: Add config sync fields**

In `toPartial()`, next to ASR fields, add:

```kotlin
            videoPlayerASRAutoStreamingFallback = videoPlayerASRAutoStreamingFallback,
```

In `fromPartial(configs: Partial)`, add:

```kotlin
        configs.videoPlayerASRAutoStreamingFallback?.let { videoPlayerASRAutoStreamingFallback = it }
```

In `data class Partial`, add:

```kotlin
        val videoPlayerASRAutoStreamingFallback: Boolean? = null,
```

- [ ] **Step 3: Add localized strings**

In `values/strings.xml`, add near other ASR strings:

```xml
    <string name="ui_player_view_asr_auto_streaming_fallback">非领先路径优先流式模型</string>
    <string name="ui_player_view_asr_auto_streaming_fallback_desc">当 HLS 主动领先不可用或失败时，优先使用已下载的流式 ASR 模型以降低字幕延迟；不会在播放中自动下载模型。</string>
```

In `values-en/strings.xml`, add:

```xml
    <string name="ui_player_view_asr_auto_streaming_fallback">Prefer streaming model outside ahead mode</string>
    <string name="ui_player_view_asr_auto_streaming_fallback_desc">When active HLS ahead decoding is unavailable or fails, prefer an already-downloaded streaming ASR model to reduce subtitle latency. Models are not downloaded during playback.</string>
```

Also update existing leading/lead-time descriptions so they do not imply early display. Use this wording:

```xml
    <string name="ui_player_view_asr_leading_subtitles_desc">Media3 HLS 会主动解码未来分片并提前识别；不提前显示字幕，不支持的流会自动回退。</string>
    <string name="ui_player_view_asr_lead_time_desc">主动识别优先从当前播放进度加上该时间的位置开始；如果播放列表没有这么远的未来分片，则使用能取到的最远未来分片。</string>
```

For English:

```xml
    <string name="ui_player_view_asr_leading_subtitles_desc">Media3 HLS actively decodes future segments for early recognition. Subtitles still display at their media time; unsupported streams fall back automatically.</string>
    <string name="ui_player_view_asr_lead_time_desc">Active recognition prefers current playback position plus this offset. If the playlist does not expose that far ahead, it uses the farthest available future segments.</string>
```

- [ ] **Step 4: Extend ASR settings composable**

In `SettingsVideoPlayerASRScreen` parameters, after lead-time parameters add:

```kotlin
    autoStreamingFallbackProvider: () -> Boolean = { true },
    onAutoStreamingFallbackChanged: (Boolean) -> Unit = {},
```

At the top of the composable, after `leadTimeMs`, add:

```kotlin
    val autoStreamingFallback = autoStreamingFallbackProvider()
```

After the lead-time slider item, add:

```kotlin
        item {
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_player_view_asr_auto_streaming_fallback),
                supportingContent = stringResource(R.string.ui_player_view_asr_auto_streaming_fallback_desc),
                trailingContent = {
                    Switch(autoStreamingFallback, null)
                },
                onSelect = {
                    onAutoStreamingFallbackChanged(!autoStreamingFallback)
                },
                beta = true,
            )
        }
```

- [ ] **Step 5: Wire settings screen**

In `SettingsScreen.kt`, in the `SettingsVideoPlayerASRScreen(...)` call, add after lead-time wiring:

```kotlin
                        autoStreamingFallbackProvider = { Configs.videoPlayerASRAutoStreamingFallback },
                        onAutoStreamingFallbackChanged = { Configs.videoPlayerASRAutoStreamingFallback = it },
```

- [ ] **Step 6: Static-check settings wiring**

Re-read all modified files and verify:

```text
- `Configs.KEY`, property, `toPartial`, `fromPartial`, and `Partial` use the exact same name.
- Default is `true`.
- Compose parameter order matches call sites.
- `Switch` state reads `autoStreamingFallback` and `onSelect` writes the inverse.
- All string names exist in Chinese and English values.
- No raw `onClick` button was introduced.
```

- [ ] **Step 7: Commit Task 5**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt" "tv/src/main/res/values/strings.xml" "tv/src/main/res/values-en/strings.xml"
git commit -m "feat: add ASR streaming fallback setting"
```

Expected: commit succeeds.

---

### Task 6: Add playback-local ASR model resolution

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/ASRModelManager.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt`

**Interfaces:**
- Produces:
  - `ASRModelManager.findDownloadedStreamingModel(preferredLanguage: String? = null): ASRModel?`
  - `resolveASRModelForPlayback(preferredModelId: String, allowStreamingFallback: Boolean, aIsActiveOrExpected: Boolean): ASRModel?` in each player that constructs ASR pipelines.

- [ ] **Step 1: Add downloaded streaming model helper**

In `ASRModelManager.kt`, after `getModelDir`, add:

```kotlin
    /** 获取一个已下载的流式模型，优先匹配当前模型语言。 */
    fun findDownloadedStreamingModel(preferredLanguage: String? = null): ASRModel? {
        val streamingModels = ASRModels.available.filter { it.isStreaming && isModelDownloaded(it) }
        if (streamingModels.isEmpty()) return null
        if (preferredLanguage.isNullOrBlank()) return streamingModels.first()
        return streamingModels.firstOrNull { it.language == preferredLanguage } ?: streamingModels.first()
    }
```

- [ ] **Step 2: Add resolver helper to `Media3VideoPlayer`**

Inside `Media3VideoPlayer`, add:

```kotlin
    private fun resolveASRModelForPlayback(
        preferredModelId: String,
        allowStreamingFallback: Boolean,
        aIsActiveOrExpected: Boolean,
    ): ASRModel? {
        val selected = ASRModels.findById(preferredModelId) ?: return null
        if (aIsActiveOrExpected || !allowStreamingFallback || selected.isStreaming) return selected
        val streaming = ASRModelManager.findDownloadedStreamingModel(selected.language)
        return if (streaming != null) {
            logger.i("ASR fallback: reason=a-not-active model=${streaming.id}")
            streaming
        } else {
            logger.i("ASR fallback: reason=no-downloaded-streaming-model model=${selected.id}")
            selected
        }
    }
```

- [ ] **Step 3: Use resolver in Media3 pipeline construction**

In `getPlayer().buildAudioSink`, replace:

```kotlin
                            val modelId = Configs.videoPlayerASRModel
                            val model = ASRModels.findById(modelId)
```

with:

```kotlin
                            val modelId = Configs.videoPlayerASRModel
                            val leadingRequested = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
                            val model = resolveASRModelForPlayback(
                                preferredModelId = modelId,
                                allowStreamingFallback = Configs.videoPlayerASRAutoStreamingFallback,
                                aIsActiveOrExpected = leadingRequested,
                            )
```

This task only introduces model resolution. Task 7 will make the `aIsActiveOrExpected` signal stricter once HLS eligibility is known.

- [ ] **Step 4: Apply same resolver to IJK and VLC**

In `IjkVideoPlayer.setupAsrPipelineIfNeeded`, replace direct `ASRModels.findById(Configs.videoPlayerASRModel)` with a local helper equivalent to:

```kotlin
    private fun resolveASRModelForPlayback(preferredModelId: String): ASRModel? {
        val selected = ASRModels.findById(preferredModelId) ?: return null
        if (!Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        return ASRModelManager.findDownloadedStreamingModel(selected.language) ?: selected
    }
```

Then use:

```kotlin
        val model = resolveASRModelForPlayback(Configs.videoPlayerASRModel) ?: return
```

Do the same in `VLCVideoPlayer.setupAsrPipelineIfNeeded`.

- [ ] **Step 5: Static-check model fallback**

Re-read all modified files and verify:

```text
- The saved `Configs.videoPlayerASRModel` is never overwritten by fallback selection.
- Fallback only selects models where `isStreaming == true` and `ASRModelManager.isModelDownloaded` is true.
- If no downloaded streaming model exists, selected model is used.
- IJK and VLC do not attempt active HLS ahead decoding.
- Logs identify fallback reason in Media3.
```

- [ ] **Step 6: Commit Task 6**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/ASRModelManager.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt"
git commit -m "feat: prefer downloaded streaming ASR fallback models"
```

Expected: commit succeeds.

---

### Task 7: Wire Media3 active HLS ahead decoder

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`

**Interfaces:**
- Consumes:
  - `HlsAheadMediaDecoder(...)`
  - `MediaAheadDecoder.frames`
  - `MediaAheadDecoder.unsupportedReason`
- Produces Media3 orchestration state:
  - `private var aheadDecoder: MediaAheadDecoder?`
  - `private var aheadDecoderCollectJob: Job?`
  - `private var pendingAheadConfig: AheadDecoderConfig?`
  - `private data class AheadDecoderConfig(...)`

- [ ] **Step 1: Add imports**

Add imports:

```kotlin
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadMediaDecoder
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.MediaAheadDecoder
```

- [ ] **Step 2: Add state and config data class**

Near existing ASR fields, add:

```kotlin
    private var aheadDecoder: MediaAheadDecoder? = null
    private var aheadDecoderCollectJob: Job? = null
    private var pendingAheadConfig: AheadDecoderConfig? = null

    private data class AheadDecoderConfig(
        val playlistUrl: String,
        val dataSourceFactory: DefaultDataSource.Factory,
    )
```

If `DefaultDataSource.Factory` is not the exact type returned by `getDataSourceFactory`, inspect that function and use the concrete return type already in the file.

- [ ] **Step 3: Add stop helper**

Add inside `Media3VideoPlayer`:

```kotlin
    private fun stopAheadDecoder(reason: String) {
        aheadDecoderCollectJob?.cancel()
        aheadDecoderCollectJob = null
        aheadDecoder?.close()
        aheadDecoder = null
        pendingAheadConfig = null
        logger.i("ASR ahead decoder stopped: reason=$reason")
    }
```

- [ ] **Step 4: Add start helper**

Add inside `Media3VideoPlayer`:

```kotlin
    private fun startPendingAheadDecoderIfReady() {
        val pipeline = asrPipeline ?: return
        val config = pendingAheadConfig ?: return
        if (aheadDecoder != null) return

        sourceTap?.close()
        sourceTap = null
        realTimeASRProcessor?.onAudioFrame = null
        ptsStore.clear()
        translationStore.clear()
        sentenceBuffer?.clear()
        asrUseGatedDisplay = true

        val decoder = HlsAheadMediaDecoder(
            playlistUrl = config.playlistUrl,
            dataSourceFactory = config.dataSourceFactory,
            scope = coroutineScope,
            playerPositionUsProvider = { lastMainPositionMs * 1000L },
            leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1000L },
        )
        aheadDecoder = decoder
        logger.i("ASR input mode=AHEAD_HLS")
        aheadDecoderCollectJob = coroutineScope.launch(Dispatchers.IO) {
            decoder.frames.collect { frame ->
                pipeline.feed(frame)
            }
        }
        decoder.start()
    }
```

- [ ] **Step 5: Capture HLS eligibility in `getMediaSource`**

In `getMediaSource`, after `dataSourceFactory` and URI computation, replace the broad `isHlsOrHttp` SourceTap eligibility with separate HLS eligibility:

```kotlin
            val sourceTapAllowed = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
            val isHttp = uri.scheme?.lowercase() in listOf("http", "https")
            val isHls = isHttp && (
                uri.path?.lowercase()?.contains(".m3u8") == true ||
                    currentChannelLine.manifestType == "hls"
            )
            val aheadEligible = sourceTapAllowed && isHls && currentChannelLine.licenseKey == null
```

When `aheadEligible` and `asrPipeline != null`, set:

```kotlin
            pendingAheadConfig = if (aheadEligible) {
                AheadDecoderConfig(uri.toString(), dataSourceFactory)
            } else null
```

Then call `startPendingAheadDecoderIfReady()` after `pendingAheadConfig` is set.

- [ ] **Step 6: Keep passive SourceTap only as non-A fallback**

Replace the current `effectiveFactory = if (sourceTapAllowed && isHlsOrHttp && asrPipeline != null) { Media3SourceTapAudioTap... } else ...` block with:

```kotlin
            val passiveSourceTapAllowed = sourceTapAllowed && !aheadEligible && isHttp && asrPipeline != null
            val effectiveFactory = if (passiveSourceTapAllowed) {
                sourceTap?.close()
                val tap = Media3SourceTapAudioTap(
                    dataSourceFactory,
                    coroutineScope,
                    playerPositionUsProvider = { lastMainPositionMs * 1000L },
                )
                tap.start()
                coroutineScope.launch {
                    tap.frames.collect { frame ->
                        while (currentCoroutineContext().isActive &&
                            frame.ptsUs > lastMainPositionMs * 1000L + Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1000L
                        ) {
                            delay(50)
                        }
                        asrPipeline?.feed(frame)
                    }
                }
                sourceTap = tap
                realTimeASRProcessor?.onAudioFrame = null
                asrUseGatedDisplay = true
                logger.i("ASR input mode=SOURCE_TAP_PASSIVE")
                tap
            } else {
                if (!aheadEligible) {
                    asrUseGatedDisplay = false
                    logger.i("ASR input mode=${if (asrUseStreaming) "RENDERER_STREAMING" else "RENDERER_OFFLINE"}")
                }
                dataSourceFactory
            }
```

If Task 7 removes passive SourceTap completely for non-HLS, keep this fallback block but ensure it is not used when active HLS A is eligible.

- [ ] **Step 7: Restart/stop lifecycle**

Update lifecycle methods:

```kotlin
    private fun reInitPlayer() {
        stopAheadDecoder("reInitPlayer")
        ...existing cleanup...
    }

    override fun release() {
        stopAheadDecoder("release")
        ...existing cleanup...
    }

    override fun prepare(line: ChannelLine) {
        stopAheadDecoder("prepare")
        ...existing cleanup...
    }

    override fun seekTo(position: Long) {
        ptsStore.clear()
        translationStore.clear()
        sentenceBuffer?.clear()
        aheadDecoder?.seekTo(position * 1000L)
        videoPlayer.seekTo(position)
    }

    override fun stop() {
        stopAheadDecoder("stop")
        ...existing stop...
    }
```

Do not call `pause()` or change `playWhenReady` in any ahead-decoder path.

- [ ] **Step 8: Add fallback monitor**

After starting decoder, add a lightweight monitor job in the same helper or a separate helper:

```kotlin
        coroutineScope.launch {
            while (aheadDecoder === decoder && decoder.unsupportedReason == null) {
                delay(1_000L)
            }
            val reason = decoder.unsupportedReason ?: return@launch
            if (aheadDecoder === decoder) {
                logger.i("ASR fallback: reason=$reason model=${Configs.videoPlayerASRModel}")
                stopAheadDecoder(reason)
                ptsStore.clear()
                translationStore.clear()
                sentenceBuffer?.clear()
                asrUseGatedDisplay = false
                realTimeASRProcessor?.onAudioFrame = { frame -> asrPipeline?.feed(frame) }
            }
        }
```

If this exposes duplicate anonymous monitor jobs, add `private var aheadDecoderMonitorJob: Job? = null` and cancel it in `stopAheadDecoder`.

- [ ] **Step 9: Static-check Media3 orchestration**

Re-read `Media3VideoPlayer.kt` and verify:

```text
- Active A starts only for Media3 HTTP/HTTPS HLS with no license key and leading mode enabled.
- Passive `Media3SourceTapAudioTap` is not used as the main path when A is eligible.
- Renderer tap is detached while A or passive SourceTap feeds the pipeline.
- Renderer tap is restored when A fails/stops.
- Subtitle stores and `sentenceBuffer` are cleared on prepare, seek, A start, and A failure.
- A mode sets `asrUseGatedDisplay = true`.
- Non-A renderer modes set `asrUseGatedDisplay = false` unless another real PTS tap needs it.
- No automatic pause/hold was added.
- Logs include `ASR input mode=AHEAD_HLS` and fallback reasons.
```

- [ ] **Step 10: Commit Task 7**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt"
git commit -m "feat: enable Media3 HLS ASR ahead decoding"
```

Expected: commit succeeds.

---

### Task 8: Harden no-stale subtitle display semantics

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`
- Modify if needed: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/PtsSubtitleStore.kt`

**Interfaces:**
- Consumes existing `asrUseGatedDisplay`, `ptsStore`, `translationStore`.
- Produces only tightened query behavior; no new public API unless static review shows one is necessary.

- [ ] **Step 1: Verify current gated query**

Read `VideoPlayer.queryGatedAsrEntry` and confirm it already does:

```text
- Queries by playback PTS.
- Rejects entries after `displayEndPtsUs`.
- Does not use `lastASRText` when `asrUseGatedDisplay` is true.
```

- [ ] **Step 2: Add future-entry guard if missing**

If `PtsSubtitleStore.queryEntry` can return an entry whose key is after playback PTS, add this guard in `queryGatedAsrEntry` after `val entryPtsUs = entry.first`:

```kotlin
        if (entryPtsUs > playbackPtsUs) return null
```

If the store already uses `floorEntry(ptsUs)`, this is redundant but acceptable as defensive clarity.

- [ ] **Step 3: Ensure channel/seek clears stale display text**

In `Media3VideoPlayer.prepare`, `seekTo`, and A fallback paths from Task 7, ensure existing cleanup includes:

```kotlin
        lastASRText = null
        ptsStore.clear()
        translationStore.clear()
        sentenceBuffer?.clear()
```

If `lastASRText` is already cleared in `VideoPlayer.prepare`, do not add duplicate cleanup except where A failure switches modes mid-stream.

- [ ] **Step 4: Static-check no-stale semantics**

Re-read modified files and verify:

```text
- In A mode, `triggerCues` uses only `queryGatedAsrText(currentPosition)`.
- If no PTS entry exists, `queryGatedAsrText` returns null.
- If an entry's end time has passed, it returns null.
- No code path sets `lastASRText` as a display fallback while `asrUseGatedDisplay` is true.
```

- [ ] **Step 5: Commit Task 8**

Run:

```powershell
git add "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/PtsSubtitleStore.kt" "tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt"
git commit -m "fix: avoid stale ASR subtitles in ahead mode"
```

Expected: commit only includes files that actually changed.

---

### Task 9: Optional JVM tests for pure HLS logic

**Files:**
- Modify only if missing: `tv/build.gradle.kts`
- Create: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParserTest.kt`
- Create: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelectorTest.kt`

**Interfaces:**
- Consumes parser/selector from Tasks 1 and 2.
- Produces focused JVM tests for pure Kotlin behavior.

- [ ] **Step 1: Check whether TV unit tests can compile**

Inspect `tv/build.gradle.kts`. If there is no `testImplementation(libs.junit)`, add:

```kotlin
    testImplementation(libs.junit)
```

near existing test dependencies.

Do not run Gradle compile. If project policy still allows unit tests, the implementer may run only targeted tests after approval; otherwise rely on static review.

- [ ] **Step 2: Add parser tests**

Create `HlsMediaPlaylistParserTest.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class HlsMediaPlaylistParserTest {
    private val parser = HlsMediaPlaylistParser()

    @Test
    fun parsesMediaSegmentsAndRelativeUrls() {
        val playlist = parser.parse(
            "https://example.com/live/index.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:42
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            seg42.ts
            #EXTINF:3.5,
            video/seg43.ts
            """.trimIndent(),
        )

        assertNotNull(playlist)
        playlist!!
        assertEquals(42L, playlist.mediaSequence)
        assertEquals(4_000_000L, playlist.targetDurationUs)
        assertEquals(2, playlist.segments.size)
        assertEquals("https://example.com/live/seg42.ts", playlist.segments[0].url)
        assertEquals(0L, playlist.segments[0].startOffsetUs)
        assertEquals(4_000_000L, playlist.segments[1].startOffsetUs)
        assertEquals(3_500_000L, playlist.segments[1].durationUs)
    }

    @Test
    fun detectsMasterPlaylistAsUnsupported() {
        val playlist = parser.parse(
            "https://example.com/master.m3u8",
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1000000
            media.m3u8
            """.trimIndent(),
        )

        assertNotNull(playlist)
        assertEquals("master playlist is unsupported", playlist!!.unsupportedReason)
    }

    @Test
    fun parsesMapByteRangeProgramDateTimeAndEncryption() {
        val playlist = parser.parse(
            "https://example.com/live/index.m3u8",
            """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXT-X-PROGRAM-DATE-TIME:2026-07-08T12:00:00Z
            #EXTINF:2.0,
            part.m4s
            """.trimIndent(),
        )

        assertNotNull(playlist)
        val segment = playlist!!.segments.single()
        assertEquals("encrypted HLS is unsupported: AES-128", playlist.unsupportedReason)
        assertEquals("https://example.com/live/init.mp4", segment.initSegment!!.url)
        assertEquals(720L, segment.initSegment.byteRange!!.length)
        assertEquals(0L, segment.initSegment.byteRange!!.offset)
        assertEquals(1_783_512_000_000_000L, segment.programDateTimeUs)
    }
}
```

- [ ] **Step 3: Add selector tests**

Create `HlsAheadSegmentSelectorTest.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class HlsAheadSegmentSelectorTest {
    @Test
    fun startsAtSegmentCoveringTarget() {
        val selected = HlsAheadSegmentSelector.select(playlist(), 5_500_000L, 0L, emptySet(), 5)
        assertEquals(listOf(1L, 2L, 3L), selected.map { it.sequence })
    }

    @Test
    fun usesFarthestFutureWhenTargetBeyondHorizon() {
        val selected = HlsAheadSegmentSelector.select(playlist(count = 8), 99_000_000L, 0L, emptySet(), 5)
        assertEquals(listOf(3L, 4L, 5L, 6L, 7L), selected.map { it.sequence })
    }

    @Test
    fun skipsProcessedAndLimitsCount() {
        val selected = HlsAheadSegmentSelector.select(
            playlist(count = 8),
            0L,
            0L,
            processedSequences = setOf(0L, 1L, 2L),
            maxSegments = 2,
        )
        assertEquals(listOf(3L, 4L), selected.map { it.sequence })
    }

    private fun playlist(count: Int = 4): HlsMediaPlaylist = HlsMediaPlaylist(
        mediaSequence = 0L,
        targetDurationUs = 4_000_000L,
        hasEndList = false,
        segments = (0 until count).map { index ->
            HlsMediaSegment(
                url = "https://example.com/$index.ts",
                sequence = index.toLong(),
                durationUs = 4_000_000L,
                startOffsetUs = index * 4_000_000L,
                programDateTimeUs = null,
                byteRange = null,
                initSegment = null,
                encryption = null,
            )
        },
    )
}
```

- [ ] **Step 4: Static-check tests**

Re-read test files and verify:

```text
- Imports are JUnit4 imports.
- Expected PDT epoch value is in microseconds.
- Tests only reference pure Kotlin parser/selector classes.
- No Android framework class is required by tests.
```

- [ ] **Step 5: Commit Task 9**

Run:

```powershell
git add "tv/build.gradle.kts" "tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParserTest.kt" "tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelectorTest.kt"
git commit -m "test: cover HLS ASR ahead parser and selection"
```

Expected: commit succeeds, or skip this task if local JVM tests are intentionally avoided for the TV module.

---

### Task 10: Final static review and runtime verification notes

**Files:**
- Modify only if issues are found in earlier tasks.
- No compile command.

**Interfaces:**
- Consumes all prior task outputs.
- Produces verified implementation notes for device runtime testing.

- [ ] **Step 1: Re-read all modified production files**

Read and review:

```text
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaAheadDecoder.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylist.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsMediaPlaylistParser.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/MediaSegmentAudioDecoder.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/Media3SourceTapAudioTap.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/ASRModelManager.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/utils/Configs.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/subcategories/SettingsVideoPlayerASRScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screen/settings/SettingsScreen.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/IjkVideoPlayer.kt
tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VLCVideoPlayer.kt
```

- [ ] **Step 2: Check spec coverage**

Verify these exact outcomes:

```text
- Media3 HLS leading mode uses `HlsAheadMediaDecoder` instead of passive `TeeDataSource` as the main path.
- `leadTimeMs` feeds `targetUs = current + leadTime`.
- Target-beyond-horizon selection uses the last available future segment range.
- Each iteration selects at most 5 segments.
- Frames emitted to `AsrPipeline` have monotonic mapped PTS.
- A-mode display is PTS-gated and does not direct-render `lastASRText`.
- A unsupported/failure restores renderer tap and allows streaming fallback.
- No playback pause/hold logic exists.
- Logs expose mode and iteration details.
```

- [ ] **Step 3: Check runtime log checklist for user/device testing**

Document these expected logs in the final response after implementation:

```text
ASR input mode=AHEAD_HLS
ASR ahead iteration: playerPositionUs=... leadTimeUs=10000000 targetUs=... selectedCount=... attemptedDecodeCount=... emittedFrameCount=... decodedUntilUs=...
ASR fallback: reason=... model=...
ASR input mode=RENDERER_STREAMING
```

- [ ] **Step 4: Commit any final static fixes**

If the final static review required fixes, commit them:

```powershell
git add <only files fixed in this task>
git commit -m "fix: complete ASR ahead decoder static wiring"
```

If no files changed, do not create an empty commit.

---

## Self-Review of This Plan

### Spec coverage

- Active Media3 HLS ahead decoder: Tasks 1-4 and 7.
- `current + leadTime` semantics and farthest-future fallback: Tasks 2, 4, and 7.
- Max 5 segments per iteration: Tasks 2 and 4.
- Feed future PCM into existing `AsrPipeline`: Tasks 3, 4, and 7.
- PTS-gated display and no stale subtitle behavior: Tasks 7 and 8.
- Streaming fallback default setting and model preference: Tasks 5 and 6.
- No pause/hold behavior: Global constraints, Tasks 7 and 10.
- Observability logs: Tasks 4, 6, 7, and 10.
- Unit-test targets for pure logic: Task 9.

### Placeholder scan

This plan intentionally avoids `TBD`, `TODO`, and open-ended “handle edge cases” language. Where implementation may need a type adjustment, the plan names the exact inspection and replacement rule.

### Type consistency

- `HlsMediaPlaylistParser.parse(baseUrl: String, text: String): HlsMediaPlaylist?` is consumed by `HlsAheadMediaDecoder`.
- `HlsAheadSegmentSelector.select(...): List<HlsMediaSegment>` is consumed by `HlsAheadMediaDecoder`.
- `MediaSegmentAudioDecoder.decodeSegment(...): Int` is consumed by both `Media3SourceTapAudioTap` and `HlsAheadMediaDecoder`.
- `MediaAheadDecoder.frames: SharedFlow<AudioFrame>` is consumed by `Media3VideoPlayer`.
- `Configs.videoPlayerASRAutoStreamingFallback` is produced by Task 5 and consumed by Task 6.
