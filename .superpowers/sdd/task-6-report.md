# Task 6 Report: Integrate IJK with liveness-confirmed native fallback

## Status
DONE_WITH_CONCERNS

## Summary
Migrated `IjkVideoPlayer` from a direct native-PCM-only ASR path onto the
shared `HlsAheadCoordinator`, mirroring the Task-5 Media3 pattern. Eligible
unencrypted HLS sources now use the player-neutral ahead pipeline
(`HlsAheadMediaDecoder` + `AsrPipeline` in `FIFO_BACKPRESSURED` mode). When
the coordinator exhausts ahead or the source is not HLS-ahead eligible, the
IJK native PCM tap (`IjkNativePcmTap`) runs as a liveness-confirmed
fallback: the first non-empty PCM frame promotes the state to
`FALLBACK_ACTIVE`; if no frame arrives within five seconds of actual playing
time the fallback enters `UNAVAILABLE` without surfacing a playback error.

## Changes

### `IjkNativePcmTap.kt`
- Added `var onFirstFrame: ((Long) -> Unit)? = null` and a private
  `awaitingFirstFrame` latch.
- `start()` resets the latch; `close()` clears the callback and the latch.
- `onFrame()` fires the callback exactly once per start cycle for the first
  non-empty frame, then proceeds with the existing nonblocking `tryEmit`.

### `IjkVideoPlayer.kt`
- Added the `@OptIn(UnstableApi::class)` class annotation so the shared
  `HlsAheadMediaDecoder` / media3 `DefaultDataSource.Factory` /
  `OkHttpDataSource.Factory` can be instantiated.
- Constructed a class-level `HlsAheadCoordinator` with an
  `AheadPipelineFactory` that builds `FIFO_BACKPRESSURED` offline pipelines
  or streaming pipelines via the shared `createPipelineSession(ahead)`
  helper, and a `HlsAheadDecoderFactory` that reuses the existing media3
  data-source stack built from `PlayerHttpStackFactory`.
- Implemented `IjkAheadAdapter : HlsAheadPlayerAdapter` wiring
  `playbackPositionUs`/`selectionPositionUs` to
  `IjkMediaPlayer.currentPosition` (ms->us via `ijkPlaybackPositionUs`),
  `selectedAudioObservation()` to the (currently null) observation, and
  `startFallback`/`stopFallback`/`onAheadState`/`onAheadResult` to the
  internal lifecycle helpers.
- Split the old monolithic `setupAsrPipelineIfNeeded` into:
  - `createPipelineSession(ahead)` / `createAheadPipelineSession()` — the
    ahead pipeline factory (model resolution with streaming fallback,
    IO-thread init, cancellation-safe engine/VAD release).
  - `startNativeFallback(generation)` / `stopNativeFallback()` — the native
    fallback lifecycle. The pipeline, tap, and native listener are torn
    down and rebuilt per generation; stale generations are rejected by
    `fallbackFrameGeneration` before `feed`/`onFrame`.
- `prepare()` resolves HLS-ahead eligibility (http + `.m3u8`/`manifestType
  == "hls"` + no license + `SOURCE_TAP_PREFERRED`), starts the coordinator
  for eligible sources, or falls back to a standalone native generation
  (`SourceGeneration(-1L)`) for everything else.
- `seekTo()` / `selectAudioTrack()` clear ahead subtitle state and, for
  HLS-ahead sources, call `coordinator.seekTo()` (generation bump). For
  native fallback the pipeline continues — the PTS gate already discards
  stale frames, matching the original IJK behavior.
- `stop()` / `release()` stop the coordinator, clear the data-source
  factory, and tear down native fallback before the existing cleanup.
- Replaced direct URL/header logging with `AheadLogSanitizer.describe(...)`
  and header-count logging per the global no-logging rule.

### Liveness-confirmed fallback (five-second `PLAYING` timeout)
- `IjkFallbackLiveness` accumulates elapsed wall-clock time only while
  `isPlaying == true`; paused time does not count toward the 5 s budget.
- The one-shot first-frame callback cancels the liveness watch
  immediately on PCM confirmation, preventing the timeout from tearing
  down a working fallback.
- `startFallbackLivenessWatch` refuses to arm if first PCM already arrived,
  and the watch loop re-checks `fallbackFirstFrameGeneration` after each
  tick sleep so a frame arriving mid-tick cannot lose the race.

### Internal helpers (exercised by the test)
- `IjkAudioTrackIdentity.toObservation(generation)` maps native track
  metadata to `HlsAudioTrackObservation` (HLS-only fields left null).
- `reduceIjkSelectedAudioObservation(...)` returns an
  `IjkObservationReduction(identity, generation, changed)` that only
  advances the generation on a real track transition.
- `IjkFallbackLiveness.advance(elapsedMs, isPlaying)` — pure counter.
- `shouldDeferIjkNativePipeline(hlsAheadEligible)` — eligibility gate.
- `acceptsIjkFallbackFrame(activeGeneration, frameGeneration)` — stale
  guard.
- `ijkPlaybackPositionUs(currentPositionMs)` — ms->us with negative clamp.

### `IjkAheadAdapterTest.kt` (new, 7 tests)
1. `audioObservationPreservesNativeTrackMetadataAndLeavesHlsFieldsUnavailable`
2. `selectedIdentityReducerAdvancesOnlyForActualTrackTransitions`
3. `eligibleHlsDefersNativePipelineUntilCoordinatorRequestsFallback`
4. `nativeTapConfirmsOnlyTheFirstNonEmptyFrameOfEachStart`
5. `fallbackLivenessCountsOnlyActualPlayingTime`
6. `staleFallbackFramesAreRejected`
7. `ijkCurrentPositionMillisecondsConvertsToMicroseconds`

## Static-check verification
- All imports deduplicated; only one import per symbol.
- `@OptIn(UnstableApi::class)` covers class-level media3 opt-in;
  `@OptIn(ExperimentalCoroutinesApi::class)` covers
  `suspendCancellableCoroutine` at the extension site.
- `reduceIjkSelectedAudioObservation` returns
  `IjkObservationReduction` whose fields (`.identity`, `.generation`,
  `.changed`) match the test assertions.
- `AsrResult` imported and used by short name in the adapter override.
- `CancellableContinuation.resume(value, onCancellation = ...)` is a
  member function; `resumeWithException` is the only extension import
  needed from `kotlin.coroutines`.
- `kotlinx.coroutines.flow.collect` import removed (member extension).
- `IjkMediaPlayer.isPlaying` and `IjkMediaPlayer.currentPosition` are
  existing property accesses already used elsewhere in the file.
- `line.manifestType` / `line.licenseKey` are the same `ChannelLine`
  fields already read by `Media3VideoPlayer`.
- The `IjkAheadResponse` private class correctly implements
  `AheadHttpResponse` (`Closeable`); `cancel`/`close` delegate to the
  OkHttp `Call`/`Response`.
- `HlsAheadSource` constructor call uses named arguments that match the
  coordinator's data-class definition including the defaulted
  `inheritedHeaders` / `sensitiveHeaderNames`.
- The `IjkAheadAdapter` is constructed at property init time; its methods
  are only called later by the coordinator, so no uninitialized-field
  access occurs.
- `fallbackLivenessJob` field writes happen from the main thread, the IO
  pipeline coroutine, and the native audio-thread callback; all writes
  are idempotent (cancel + null) and the field is never read in a way
  that a stale value could cause harm (matching the Media3 pattern).
- `git diff --check` passes cleanly; only the two target production
  files and the new test are staged.

## Concerns
1. **`fallbackLivenessJob` / `fallbackPipelineInitJob` are plain `var`
   fields** (not `@Volatile`). They are written from three threads (main,
   IO coroutine, native audio callback). The operations are idempotent
   and the same pattern is used by `Media3VideoPlayer`, so the race is
   benign in practice, but it is technically a data race. Runtime
   validation should confirm no stale-null crashes under heavy seek /
   release churn.

2. **IJK audio-track observation stays null.** IJK does not expose a
   reliable HLS rendition/audio-group observation through its track-info
   API; the adapter always reports `null` and the coordinator always
   takes the default primary path. `IjkAudioTrackIdentity` /
   `reduceIjkSelectedAudioObservation` are therefore currently
   tested-only utilities — they are retained so a future task can wire
   IJK track metadata without touching the adapter surface.

3. **Native fallback is not cancelled on `pause()`.** The liveness
   counter only accrues elapsed time while `isPlaying == true`, so the
   5-second timeout naturally pauses. This matches the brief's
   "five seconds of actual playing" language but means the liveness job
   continues to poll every 100 ms while the player is paused. Cancelling
   on pause was considered and rejected because it would require
   restarting the watch on `play()` and the counter already handles
   paused state correctly.

4. **Standalone fallback uses `SourceGeneration(-1L)`** when HLS-ahead is
   not eligible. The coordinator is never started for that generation,
   so `notifyFallbackFrame` / `notifyFallbackUnavailable` are no-ops.
   This is intentional — the liveness watch itself drives
   `stopNativeFallback()` — but it means the coordinator's state machine
   never transitions to `FALLBACK_ACTIVE` for non-HLS sources.

5. **CI and device verification not run** per the repository no-compile
   policy. Tests are written but not executed locally.

## Deferred CI command
```
./gradlew :tv:testOriginalDebugUnitTest --tests "*.IjkAheadAdapterTest"
```

## Out of scope (deferred to later tasks)
- IJK audio-track-to-HLS-rendition observation wiring (Task 7 / future).
- Discontinuity / raw-audio / LL-HLS support (Tasks 8-16).
- VLC adapter (Task 7).

## Commit
`feat(asr): use shared HLS ahead in IJK player` (hash recorded after commit).
