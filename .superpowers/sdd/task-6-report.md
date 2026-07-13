# Task 6 Report: Integrate IJK with liveness-confirmed native fallback

## Status
DONE_WITH_CONCERNS

## Commits
- `7f1ea71a2e532a8eb55ac579ce73fd6709968d87` — initial IJK coordinator integration.
- `54f1dd4b0519cfd02921e599a45f2aa46e136c41` — review fixes for fallback-only state, track observation, lifecycle, model recovery, IO initialization, and atomic liveness.

## Final implementation

### Shared HLS ahead
- `IjkVideoPlayer` uses `HlsAheadCoordinator` and the same `PlayerHttpStackFactory`, `AheadHttpClient`, `DefaultDataSource.Factory`, and `HlsAheadMediaDecoder` pattern as Media3.
- Eligible unencrypted HTTP HLS (`SOURCE_TAP_PREFERRED`, `.m3u8`/HLS manifest evidence, no license) starts ahead without starting native PCM early.
- Offline ahead pipelines use `FIFO_BACKPRESSURED`; native fallback uses `CHASE_LATEST`; streaming pipelines use their streaming engine path.
- URL/header logging remains sanitized and query/header values are not logged.

### Fallback-only coordinator generations
- Added `HlsAheadCoordinator.startFallbackOnly()`.
- Non-HLS IJK ASR now enters a real monotonic coordinator generation and publishes `FALLBACK_STARTING`, followed by either first-frame-confirmed `FALLBACK_ACTIVE` or `UNAVAILABLE`.
- Removed the old `SourceGeneration(-1L)` sentinel.
- Starting another fallback-only generation tears down the prior fallback; stale frame/unavailable notifications are rejected by the shared state machine.

### Source/player/generation ownership
- Every prepare increments `sourceOwnershipToken`; stop/release invalidate it.
- `awaitingPreparedSourceToken` rejects stale `onPrepared` callbacks.
- Fallback callbacks require captured-player identity, current source readiness, and current fallback generation before installing/listening/feeding.
- Native listener installation occurs only after `onPrepared`, never before reset/data-source/prepare has completed; initialized tap/pipeline/listeners are attached on the main dispatcher after a final ownership check.
- Player clock/liveness reads use volatile main-thread snapshots (`lastPlaybackPositionMs`, `playbackIsPlaying`), so coordinator/IO collectors never call IJK JNI player getters after release.
- `stopNativeFallback()` clears listener, tap, pipeline, subtitle collector, frame collector, liveness job, init job, and generation arbiter ownership.

### Lifecycle
- `pause()` stops coordinator/fallback/listener/tap/pipeline/liveness and records resume intent.
- `play()` starts a fresh monotonic generation for a still-valid source.
- Standalone seek and explicit audio-track selection invalidate the old generation and restart after the operation reaches its lifecycle point (`onSeekComplete` or refreshed selected metadata).
- HLS seek uses coordinator generation replacement; track changes call `updateSelectedAudio` only when the selected identity changes.
- Stop/source/release clear all ownership, observations, model-recovery state, pending fallback generation, and listeners.

### Real IJK selected-audio observation
- Reads `IjkMediaPlayer.getTrackInfo()` and `getSelectedTrack(MEDIA_TRACK_TYPE_AUDIO)`.
- Maps selected `IjkStreamMeta` index, language, title, codec, channel count, and bitrate into `IjkAudioTrackIdentity`; playlist URI/group/rendition fields remain null because IJK does not expose them.
- `updateAudioInfo()` returns whether identity changed; prepared/seek/explicit selection update the coordinator only on a real transition.
- The reducer no longer owns a separate observation generation; coordinator `SourceGeneration` is the single generation.

### Model/VAD initialization and recovery
- `SherpaNativeLoader.ensureLoaded()`, engine construction/init, VAD construction/init, and cancellation checks all execute inside `withContext(Dispatchers.IO)`.
- If an auto-selected downloaded streaming model fails initialization, IJK retries the configured model once.
- Failure of the configured model returns unavailable; no recursion or repeated retry.
- Engine/VAD are released on init failure/cancellation.

### Native first-frame and liveness
- `IjkNativePcmTap` uses atomic start/close/first-frame latches and nonblocking `tryEmit`; frames received after `close()` are ignored.
- First-frame callback work is limited to atomic terminal arbitration plus posting follow-up coroutine work; it never waits and never mutates `Job` fields directly.
- `IjkFallbackLivenessArbiter` has generation-keyed `WAITING`, `CONFIRMED`, `TIMED_OUT`, and invalid states. First PCM and timeout race through one CAS; exactly one terminal decision wins.
- Timeout uses `SystemClock.elapsedRealtime()` and counts only intervals where `IjkMediaPlayer.isPlaying` is true.
- Timeout stops only ASR fallback and reports `UNAVAILABLE`; ordinary playback is unaffected.

## Tests added/updated

### `IjkAheadAdapterTest`
Covers observation mapping, real selected-track metadata mapping, real transition reduction, HLS native deferral, first-frame one-shot, playing-only liveness time, stale generation rejection, atomic terminal arbitration, lifecycle restart policy, configured-model retry, and ms-to-us conversion.

### `HlsAheadCoordinatorTest`
Added fallback-only tests proving `FALLBACK_STARTING`, adapter startup, monotonic generations, stale-frame rejection, current-frame activation, and no-fallback `UNAVAILABLE`.

## Verification
- Re-read all modified Kotlin files and checked imports, nullability, API signatures, callback wiring, cancellation order, selected-track APIs, generation ownership, listener cleanup, HTTP/data-source reuse, and coroutine context.
- `git diff --check`: passed (line-ending conversion warnings only).
- Gradle, compilation, lint, and tests were intentionally **NOT RUN** per repository/user constraints.

Deferred CI commands:
```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.IjkAheadAdapterTest"
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadCoordinatorTest"
```

## Concern
Runtime/device validation remains required for the patched native IJK PCM callback, codec/model initialization latency, and callback behavior under rapid pause/seek/source churn. No build or device execution was permitted.
