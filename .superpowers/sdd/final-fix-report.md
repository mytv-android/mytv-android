# Final Fix Report: ASR HLS Ahead Sequential Decoding

## Status

DONE_WITH_CONCERNS

## Findings-to-fix mapping

1. **Reset reanchors ahead of playback**
   - `HlsAheadMediaDecoder` now resets `decodedUntilUs` to the raw player position in the same `stateLock` critical section that clears processed sequences and resets the cursor/tracker after a sequence URL conflict or rollback.
   - The fresh sequence-PTS timeline anchor is independently derived from raw `playerPositionUs`, never the prior high-water mark.
   - `sequenceEpochResetReanchorsOldHighWaterAtRawPlayerPosition` covers an old 30s high-water with a 10s raw playback position.

2. **Coverage end can bypass exact-next**
   - `HlsAheadDecodeCursor.Plan` models the decision as either `RELOCATE` or `DECODE_NEXT`.
   - Upon ordinary forward movement beyond a right-open coverage boundary, it enters explicit waiting state and preserves `nextSequence`; the selector receives that exact sequence and returns no segment if it is absent, so later sequences cannot be selected.
   - A pending wait persists until the exact sequence decodes or an explicit lifecycle/timeline reset clears the cursor. A position behind coverage still relocates; a large forward jump when not already awaiting the exact sequence relocates based on the previous raw position delta versus the decoded segment duration.
   - Tests cover the coverage-boundary missing-next case and the state rule that preserves waiting while retaining relocation after normal decoding resumes.

3. **Mapped PTS gaps crash decoder**
   - `recordDecoded` still requires the exact next media sequence, but replaces coverage when its mapped PTS start is after the existing interval instead of throwing.
   - The disjoint mapped range is not merged into the old range.
   - `mappedGapReplacesCoverageAndAdvancesNextSequence` verifies coverage replacement, exact sequence advancement, and no crash path.

## Tests added or updated

- `HlsAheadDecodeCursorTest.coverageEndWaitsForPendingNextSequence`
- `HlsAheadDecodeCursorTest.largePositionJumpRelocatesInsteadOfWaitingForPendingNextSequence`
- `HlsAheadDecodeCursorTest.mappedGapReplacesCoverageAndAdvancesNextSequence`
- `HlsAheadSegmentSelectorTest.coverageBoundaryWaitsForMissingNextSequenceInsteadOfSelectingLaterSegment`
- `HlsAheadMediaDecoderTest.sequenceEpochResetReanchorsOldHighWaterAtRawPlayerPosition`
- Existing cursor tests were updated from the removed boolean predicate to the explicit planner result.

## Test-first record

The focused regression tests were added before corresponding implementation changes. Per repository policy, Gradle/compilation was not run locally; RED is recorded as expected rather than executed:

```text
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadDecodeCursorTest" --tests "*.HlsAheadSegmentSelectorTest" --tests "*.HlsAheadMediaDecoderTest"
```

Expected RED before implementation: unresolved `HlsAheadDecodeCursor.Plan` / `plan`, missing epoch reset helpers, and the old mapped-gap `check` failure. Expected GREEN in CI: all selected JVM tests pass.

## Static verification

- Re-read all modified production and test Kotlin sources.
- Confirmed no references remain to removed `needsRelocation`.
- Confirmed `Plan`, epoch reset helpers, and their callers use matching signatures.
- Confirmed the lock order remains `stateLock -> decodeCursor/sequencePtsTracker`; both reset operations and high-water realignment occur atomically under `stateLock` and retain generation checks.
- Confirmed raw player position remains the relocation/coverage input and fresh tracker anchor; lead time remains limited to cursor priority end.
- Confirmed exact-next selection remains in `selectContiguous`, so a missing or failed next sequence cannot advance to a later sequence.
- Confirmed no Compose/UI, `AsrPipeline`, subtitle-store, or unrelated code changed.
- Ran `git diff --check` successfully (exit 0; only repository CRLF warnings).

## Deferred CI command

```text
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadDecodeCursorTest" --tests "*.HlsAheadSegmentSelectorTest" --tests "*.HlsAheadMediaDecoderTest" --tests "*.HlsSequencePtsTrackerTest" --tests "*.HlsAheadTimelineTest"
```

## Commit

- Fix: `9aeba9b3d276c298b7ae43d7f042c0f3452ab8b3` — `fix(asr): preserve sequential ahead decode state`

## Final re-review compile fix

- Renamed the production helper parameter from `_previousDecodedUntilUs` to `previousDecodedUntilUs`, exactly matching the test's Kotlin named argument, and added `@Suppress("UNUSED_PARAMETER")` because the reset rule intentionally discards the old high-water value.
- Statically re-read `HlsAheadMediaDecoder.kt` and `HlsAheadMediaDecoderTest.kt`, confirmed the exact parameter/call match, and ran `git diff --check` successfully.
- Deferred test command remains:

```text
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadMediaDecoderTest"
```

- Compile-fix commit: `d870540f5893959fd0ff08124cde1b3ee4486d07` — `fix(asr): align epoch reset helper parameter`.

## Concerns

- Local Gradle compilation and JVM execution were intentionally deferred by `CLAUDE.md`; CI must run the command above.
- The large-jump distinction is intentionally minimal and pure: before a boundary wait starts, a forward delta greater than the last decoded segment duration relocates. Once a boundary wait starts, it remains pinned to exact-next until that sequence decodes or an explicit reset occurs, as required to avoid ordinary refresh-time skips.
- A pre-existing unrelated modification to `.superpowers/sdd/task-2-report.md` is not part of this fix and will not be committed.
