# ASR HLS Ahead Sequential Decoding Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Media3 HLS Ahead decoding start at the segment containing the raw playback position, prioritize contiguous decoding through `playerPositionUs + leadTimeUs` only on startup or relocation, and otherwise continue strictly by media sequence.

**Architecture:** Add a small pure-Kotlin cursor that owns continuous decoded coverage, relocation priority, and the next expected sequence. Keep segment lookup pure in `HlsAheadSegmentSelector`; `HlsAheadMediaDecoder` remains responsible for playlist I/O, PTS mapping, and MediaCodec decoding, but delegates state and selection decisions to these testable units.

**Tech Stack:** Kotlin/JVM, JUnit4, Kotlin Coroutines/SharedFlow, Android Media3 `MediaExtractor`/`MediaCodec`, Gradle.

## Global Constraints

- Work only on the current `dev` branch; do not create or switch branches or worktrees.
- Do not compile the project locally and do not run Gradle tests locally, per `CLAUDE.md`.
- Preserve TDD edit order: add each pure JVM test before its production implementation. Because local compilation is prohibited, record expected RED/GREEN outcomes without claiming execution; CI/device verification runs the listed commands later.
- Keep changes limited to HLS Ahead selection/state, its JVM tests, and the implementation-plan document.
- Do not modify `AsrPipeline`, `PtsSubtitleStore`, subtitle rendering, PDT semantics, or the existing sequence PTS tracker contract.
- After each production change, re-read every modified file and statically check imports, signatures, state wiring, nullability, sequence continuity, and unused declarations.
- After each task's static check passes, stage only that task's files and commit immediately.

## File Structure

- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadDecodeCursor.kt`: pure state holder for decoded coverage, priority-fill end, next sequence, and relocation detection.
- Create `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadDecodeCursorTest.kt`: state-machine regression tests.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt`: separate position lookup from contiguous sequence selection.
- Modify `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelectorTest.kt`: position, priority-window, and strict-next-sequence tests.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt`: integrate cursor and selector while retaining fetch/decode/PTS responsibilities.
- Modify `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoderTest.kt`: cover the pure relocation/priority selection policy exposed by the decoder companion.

---

### Task 1: Continuous Decode Cursor

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadDecodeCursor.kt`
- Create: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadDecodeCursorTest.kt`

**Interfaces:**
- Consumes: mapped segment start/end PTS and decoded media sequence supplied by `HlsAheadMediaDecoder`.
- Produces: `HlsAheadDecodeCursor.needsRelocation(Long)`, `beginRelocation(Long, Long)`, `needsPriorityFill()`, `priorityEndUs`, `nextSequence`, `recordDecoded(Long, Long, Long)`, and `reset()`.

- [ ] **Step 1: Write the cursor tests first**

Create `HlsAheadDecodeCursorTest.kt` with the complete test class:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAheadDecodeCursorTest {
    @Test
    fun emptyCursorRequiresRelocation() {
        val cursor = HlsAheadDecodeCursor()

        assertTrue(cursor.needsRelocation(10_000_000L))
        assertNull(cursor.nextSequence)
    }

    @Test
    fun relocationCapturesPriorityEndAndFirstDecodedSegmentCoversPlayback() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        assertFalse(cursor.needsRelocation(10_000_000L))
        assertTrue(cursor.needsPriorityFill())
        assertEquals(12_700_000L, cursor.priorityEndUs)
        assertEquals(101L, cursor.nextSequence)
    }

    @Test
    fun adjacentSequenceExtendsCoverageAndCompletesPriorityFill() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)
        cursor.recordDecoded(sequence = 101L, startUs = 12_000_000L, endUs = 16_000_000L)

        assertFalse(cursor.needsPriorityFill())
        assertEquals(8_000_000L, cursor.coverage?.startUs)
        assertEquals(16_000_000L, cursor.coverage?.endUs)
        assertEquals(102L, cursor.nextSequence)
    }

    @Test
    fun normalPlaybackUsesRawPositionAndIgnoresLaterLeadChanges() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)
        cursor.recordDecoded(sequence = 101L, startUs = 12_000_000L, endUs = 16_000_000L)

        assertFalse(cursor.needsRelocation(13_000_000L))
        assertEquals(12_700_000L, cursor.priorityEndUs)
        assertEquals(102L, cursor.nextSequence)
    }

    @Test
    fun positionOutsideContinuousCoverageRequiresRelocation() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        assertTrue(cursor.needsRelocation(30_000_000L))
    }

    @Test
    fun resetDropsCoveragePriorityAndSequence() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 2_700_000L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        cursor.reset()

        assertNull(cursor.coverage)
        assertNull(cursor.priorityEndUs)
        assertNull(cursor.nextSequence)
        assertTrue(cursor.needsRelocation(10_000_000L))
    }
}
```

- [ ] **Step 2: Record the expected RED result without running Gradle**

Do not execute locally. The later CI command is:

```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadDecodeCursorTest"
```

Expected before implementation: compilation failure because `HlsAheadDecodeCursor` is unresolved. Record this as an expected RED state, not an executed result.

- [ ] **Step 3: Implement the minimal cursor**

Create `HlsAheadDecodeCursor.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

class HlsAheadDecodeCursor {
    data class Coverage(
        val startUs: Long,
        val endUs: Long,
    ) {
        fun contains(positionUs: Long): Boolean = positionUs in startUs until endUs
    }

    var coverage: Coverage? = null
        private set
    var priorityEndUs: Long? = null
        private set
    var nextSequence: Long? = null
        private set

    @Synchronized
    fun needsRelocation(playerPositionUs: Long): Boolean =
        coverage?.contains(playerPositionUs) != true

    @Synchronized
    fun beginRelocation(playerPositionUs: Long, leadTimeUs: Long) {
        coverage = null
        nextSequence = null
        priorityEndUs = playerPositionUs + leadTimeUs.coerceAtLeast(0L)
    }

    @Synchronized
    fun needsPriorityFill(): Boolean {
        val targetUs = priorityEndUs ?: return false
        return (coverage?.endUs ?: Long.MIN_VALUE) < targetUs
    }

    @Synchronized
    fun recordDecoded(sequence: Long, startUs: Long, endUs: Long) {
        require(endUs > startUs)
        val current = coverage
        if (current == null) {
            coverage = Coverage(startUs, endUs)
        } else {
            check(nextSequence == sequence)
            check(startUs <= current.endUs)
            coverage = Coverage(current.startUs, maxOf(current.endUs, endUs))
        }
        nextSequence = sequence + 1L
    }

    @Synchronized
    fun reset() {
        coverage = null
        priorityEndUs = null
        nextSequence = null
    }
}
```

- [ ] **Step 4: Perform the static GREEN check**

Re-read both new files. Verify:

- every test method calls an existing cursor API with matching names and types;
- `Coverage.contains` uses the required left-closed/right-open interval;
- `beginRelocation` stores `playerPositionUs + leadTimeUs` only as the priority end;
- `needsRelocation` receives raw playback position;
- only an adjacent expected sequence can extend coverage;
- imports are all used.

Do not run Gradle locally. Expected CI result after implementation: all six cursor tests pass.

- [ ] **Step 5: Commit the cursor and tests**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadDecodeCursor.kt tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadDecodeCursorTest.kt
git commit -m "feat(asr): track sequential ahead coverage"
```

---

### Task 2: Position and Strict-Sequence Segment Selection

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt`
- Modify: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelectorTest.kt`

**Interfaces:**
- Consumes: `HlsMediaPlaylist`, raw/mapped target position, mapped playlist timeline start, processed sequences, exact start sequence, priority end, and max segment count.
- Produces: `findAtOrAfter(...) : HlsMediaSegment?` and `selectContiguous(...) : List<HlsMediaSegment>`.

- [ ] **Step 1: Replace the selector tests with the clarified behavior**

Write `HlsAheadSegmentSelectorTest.kt` as:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsAheadSegmentSelectorTest {
    @Test
    fun relocationStartsAtSegmentContainingRawPlayerPosition() {
        val segment = HlsAheadSegmentSelector.findAtOrAfter(
            playlist = playlist(),
            targetUs = 5_500_000L,
            timelineStartUs = 0L,
        )

        assertEquals(1L, segment?.sequence)
    }

    @Test
    fun targetBeyondWindowUsesNearestAvailableTail() {
        val segment = HlsAheadSegmentSelector.findAtOrAfter(
            playlist = playlist(),
            targetUs = 99_000_000L,
            timelineStartUs = 0L,
        )

        assertEquals(3L, segment?.sequence)
    }

    @Test
    fun initialPrioritySelectionIsContiguousThroughLeadEnd() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(),
            startSequence = 1L,
            timelineStartUs = 0L,
            stopAfterUs = 11_500_000L,
            processedSequences = emptySet(),
            maxSegments = 5,
        )

        assertEquals(listOf(1L, 2L), selected.map { it.sequence })
    }

    @Test
    fun normalSelectionTakesOnlyExactNextSequence() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(),
            startSequence = 2L,
            timelineStartUs = 0L,
            stopAfterUs = null,
            processedSequences = setOf(0L, 1L),
            maxSegments = 1,
        )

        assertEquals(listOf(2L), selected.map { it.sequence })
    }

    @Test
    fun missingExpectedSequenceDoesNotSkipToLaterSegment() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(firstSequence = 3L),
            startSequence = 2L,
            timelineStartUs = 12_000_000L,
            stopAfterUs = null,
            processedSequences = emptySet(),
            maxSegments = 1,
        )

        assertEquals(emptyList<Long>(), selected.map { it.sequence })
    }

    @Test
    fun processedStartSequenceDoesNotCreateGap() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(),
            startSequence = 1L,
            timelineStartUs = 0L,
            stopAfterUs = 15_000_000L,
            processedSequences = setOf(1L),
            maxSegments = 5,
        )

        assertEquals(emptyList<Long>(), selected.map { it.sequence })
    }

    @Test
    fun emptyPlaylistHasNoRelocationAnchor() {
        val empty = playlist(count = 0)

        assertNull(HlsAheadSegmentSelector.findAtOrAfter(empty, 0L, 0L))
    }

    private fun playlist(firstSequence: Long = 0L, count: Int = 4): HlsMediaPlaylist =
        HlsMediaPlaylist(
            mediaSequence = firstSequence,
            targetDurationUs = 4_000_000L,
            hasEndList = false,
            segments = (0 until count).map { index ->
                HlsMediaSegment(
                    url = "https://example.com/${firstSequence + index}.ts",
                    sequence = firstSequence + index,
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

- [ ] **Step 2: Record the expected RED result without running Gradle**

Do not execute locally. The later CI command is:

```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadSegmentSelectorTest"
```

Expected before implementation: compilation failure because `findAtOrAfter` and `selectContiguous` do not exist. Record this as expected RED only.

- [ ] **Step 3: Replace the selector implementation**

Replace `HlsAheadSegmentSelector.kt` with:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

object HlsAheadSegmentSelector {
    fun findAtOrAfter(
        playlist: HlsMediaPlaylist,
        targetUs: Long,
        timelineStartUs: Long,
    ): HlsMediaSegment? {
        val segments = playlist.segments
        if (segments.isEmpty()) return null
        val relativeUs = targetUs - timelineStartUs
        return segments.firstOrNull { segment ->
            relativeUs in segment.startOffsetUs until segment.endOffsetUs ||
                segment.startOffsetUs >= relativeUs
        } ?: segments.last()
    }

    fun selectContiguous(
        playlist: HlsMediaPlaylist,
        startSequence: Long,
        timelineStartUs: Long,
        stopAfterUs: Long?,
        processedSequences: Set<Long>,
        maxSegments: Int,
    ): List<HlsMediaSegment> {
        if (maxSegments <= 0) return emptyList()
        val startIndex = playlist.segments.indexOfFirst { it.sequence == startSequence }
        if (startIndex < 0) return emptyList()

        val selected = mutableListOf<HlsMediaSegment>()
        var expectedSequence = startSequence
        for (segment in playlist.segments.drop(startIndex)) {
            if (segment.sequence != expectedSequence || segment.sequence in processedSequences) break
            selected += segment
            if (selected.size >= maxSegments) break
            if (stopAfterUs != null && timelineStartUs + segment.endOffsetUs >= stopAfterUs) break
            expectedSequence++
        }
        return selected
    }
}
```

- [ ] **Step 4: Perform the static GREEN check**

Re-read the selector and its tests. Verify:

- relocation lookup uses the raw player position supplied by the caller;
- a target beyond the current window resolves to the nearest available tail only during relocation lookup;
- sequence selection requires the exact `startSequence` and stops at any gap or processed segment;
- priority selection stops after the first segment whose mapped end covers `stopAfterUs`;
- normal selection is obtained with `stopAfterUs = null` and `maxSegments = 1`;
- no old `select(...)` test remains.

Do not run Gradle locally. Expected CI result after implementation: all seven selector tests pass.

- [ ] **Step 5: Commit selector behavior**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelector.kt tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadSegmentSelectorTest.kt
git commit -m "fix(asr): select ahead segments sequentially"
```

---

### Task 3: Integrate Startup Priority and Relocation into the Decoder

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt:31-285`
- Modify: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoderTest.kt`

**Interfaces:**
- Consumes: `HlsAheadDecodeCursor` from Task 1 and selector APIs from Task 2.
- Produces: decoder behavior where raw playback position selects relocation start, lead time sets priority end, and normal iterations consume only `nextSequence`.

- [ ] **Step 1: Add policy tests before decoder changes**

Extend `HlsAheadMediaDecoderTest.kt` with these tests while preserving its three existing `shouldUseSequencePts` tests:

```kotlin
    @Test
    fun relocationUsesRawPlayerPositionForSelectionTarget() {
        assertEquals(
            10_000_000L,
            HlsAheadMediaDecoder.selectionTargetUs(
                playerPositionUs = 10_000_000L,
                leadTimeUs = 2_700_000L,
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
```

Also add this import at the top:

```kotlin
import org.junit.Assert.assertEquals
```

- [ ] **Step 2: Record the expected RED result without running Gradle**

Do not execute locally. The later CI command is:

```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadMediaDecoderTest"
```

Expected before implementation: compilation failure because `selectionTargetUs` and `priorityEndUs` do not exist. Record this as expected RED only.

- [ ] **Step 3: Add decoder state and reset wiring**

Add beside `sequencePtsTracker`:

```kotlin
    private val decodeCursor = HlsAheadDecodeCursor()
```

Inside both `seekTo(...)` and `close()`, after the synchronized state block and before/adjacent to `sequencePtsTracker.reset()`, add:

```kotlin
        decodeCursor.reset()
```

When `sequenceTrackerReset` is true in `runIteration()`, add `decodeCursor.reset()` beside `sequencePtsTracker.reset()` so URL conflicts and sequence rollback return to relocation state.

- [ ] **Step 4: Replace target-based repeated selection with cursor-based planning**

In `runIteration()`, keep the logged values:

```kotlin
        val playerPositionUs = playerPositionUsProvider().coerceAtLeast(0L)
        val leadTimeUs = leadTimeUsProvider().coerceAtLeast(0L)
        val targetUs = playerPositionUs + leadTimeUs
```

After playlist validation, replace the current `selectionAnchor` through `selected` construction with this structure:

```kotlin
        val selectionTargetUs = selectionTargetUs(playerPositionUs, leadTimeUs)
        val selectionAnchor = HlsAheadTimeline.computeSelectionAnchor(playlist, selectionTargetUs)
        val useSequencePts = shouldUseSequencePts(
            hasEndList = playlist.hasEndList,
            usesProgramDateTime = selectionAnchor.usesProgramDateTime,
            hasEstablishedSequenceTimeline = synchronized(stateLock) { hasEstablishedSequenceTimeline },
        )
        val sequenceTrackerReset = useSequencePts && (
            sequencePtsTracker.hasSequenceUrlConflict(playlist) ||
                sequencePtsTracker.hasSequenceRollback(playlist)
            )
        if (sequenceTrackerReset) {
            synchronized(stateLock) {
                if (resetGeneration != iterationGeneration) return
                processedSequences.clear()
            }
            decodeCursor.reset()
            sequencePtsTracker.reset()
        }

        val relocating = decodeCursor.needsRelocation(playerPositionUs)
        if (relocating) {
            synchronized(stateLock) {
                if (resetGeneration != iterationGeneration) return
                processedSequences.clear()
            }
            decodeCursor.beginRelocation(playerPositionUs, leadTimeUs)
        }

        val startSegment = if (relocating) {
            HlsAheadSegmentSelector.findAtOrAfter(
                playlist = playlist,
                targetUs = selectionAnchor.selectorTargetUs,
                timelineStartUs = selectionAnchor.selectorTimelineStartUs,
            )
        } else {
            decodeCursor.nextSequence?.let { expectedSequence ->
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
            val timelineStartUs = sequencePtsTracker.resolveTimelineStartUs(
                playlist = playlist,
                anchor = startSegment,
                targetUs = if (sequenceTrackerReset) {
                    max(playerPositionUs, synchronized(stateLock) { decodedUntilUs })
                } else {
                    playerPositionUs
                },
            )
            synchronized(stateLock) {
                if (resetGeneration != iterationGeneration) return
                hasEstablishedSequenceTimeline = true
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

        val processedSequencesSnapshot = synchronized(stateLock) {
            if (resetGeneration != iterationGeneration) {
                null
            } else {
                val firstSequence = playlist.segments.first().sequence
                processedSequences.removeAll { it < firstSequence }
                processedSequences.toSet()
            }
        } ?: return
        val fillingPriority = decodeCursor.needsPriorityFill()
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist,
            startSequence = startSegment.sequence,
            timelineStartUs = ptsMapping.timelineStartUs,
            stopAfterUs = if (fillingPriority) decodeCursor.priorityEndUs else null,
            processedSequences = processedSequencesSnapshot,
            maxSegments = if (fillingPriority) maxSegmentsPerIteration else 1,
        )
        selectedCount = selected.size
```

Keep the existing empty-selection reporting block after this new construction.

The important invariants in this replacement are:

- `selectionTargetUs(...)` returns raw playback position;
- relocation starts from the segment containing raw playback position;
- `decodeCursor.priorityEndUs` is the only place where lead time controls how many contiguous startup segments are selected;
- normal mode starts from exact `decodeCursor.nextSequence` and selects one segment;
- missing next sequence records an idle iteration and does not jump to a later sequence.

- [ ] **Step 5: Stop a contiguous batch at its first failed segment**

The startup/relocation batch may contain several contiguous segments. It must never continue to a later sequence after one expected segment fails. In the existing `for (segment in selected)` loop:

- change the `continue` after `segmentBytes == null` to `break`;
- change the `continue` after a required fMP4 init segment is missing to `break`;
- change the `continue` in the decode exception handler to `break`;
- in the `segmentEmitted == 0` branch, set `concreteError` and then `break`.

The resulting failure branches must have this shape:

```kotlin
            if (segmentBytes == null) {
                concreteError = "segment fetch failed sequence=${segment.sequence}"
                break
            }
```

```kotlin
            if (segment.initSegment != null && initBytes == null && !looksLikeTs(segmentBytes)) {
                concreteError = "missing fMP4 init segment sequence=${segment.sequence}"
                break
            }
```

```kotlin
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("Decode failed sequence=${segment.sequence} reason=${e.message}", e)
                concreteError = "decode failed sequence=${segment.sequence} reason=${e.message}"
                break
            }
```

```kotlin
            } else {
                concreteError = "decode produced no audio sequence=${segment.sequence}"
                break
            }
```

This guarantees that a failed sequence remains `decodeCursor.nextSequence` and that no later segment is marked processed or added to continuous coverage.

- [ ] **Step 6: Record successful segment coverage**

In the existing `if (segmentEmitted > 0)` block, compute mapped bounds once and record them after the synchronized processed-sequence update:

```kotlin
                val segmentStartTimelineUs = ptsMapping.timelineStartUs + segment.startOffsetUs
                val segmentEndTimelineUs = ptsMapping.timelineStartUs + segment.endOffsetUs
                synchronized(stateLock) {
                    if (resetGeneration == iterationGeneration) {
                        processedSequences += segment.sequence
                        decodedUntilUs = max(decodedUntilUs, segmentEndTimelineUs)
                    }
                }
                decodeCursor.recordDecoded(
                    sequence = segment.sequence,
                    startUs = segmentStartTimelineUs,
                    endUs = segmentEndTimelineUs,
                )
```

Do not record cursor coverage for failed or zero-frame segments. A failed expected segment remains the next expected sequence on the next playlist iteration.

- [ ] **Step 7: Add the pure companion helpers**

In `HlsAheadMediaDecoder`'s companion object, keep `DEFAULT_MAX_SEGMENTS_PER_ITERATION` and add:

```kotlin
        internal fun selectionTargetUs(
            playerPositionUs: Long,
            leadTimeUs: Long,
        ): Long = playerPositionUs

        internal fun priorityEndUs(
            playerPositionUs: Long,
            leadTimeUs: Long,
        ): Long = playerPositionUs + leadTimeUs.coerceAtLeast(0L)
```

Use `priorityEndUs(playerPositionUs, leadTimeUs)` from `HlsAheadDecodeCursor.beginRelocation` only if moving the helper into a shared pure object is necessary to avoid duplicate arithmetic; otherwise keep the cursor arithmetic and retain these helpers as explicit decoder policy tests. Do not use `leadTimeUs` inside `selectionTargetUs`.

- [ ] **Step 8: Perform the full static error check**

Re-read all six source/test files changed across Tasks 1-3:

- `HlsAheadDecodeCursor.kt`
- `HlsAheadDecodeCursorTest.kt`
- `HlsAheadSegmentSelector.kt`
- `HlsAheadSegmentSelectorTest.kt`
- `HlsAheadMediaDecoder.kt`
- `HlsAheadMediaDecoderTest.kt`

Verify statically:

- no call remains to the removed `HlsAheadSegmentSelector.select(...)` API;
- `selectionAnchor` is computed from raw player position, not `targetUs`;
- `targetUs` remains only for logging/iteration diagnostics;
- first relocation segment contains or is nearest to raw player position;
- priority selection is contiguous and bounded by `maxSegmentsPerIteration`;
- normal selection uses exact `nextSequence` and a max count of one;
- each successfully decoded segment advances cursor exactly once;
- failed segments do not advance sequence or coverage;
- seek, close, sequence rollback, and sequence/URL conflict reset cursor state;
- existing sequence PTS and PDT branches retain their prior mapping rules except that fresh no-PDT anchoring uses raw player position;
- no missing imports, unresolved references, type mismatches, unused imports, or unused local variables were introduced.

Also run only non-compiling repository checks:

```bash
git diff --check
git status --short
```

Do not run Gradle locally.

- [ ] **Step 9: Record deferred CI/device verification**

Record these as not run locally because `CLAUDE.md` prohibits compilation:

```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadDecodeCursorTest" --tests "*.HlsAheadSegmentSelectorTest" --tests "*.HlsAheadMediaDecoderTest" --tests "*.HlsSequencePtsTrackerTest" --tests "*.HlsAheadTimelineTest"
```

Expected CI result: all listed tests pass.

Runtime acceptance on the test source:

1. Enable real-time ASR and leading subtitles.
2. Start playback and confirm the first selected sequence covers raw `playerPositionUs`.
3. Confirm startup may decode multiple contiguous sequences only until mapped coverage reaches `playerPositionUs + leadTimeUs`.
4. Confirm later iterations select exactly the next sequence, regardless of normal position/lead changes.
5. Seek or force a large playback jump outside coverage; confirm selection restarts at the segment covering the new raw position and priority extends to new position plus lead time.
6. Confirm subtitles begin appearing at playback-matched PTS.

- [ ] **Step 10: Commit decoder integration**

```bash
git add tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoderTest.kt
git commit -m "fix(asr): keep ahead decoding on media sequence"
```

---

## Plan Self-Review

- **Spec coverage:** Task 1 implements raw-position coverage checks, priority end, next sequence, and reset behavior. Task 2 implements relocation lookup, priority contiguous selection, exact-next waiting, and no sequence skipping. Task 3 wires startup/relocation priority, normal sequence decoding, PTS mapping, lifecycle resets, static checks, and runtime acceptance.
- **Placeholder scan:** No `TBD`, deferred implementation placeholder, or unspecified test remains. CI/device commands are explicit and are intentionally marked unexecuted due repository policy.
- **Type consistency:** Cursor, selector, and decoder method/property names match across tasks. All time values are `Long` microseconds; sequence values are `Long`; selector output is `List<HlsMediaSegment>`.
