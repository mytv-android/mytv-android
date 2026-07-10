# Task 2 Report: Wire stable sequence PTS into ahead decoding

## Status

**DONE**

- Commit: `d85aac65` on `dev` (parent `85a492a6` = Task 1).
- Commit message: `fix(asr): keep ahead segment PTS continuous`.
- Files changed: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt` (1 file, +31 / -16).
- The other two files in the brief's `git add` list (`HlsSequencePtsTracker.kt`, `HlsSequencePtsTrackerTest.kt`) were already committed in Task 1 and unchanged; `git add` was a no-op for them, so no unrelated files were staged.

## Changes per step

### Step 1: Tracker lifecycle state
- Added `private val sequencePtsTracker = HlsSequencePtsTracker()` next to `parser` (decoder line 32).
- Called `sequencePtsTracker.reset()` inside `seekTo()` (after the `synchronized` block, line 67) and `close()` (after the `synchronized` block, line 79). The reset is outside the lock because `HlsSequencePtsTracker` is itself `@Synchronized`; placing it after the session-state reset keeps ordering: bookkeeping clears first, then the tracker.

### Step 2: Conflict detection before snapshot
- Inserted between `computeSelectionAnchor` and the processed-sequences snapshot (decoder lines 123-130):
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
- `useSequencePts` gates both this block and Step 3, so PDT playlists and `#EXT-X-ENDLIST` playlists never touch the tracker.
- Ordering verified: stale `processedSequences` are cleared before the snapshot is taken at line 131, which is itself before `HlsAheadSegmentSelector.select` at line 134.

### Step 3: Replace only the live no-PDT mapping
- The unconditional `HlsAheadTimeline.computePtsMapping(...)` is now an `if (useSequencePts) { ... } else { computePtsMapping(...) }` (decoder lines 158-175).
- Sequence-tracked branch constructs `HlsAheadTimeline.PtsMapping` with:
  - `timelineStartUs = sequencePtsTracker.resolveTimelineStartUs(playlist, anchor = selected.first(), targetUs = max(targetUs, synchronized(stateLock) { decodedUntilUs }))`.
  - `clampToDecodedUntilUs = false`.
- `max(targetUs, decodedUntilUs)` ensures a freshly anchored (post-reset) timeline cannot land behind already-emitted subtitles.
- PDT and ended-list behavior is byte-for-byte preserved on the `else` branch.

### Step 4: Monotonic decoded high-water mark
- Per-frame assignment (line 210): `decodedUntilUs = max(decodedUntilUs, frame.ptsUs)` (previously branched on `clampToDecodedUntilUs`).
- Per-segment assignment (line 235): `decodedUntilUs = max(decodedUntilUs, segmentEndTimelineUs)` (previously branched on `clampToDecodedUntilUs`).
- Frame PTS formula at line 203 (`ptsMapping.timelineStartUs + segment.startOffsetUs + (rawPtsUs - first)`) is unchanged - frames keep their relative spacing.
- The `ptsMapper` lambda at line 205 still reads `ptsMapping.clampToDecodedUntilUs`. For the sequence-tracked path this is `false`, so frames are returned unclamped (no flattening). For PDT/ended-list it retains its prior value, preserving old behavior.

## Static error check (Step 5)

Re-read in full: `HlsSequencePtsTracker.kt`, `HlsSequencePtsTrackerTest.kt`, `HlsAheadMediaDecoder.kt`.

| Check                                                                  | Result |
| ---------------------------------------------------------------------- | ------ |
| Method signatures match tracker public surface                         | OK     |
| `max` imported (line 19) and used (164, 205, 210, 235)                 | OK     |
| Non-local `return` inside inline `synchronized` at line 126            | OK     |
| Tracker resets in `seekTo` (67) and `close` (79)                       | OK     |
| Conflict clear precedes snapshot (131) and `select` (134)              | OK     |
| Only live no-PDT uses sequence tracking                                | OK     |
| No missing/unused imports, type mismatches, unresolved references      | OK     |
| No `suspend` calls inside `synchronized` blocks (no context violation)  | OK     |
| `git diff --check`                                                     | exit 0 |

Notes from the static review:

- `HlsSequencePtsTracker` lives in the same package, so no import line was added; this matches the brief.
- The `return` inside the `synchronized { }` lambda at line 126 is a non-local return from the inline `synchronized` function within the suspend function `runIteration`. The same pattern is already used elsewhere in the file (e.g., line 132-133 `?: return`), and `synchronized` is declared `inline` in `kotlin.synchronized`, so the Kotlin compiler accepts this.
- `selected.first()` is safe because `selected.isEmpty()` is handled at lines 142-157 (`return` before reaching the mapping).
- The CRLF warning emitted by `git diff --check`/`git add` is the pre-existing Windows line-ending policy of the repo and is not a whitespace error; exit code was 0.

## Verification limitation

JVM unit tests for the tracker (`HlsSequencePtsTrackerTest.kt`) exist from Task 1 but **were not executed**. Per `CLAUDE.md` section "Do not compile the project locally", no `./gradlew`, compilation, or test run was performed. Verification is limited to the static re-read above; end-to-end behavior should be exercised on-device or in a CI that permits compilation.

## Concerns

None blocking. Minor observations:

1. **Thread-safety of the conflict-check-then-reset sequence.** `hasSequenceUrlConflict` and `reset` are individually `@Synchronized` on the tracker, but the brief specifies them as two separate calls (conflict check, then clear `processedSequences` under `stateLock`, then tracker reset). Another thread could in principle call `seekTo` between them, but `seekTo` itself calls `reset()` and bumps `resetGeneration`, so the worst case is a redundant reset - no correctness impact.
2. **`firstRawPtsUs` is per-segment.** This is unchanged from the existing code and is the intended behavior: the first raw PTS of each segment is the local reference, then the segment's `startOffsetUs` plus the timeline base positions it on the global timeline. Verified consistent with the tracker's contract.
3. **No on-device verification.** Static checks pass; runtime behavior (especially across real rolling-live URL reuse) should be smoke-tested on a device before considering the fix fully validated.

## Final review fixes: rollback, ENDLIST continuity, and bounded state

### Status

- Pending commit hash: recorded after the required commit below.
- Files: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoder.kt`, `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTracker.kt`, `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsSequencePtsTrackerTest.kt`, and `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadMediaDecoderTest.kt`.

### Finding resolutions

1. **Sequence rollback state retained:** `HlsSequencePtsTracker.hasSequenceRollback()` detects a no-overlap window whose highest sequence precedes the latest retained sequence. The decoder clears `processedSequences` and resets the tracker before taking its selection snapshot. A reset anchors from `max(targetUs, decodedUntilUs)`; normal sequence refreshes preserve their existing target anchor.
2. **Live no-PDT to ENDLIST coordinate change:** Decoder-session state records that the sequence timeline has been established. A later no-PDT ENDLIST continues through the tracker without decoded-until clamping. A decoder that begins at ENDLIST remains on the original `HlsAheadTimeline.computePtsMapping()` VOD path. Seek and close clear the session state; PDT always uses its existing path.
3. **Unbounded sequence and processed state:** After each tracker resolve, retained entries are exactly the current playlist sequences plus at most the greatest prior sequence, which supplies forward-gap interpolation. Before selection, `processedSequences` removes values below the current playlist first sequence while keeping current-window de-duplication intact.

### Exact JVM tests added

- `HlsSequencePtsTrackerTest.detectsDisjointSequenceRollbackBeforeStalePredecessorCanBeUsed`
- `HlsSequencePtsTrackerTest.retainsCurrentWindowAndLatestPredecessorOnly`
- `HlsAheadMediaDecoderTest.keepsEstablishedSequenceTimelineWhenLivePlaylistEnds`
- `HlsAheadMediaDecoderTest.initiallyEndedPlaylistKeepsPlaylistRelativeMapping`
- `HlsAheadMediaDecoderTest.programDateTimePlaylistDoesNotUseSequenceTimeline`

### Static expected-value derivations

- Rollback test: reset window `[1,2]` anchors `1` at 50s. Its 4s duration places `2` at 54s. Window `[3,4]` overlaps only through predecessor `2`, so its timeline start is `54s + 4s - 0s = 58s`.
- Retention test: `[100,101]` anchors at 10s/14s; `[101,102]` retains 100,101,102; `[102,103]` retains only predecessor 101 plus 102,103. For `[105,106]`, predecessor 103 is at 22s with 4s duration and one missing sequence 104 at target duration 4s, yielding `22s + 4s + 4s = 30s`.
- ENDLIST test: `!usesProgramDateTime && (!hasEndList || hasEstablishedSequenceTimeline)` is true for a no-PDT ENDLIST following live sequence mapping, false for an initial no-PDT ENDLIST, and false for PDT regardless of session state.

### Commands actually run

- `git log --oneline -8; git status --short`
- `git diff --check`
- `git diff --stat`
- targeted `git diff` / `git diff --no-index` reviews
- static full-file reads and symbol searches for the tracker, decoder, and tests.

### Verification limitation

No Gradle command, compilation, or test execution was run, per `CLAUDE.md`. The pure JVM tests above were added and their expected values derived statically; CI or an Android-capable environment must execute them.

### Concerns

- The rollback check/reset remains two tracker calls around the decoder state lock, as inherited from the existing URL-conflict flow. A concurrent seek advances `resetGeneration`, so a stale iteration exits; otherwise the only plausible outcome is a redundant safe reset.
- Runtime validation remains needed for real streams that switch from a rolling no-PDT live playlist to ENDLIST and for long-running playlists.
