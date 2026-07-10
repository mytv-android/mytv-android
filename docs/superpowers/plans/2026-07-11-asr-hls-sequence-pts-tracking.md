# ASR HLS Sequence PTS Tracking Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Keep no-PDT HLS ahead-ASR subtitles moving forward by assigning each media sequence a stable start PTS across rolling playlist refreshes.

**Architecture:** Add one pure Kotlin state holder that remembers `sequence -> (URL, start PTS, duration)`. `HlsAheadMediaDecoder` will use its stable timeline base only for live playlists without program date time; PDT and ended-playlist behavior remain unchanged. Existing sequence selection and de-duplication remain in place.

**Tech Stack:** Kotlin, AndroidX Media3, JUnit 4, Kotlin data classes/copies.

## Global Constraints

- Work only on the current `dev` branch; do not create or switch branches/worktrees.
- Keep the change limited to sequence-based PTS tracking and its regression tests.
- Do not alter ASR models, VAD, sentence buffering, subtitle UI, lead-time configuration, or segment-count limits.
- Do not run Gradle compilation or tests locally; add test-first coverage, then perform the repository-required static re-read check.
- After static checks pass, commit the implementation immediately.

## File Structure

- Create `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTracker.kt`: pure Kotlin sequence-to-PTS state and reset/conflict handling.
- Create `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTrackerTest.kt`: rolling two-segment, skipped-sequence, reset, and URL-conflict regressions.
- Modify `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt`: use the tracker for live no-PDT PTS mapping, clear it with decoder lifecycle, and keep `decodedUntilUs` monotonic.

---

### Task 1: Add sequence-based PTS tracker with regression coverage

**Files:**
- Create: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTrackerTest.kt`
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTracker.kt`

**Interfaces:**
- Consumes: `HlsMediaPlaylist`, `HlsMediaSegment` from `HlsMediaPlaylist.kt`.
- Produces:
  - `fun hasSequenceUrlConflict(playlist: HlsMediaPlaylist): Boolean`
  - `fun resolveTimelineStartUs(playlist: HlsMediaPlaylist, anchor: HlsMediaSegment, targetUs: Long): Long`
  - `fun reset()`

- [ ] **Step 1: Write the failing tracker tests**

Create `HlsSequencePtsTrackerTest.kt` with focused playlist helpers and these assertions:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsSequencePtsTrackerTest {
    @Test
    fun anchorsFirstWindowOnlyOnceAndKeepsOverlapStable() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        val firstBaseUs = tracker.resolveTimelineStartUs(
            playlist = first,
            anchor = first.segments[1],
            targetUs = 20_000_000L,
        )
        assertEquals(16_000_000L, firstBaseUs)

        val second = playlist(101L, "101.ts", "102.ts")
        val secondBaseUs = tracker.resolveTimelineStartUs(
            playlist = second,
            anchor = second.segments[1],
            targetUs = 40_000_000L,
        )

        assertEquals(20_000_000L, secondBaseUs)
        assertEquals(24_000_000L, secondBaseUs + second.segments[1].startOffsetUs)
    }

    @Test
    fun advancesAcrossPlaylistGapUsingTargetDuration() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        tracker.resolveTimelineStartUs(first, first.segments.first(), 10_000_000L)

        val later = playlist(104L, "104.ts", "105.ts")
        val laterBaseUs = tracker.resolveTimelineStartUs(
            playlist = later,
            anchor = later.segments.first(),
            targetUs = 99_000_000L,
        )

        assertEquals(26_000_000L, laterBaseUs)
    }

    @Test
    fun detectsSameSequenceWithDifferentUrl() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        tracker.resolveTimelineStartUs(first, first.segments.first(), 10_000_000L)

        assertFalse(tracker.hasSequenceUrlConflict(playlist(101L, "101.ts", "102.ts")))
        assertTrue(tracker.hasSequenceUrlConflict(playlist(100L, "replacement.ts", "101.ts")))
    }

    @Test
    fun resetAllowsFreshAnchor() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        tracker.resolveTimelineStartUs(first, first.segments.first(), 10_000_000L)
        tracker.reset()

        assertEquals(
            50_000_000L,
            tracker.resolveTimelineStartUs(first, first.segments.first(), 50_000_000L),
        )
    }

    private fun playlist(firstSequence: Long, vararg names: String): HlsMediaPlaylist =
        HlsMediaPlaylist(
            mediaSequence = firstSequence,
            targetDurationUs = 4_000_000L,
            hasEndList = false,
            segments = names.mapIndexed { index, name ->
                HlsMediaSegment(
                    url = "https://example.com/$name",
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

- [ ] **Step 2: Verify the tests are red by static inspection**

Do not invoke Gradle. Confirm that the tests reference the not-yet-created `HlsSequencePtsTracker`, so they would fail to compile before implementation. Record this limitation faithfully in the final report.

- [ ] **Step 3: Implement the minimal tracker**

Create `HlsSequencePtsTracker.kt`:

```kotlin
package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

class HlsSequencePtsTracker {
    private data class Entry(
        val url: String,
        val startPtsUs: Long,
        val durationUs: Long,
    )

    private val entries = mutableMapOf<Long, Entry>()

    @Synchronized
    fun hasSequenceUrlConflict(playlist: HlsMediaPlaylist): Boolean =
        playlist.segments.any { segment ->
            entries[segment.sequence]?.url?.let { it != segment.url } == true
        }

    @Synchronized
    fun resolveTimelineStartUs(
        playlist: HlsMediaPlaylist,
        anchor: HlsMediaSegment,
        targetUs: Long,
    ): Long {
        val overlap = playlist.segments.firstNotNullOfOrNull { segment ->
            entries[segment.sequence]
                ?.takeIf { it.url == segment.url }
                ?.let { entry -> entry.startPtsUs - segment.startOffsetUs }
        }
        val timelineStartUs = overlap ?: timelineStartAfterPrevious(playlist) ?:
            (targetUs - anchor.startOffsetUs)

        playlist.segments.forEach { segment ->
            entries[segment.sequence] = Entry(
                url = segment.url,
                startPtsUs = timelineStartUs + segment.startOffsetUs,
                durationUs = segment.durationUs,
            )
        }
        return timelineStartUs
    }

    @Synchronized
    fun reset() {
        entries.clear()
    }

    private fun timelineStartAfterPrevious(playlist: HlsMediaPlaylist): Long? {
        val first = playlist.segments.firstOrNull() ?: return null
        val previous = entries
            .filterKeys { it < first.sequence }
            .maxByOrNull { it.key }
            ?: return null
        val targetDurationUs = playlist.targetDurationUs ?: previous.value.durationUs
        val missingCount = (first.sequence - previous.key - 1L).coerceAtLeast(0L)
        return previous.value.startPtsUs + previous.value.durationUs +
            missingCount * targetDurationUs - first.startOffsetUs
    }
}
```

The algorithm intentionally prefers a matching sequence+URL overlap, then a forward sequence gap, and only then the one-time target anchor.

- [ ] **Step 4: Statically verify the tracker and tests**

Re-read both new files and check:

- test expectations: first base `16s`, overlap base `20s`, new sequence 102 start `24s`, gap sequence 104 base `26s`;
- imports resolve to JUnit 4 patterns already used by neighboring tests;
- `firstNotNullOfOrNull`, `maxByOrNull`, nullable Elvis precedence, and numeric types are valid Kotlin;
- no Android types enter the tracker, preserving JVM-testability;
- no unused imports or symbols are introduced.

Do not run Gradle.

---

### Task 2: Wire stable sequence PTS into ahead decoding

**Files:**
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt:31-41`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt:58-76`
- Modify: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt:119-220`

**Interfaces:**
- Consumes: `HlsSequencePtsTracker` from Task 1.
- Produces: live no-PDT frame PTS computed as `stableTimelineStartUs + segment.startOffsetUs + (rawPtsUs - firstRawPtsUs)`; PDT and ended-list mapping remain delegated to `HlsAheadTimeline`.

- [ ] **Step 1: Add tracker lifecycle state**

Near the parser field, add:

```kotlin
private val sequencePtsTracker = HlsSequencePtsTracker()
```

Inside both `seekTo()` and `close()`, call:

```kotlin
sequencePtsTracker.reset()
```

Keep the calls with the other decoder-session state resets so a seek or channel change cannot reuse the previous stream’s sequence mapping.

- [ ] **Step 2: Handle sequence reuse before selecting unprocessed segments**

Immediately after `selectionAnchor` is computed, detect conflicts only on live no-PDT playlists:

```kotlin
val useSequencePts = !playlist.hasEndList && !selectionAnchor.usesProgramDateTime
if (useSequencePts && sequencePtsTracker.hasSequenceUrlConflict(playlist)) {
    synchronized(stateLock) {
        if (resetGeneration != iterationGeneration) return
        processedSequences.clear()
    }
    sequencePtsTracker.reset()
}
```

This ordering is required: clear stale `processedSequences` before `HlsAheadSegmentSelector.select`, otherwise reused sequence numbers would be filtered out before they can receive a new PTS anchor.

- [ ] **Step 3: Replace only the live no-PDT mapping**

Replace the unconditional `HlsAheadTimeline.computePtsMapping(...)` call with:

```kotlin
val ptsMapping = if (useSequencePts) {
    val anchor = selected.first()
    HlsAheadTimeline.PtsMapping(
        timelineStartUs = sequencePtsTracker.resolveTimelineStartUs(
            playlist = playlist,
            anchor = anchor,
            targetUs = max(targetUs, synchronized(stateLock) { decodedUntilUs }),
        ),
        clampToDecodedUntilUs = false,
    )
} else {
    HlsAheadTimeline.computePtsMapping(
        playlist = playlist,
        selected = selected,
        targetUs = targetUs,
        selectionAnchor = selectionAnchor,
    )
}
```

This keeps PDT and ended-playlist behavior byte-for-byte on their existing code path. For a conflict/reset, `max(targetUs, decodedUntilUs)` prevents the fresh anchor from moving behind already emitted subtitles.

- [ ] **Step 4: Keep the decoded high-water mark monotonic without flattening frame PTS**

Do not alter the existing frame PTS formula. Change only the two `decodedUntilUs` assignments so the bookkeeping high-water mark always moves forward:

```kotlin
decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
```

and after a successfully emitted segment:

```kotlin
decodedUntilUs = max(decodedUntilUs, segmentEndTimelineUs)
```

Do not apply `max(decodedUntilUs, mapped)` inside the PTS mapper for sequence-tracked frames. That would flatten multiple valid frames onto one timestamp and recreate subtitle-key collisions.

- [ ] **Step 5: Perform the repository-required static error check**

Re-read all three modified/created Kotlin files in full:

- `HlsSequencePtsTracker.kt`
- `HlsSequencePtsTrackerTest.kt`
- `HlsAheadMediaDecoder.kt`

Verify:

- all new names and method signatures match exactly;
- `max` remains imported and used;
- non-local `return` inside the inline `synchronized` block is valid in `runIteration`;
- tracker state resets on `seekTo` and `close`;
- conflict clearing occurs before the processed-sequence snapshot and selection;
- only live no-PDT playlists use sequence tracking;
- no missing/unused imports, type mismatches, unresolved references, or coroutine-context violations were introduced;
- `git diff --check` reports no whitespace errors.

Do not run `./gradlew`, compilation, or tests. Explicitly report that JVM tests were added but not executed because `CLAUDE.md` prohibits local compilation.

- [ ] **Step 6: Commit the implementation**

```bash
git add \
  tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTracker.kt \
  tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt \
  tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTrackerTest.kt
git commit -m "fix(asr): keep ahead segment PTS continuous"
```

Expected: one implementation commit on `dev`; no unrelated files staged.

---

## Plan Self-Review

- Spec coverage: first anchor, rolling overlap, forward sequence gaps, URL reuse reset, frame-relative PTS, lifecycle reset, monotonic high-water bookkeeping, PDT preservation, and static-only verification are all assigned above.
- Scope: no parser/model changes, no epoch/discontinuity framework, no UI/ASR model changes.
- Type consistency: Task 2 consumes exactly the three public methods produced by Task 1.
- Verification limitation is explicit: tests are test-first artifacts but are not executed locally under the repository’s no-compilation rule.
