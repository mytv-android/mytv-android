# Cross-player Complete Unencrypted HLS Ahead Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver ahead-of-playback ASR for Media3, IJK, and VLC for the explicitly supported unencrypted classic and low-latency HLS subset.

**Architecture:** Preserve the existing ASR pipeline, PTS-gated cue store, and player fallbacks. Add a player-neutral HLS coordinator, shared request stack, deterministic master/rendition selection, then extend the existing decoder with discontinuity-aware epochs, raw-audio dispatch, and bounded LL-HLS snapshot/part handling. Player adapters expose only clock, selected-track observations, fallback lifecycle, and result delivery.

**Tech Stack:** Kotlin/JVM, Android MediaExtractor/MediaCodec, Media3, OkHttp, Kotlin Coroutines/Flow, Jetpack Compose `AndroidView`, JUnit4.

## Global Constraints

- Work only on the current `dev` branch; do not create or switch branches/worktrees.
- Do not run Gradle, Kotlin compilation, Android lint, or tests locally. Add test source and record deferred CI commands, but report tests as not run.
- After every code slice, reread all modified files and statically check imports, types, coroutine ownership, callback wiring, and Compose context.
- Preserve ordinary playback and existing Media3 renderer-ASR fallback.
- Do not modify native IJK/VLC libraries, `ijkplayer-java`, `media`, or WebView.
- Reject AES-128, SAMPLE-AES, non-`NONE` key methods, session keys, and DRM from ahead mode without interrupting playback.
- Keep source generation separate from HLS discontinuity epoch.
- Never log query strings, request headers, cookies, licenses, authorization values, or full signed URLs.
- Commit each task after its static gate passes; do not amend or squash.

## File map

New focused production units under `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/`:

- `HlsAheadContracts.kt`: source generation, player observations, state and typed failures.
- `HlsAheadStateMachine.kt`: generation-guarded lifecycle/fallback transitions.
- `AheadHttpClient.kt`: cancellable redirects/range/blocking request contract.
- `PlayerHttpStackFactory.kt`: shared source networking rules.
- `HlsMasterPlaylist.kt`, `HlsMasterPlaylistParser.kt`, `HlsRenditionSelector.kt`: master model, parsing, deterministic selection.
- `HlsAheadCoordinator.kt`: player-neutral resolver/decoder/pipeline lifecycle.
- `HlsTimelineReconciler.kt`: discontinuity epoch anchoring.
- `HlsMediaFormatSniffer.kt`: TS/fMP4/raw-audio dispatch.
- `HlsLowLatencyModels.kt`, `HlsPlaylistSnapshot.kt`, `HlsDeltaSnapshotMerger.kt`: LL-HLS model/snapshot merge.
- `HlsPartDecodePlanner.kt`, `HlsCoverageTracker.kt`: bounded context and de-duplication.
- `HlsPreloadCache.kt`, `HlsReloadPolicy.kt`: bounded speculative bytes and reload decisions.

Existing integration files:

- `Media3VideoPlayer.kt`: migrate current ahead lifecycle to coordinator; retain renderer fallback/live mapping.
- `IjkVideoPlayer.kt`: prefer shared ahead, retain native PCM as liveness-confirmed fallback.
- `VLCVideoPlayer.kt`: use shared ahead and no false no-op fallback.
- `VideoPlayer.kt`: expose internal ahead state and carry generation/epoch into cue storage.
- `VideoPlayerScreen.kt`: preserve VLC native subtitle surface and add app-cue overlay.
- Existing HLS parser/decoder/timeline/store/pipeline files: extend surgically; do not replace proven sequence/cursor logic.

---

## Phase 1 — Classic cross-player HLS

### Task 1: Add lifecycle contracts and state machine

**Files:**
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadContracts.kt`
- Create: `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadStateMachine.kt`
- Test: `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/HlsAheadStateMachineTest.kt`

**Interfaces:**

```kotlin
@JvmInline value class SourceGeneration(val value: Long)

enum class AheadAsrState {
    DISABLED, STARTING_AHEAD, AHEAD_ACTIVE,
    FALLBACK_STARTING, FALLBACK_ACTIVE, UNAVAILABLE,
}

data class HlsAudioTrackObservation(
    val playlistUri: String? = null,
    val audioGroupId: String? = null,
    val renditionName: String? = null,
    val language: String? = null,
    val label: String? = null,
    val channelCount: Int? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val nativeTrackId: String? = null,
    val generation: Long,
)

sealed interface HlsAheadFailure { val isPermanent: Boolean }
data class EncryptionOrDrmFailure(val detail: String) : HlsAheadFailure
// permanent: UnsupportedPlaylistFeatureFailure, NoCompatibleRenditionFailure,
// UnsupportedMediaFailure; transient: TransientNotReadyFailure; configurable:
// AheadNetworkFailure, AheadDecodeFailure; timeline failures are permanent only
// after the decoder exhausts bounded recovery.

data class AheadStateSnapshot(
    val generation: SourceGeneration,
    val state: AheadAsrState,
    val fallbackStarted: Boolean,
)

class HlsAheadStateMachine {
    val snapshot: AheadStateSnapshot
    fun newGeneration(enabled: Boolean): AheadStateSnapshot
    fun onAheadActive(generation: SourceGeneration): Boolean
    fun onPermanentFailure(
        generation: SourceGeneration,
        fallbackAvailable: Boolean,
    ): AheadStateSnapshot?
    fun onFallbackActive(generation: SourceGeneration): Boolean
    fun onFallbackUnavailable(generation: SourceGeneration): Boolean
    fun disable(): AheadStateSnapshot
}
```

- [ ] Write tests proving stale generations cannot activate, a permanent failure starts fallback only once, no-fallback becomes unavailable, confirmation is required for fallback-active, a new generation invalidates callbacks, and disable clears the latch.
- [ ] Implement immutable failure types and a synchronized state machine with monotonically increasing generations and legal forward-only transitions.
- [ ] Reread all three files; verify every failure explicitly defines permanence and discontinuity is absent from `SourceGeneration`.
- [ ] Record deferred CI command: `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadStateMachineTest"` (not run).
- [ ] Commit: `feat(asr): add ahead lifecycle contracts`.

### Task 2: Share source HTTP rules with ahead requests

**Files:**
- Create: `.../asr/AheadHttpClient.kt`
- Create: `.../asr/PlayerHttpStackFactory.kt`
- Test: `.../asr/AheadHttpClientTest.kt`
- Modify: `.../player/VideoPlayer.kt`
- Modify: `.../player/Media3VideoPlayer.kt`

**Interfaces:**

```kotlin
data class PlayerHttpRequestConfig(
    val sourceUri: String,
    val inheritedHeaders: Map<String, String>,
    val hosts: Map<String, String>,
    val proxyUri: String?,
    val connectTimeoutMs: Long,
    val readTimeoutMs: Long,
)
data class PlayerHttpStack(
    val client: okhttp3.OkHttpClient,
    val inheritedHeaders: Map<String, String>,
    val userAgent: String?,
)
object PlayerHttpStackFactory {
    fun create(config: PlayerHttpRequestConfig): PlayerHttpStack
}
data class AheadByteRange(val offset: Long, val length: Long)
enum class AheadRequestMode { NORMAL, BLOCKING_PLAYLIST }
data class AheadHttpRequest(
    val uri: java.net.URI,
    val range: AheadByteRange? = null,
    val inheritedHeaders: Map<String, String> = emptyMap(),
    val mode: AheadRequestMode = AheadRequestMode.NORMAL,
    val readTimeoutMs: Long? = null,
)
interface AheadHttpResponse : java.io.Closeable {
    val status: Int
    val finalUri: java.net.URI
    val responseHeaders: Map<String, List<String>>
    val byteStream: java.io.InputStream
    fun cancel()
}
fun interface AheadHttpTransport {
    suspend fun execute(request: AheadHttpRequest): AheadHttpResponse
}
class AheadHttpClient(private val transport: AheadHttpTransport) {
    suspend fun request(request: AheadHttpRequest): AheadHttpResponse
}
object AheadRedirectPolicy {
    fun inheritedHeaders(
        from: java.net.URI,
        to: java.net.URI,
        headers: Map<String, String>,
    ): Map<String, String>
}
object AheadLogSanitizer {
    fun describe(generation: SourceGeneration, uri: java.net.URI): String
}
```

- [ ] Write fake-transport tests for same-origin retention, cross-origin credential stripping, safe-header retention, range construction, final redirect URI, ten-hop cap, cancellation/close, and query-free logs.
- [ ] Extract current Media3 hosts/DNS/proxy/cookie/UA/header/timeouts into `PlayerHttpStackFactory`; make Media3 playback and ahead consumers share one stack per source.
- [ ] Implement manual cancellable redirects; strip `Authorization`, `Cookie`, `Proxy-Authorization`, and credential-classified custom headers across origins; preserve URI query while never logging it.
- [ ] Add `VideoPlayer.buildPlayerHttpRequestConfig(playData)` and remove raw header/value logging.
- [ ] Statically audit response/call/body closure and compare every old Media3 network setting with the new factory.
- [ ] Record deferred CI command for `AheadHttpClientTest`; commit `refactor(player): share HTTP rules with ahead requests`.

### Task 3: Parse master playlists and select renditions

**Files:**
- Create: `.../asr/HlsMasterPlaylist.kt`
- Create: `.../asr/HlsMasterPlaylistParser.kt`
- Create: `.../asr/HlsRenditionSelector.kt`
- Tests: matching `HlsMasterPlaylistParserTest.kt`, `HlsRenditionSelectorTest.kt`
- Modify: `.../asr/HlsMediaPlaylistParser.kt` and its test.

**Interfaces:**

```kotlin
data class HlsVariant(
    val uri: String,
    val bandwidth: Long?,
    val averageBandwidth: Long?,
    val codecs: List<String>,
    val resolution: Pair<Int, Int>?,
    val audioGroupId: String?,
)
data class HlsAudioRendition(
    val groupId: String,
    val name: String,
    val language: String?,
    val uri: String?,
    val isDefault: Boolean,
    val isAutoselect: Boolean,
    val isForced: Boolean,
    val channels: Int?,
    val characteristics: List<String>,
)
data class HlsMasterPlaylist(
    val finalUri: String,
    val variants: List<HlsVariant>,
    val audioRenditions: List<HlsAudioRendition>,
    val independentSegments: Boolean,
)
sealed interface HlsMediaSelection { val playlistUri: String }
data class HlsRenditionPlan(
    val primary: HlsMediaSelection,
    val retry: HlsMediaSelection?,
)
class HlsRenditionSelector {
    fun select(
        master: HlsMasterPlaylist,
        observation: HlsAudioTrackObservation?,
        pinnedPlaylistUri: String?,
    ): HlsRenditionPlan?
}
```

- [ ] Add parser tests for quoted attributes, all declared variant/audio fields, redirect-base URI resolution, query preservation, session-key rejection, and required-unknown-tag rejection.
- [ ] Add selector tests for the exact eight-level priority order, pinning ambiguous choices, nearest bitrate, lowest-bandwidth fallback, and distinct retry.
- [ ] Implement case-insensitive tags/attributes with quoted-comma parsing; keep media parser focused on media playlists instead of returning “master unsupported.”
- [ ] Reject session keys and non-`NONE` key methods before child fetch.
- [ ] Statically verify normalized URI comparison keeps query and all old media-parser tests have coherent expectations.
- [ ] Commit `feat(asr): resolve classic HLS renditions`.

### Task 4: Add the player-neutral coordinator without wiring players

**Files:**
- Create: `.../asr/HlsAheadCoordinator.kt`
- Test: `.../asr/HlsAheadCoordinatorTest.kt`
- Modify: `.../asr/MediaAheadDecoder.kt`, `.../asr/HlsAheadMediaDecoder.kt`

**Interfaces:**

```kotlin
data class HlsAheadSource(
    val uri: String,
    val httpClient: AheadHttpClient,
    val hasLicenseOrDrm: Boolean,
    val hlsEvidence: Boolean,
)
data class AheadPipelineSession(
    val pipeline: AsrPipeline,
    val isStreaming: Boolean,
    val usesVad: Boolean,
)
fun interface AheadPipelineFactory { suspend fun create(): AheadPipelineSession? }
sealed interface AheadDecoderEvent {
    data object Active : AheadDecoderEvent
    data class Failure(val failure: HlsAheadFailure) : AheadDecoderEvent
}
interface HlsAheadPlayerAdapter {
    val fallbackAvailable: Boolean
    fun playbackPositionUs(): Long
    fun selectionPositionUs(): Long
    fun selectedAudioObservation(): HlsAudioTrackObservation?
    fun startFallback(generation: SourceGeneration)
    fun stopFallback()
    fun onAheadState(snapshot: AheadStateSnapshot)
    fun onAheadResult(generation: SourceGeneration, result: AsrResult)
}
class HlsAheadCoordinator(/* scope, factories, adapter */) : AutoCloseable {
    fun start(source: HlsAheadSource)
    fun seekTo(positionUs: Long)
    fun updateSelectedAudio(observation: HlsAudioTrackObservation?)
    fun notifyFallbackFrame(generation: SourceGeneration)
    fun stop()
    override fun close()
}
```

- [ ] Write fakes proving eligibility/DRM gates, primary/retry behavior, one fallback, stale result dropping, seek and track generation replacement, stop/late-callback safety, and offline `feedAhead` versus streaming `feed`.
- [ ] Extend decoder events without changing current decode selection/timeline behavior.
- [ ] Implement coordinator startup, master/media resolution, pinned selection, pipeline/decoder ownership, generation guards, retry, and cancellation order.
- [ ] Confirm coordinator imports no Media3/IJK/VLC type and current Media3 still owns its old orchestration in this commit.
- [ ] Commit `feat(asr): add player-neutral HLS ahead coordinator`.

### Task 5: Migrate Media3 to the coordinator

**Files:**
- Modify: `.../player/Media3VideoPlayer.kt`, `.../player/VideoPlayer.kt`
- Test: `.../player/Media3AheadAdapterTest.kt`

- [ ] Extract a pure selected-format-to-observation helper and test language, label, codec, bitrate, channels, nullable URI/group, and generation.
- [ ] Add internal `VideoPlayer.onAheadState`/`triggerAheadState` listeners without user-facing UI.
- [ ] Build the Media3 adapter using existing `Media3AsrPlaybackPosition` for player/ASR coordinates and renderer PCM for fallback.
- [ ] Replace old pending/monitor/collector lifecycle with coordinator calls from prepare, seek, explicit audio selection, stop, and release.
- [ ] Remove migrated fields only after searches prove old/new orchestration cannot run together; preserve existing `MediaSource` construction and renderer scheduling.
- [ ] Reread the whole modified files and audit every caller/callee/import.
- [ ] Commit `refactor(asr): move Media3 HLS ahead behind coordinator`.

### Task 6: Integrate IJK with liveness-confirmed native fallback

**Files:**
- Modify: `.../player/IjkVideoPlayer.kt`, `.../asr/IjkNativePcmTap.kt`
- Test: `.../player/IjkAheadAdapterTest.kt`

- [ ] Add tests for observation metadata, HLS not starting native tap early, first-frame one-shot confirmation, five-second playing-state timeout, stale-frame rejection, generation changes, and ms-to-us conversion.
- [ ] Add `onFirstFrame: ((Long) -> Unit)?` to the tap, firing once per start from nonblocking `tryEmit` flow.
- [ ] Split current setup into ahead pipeline factory and native fallback startup; prefer coordinator for eligible HLS.
- [ ] Enter `FALLBACK_ACTIVE` only after first PCM; after five seconds of actual playing with no frame, stop fallback and enter `UNAVAILABLE` without playback error.
- [ ] Cancel timeout and listeners on pause/source/seek/track/stop/release and preserve captured-player release safety.
- [ ] Commit `feat(asr): use shared HLS ahead in IJK player`.

### Task 7: Integrate VLC and add app-generated cue overlay

**Files:**
- Modify: `.../player/VLCVideoPlayer.kt`, `.../videoplayer/VideoPlayerScreen.kt`
- Test: `.../player/VlcAheadAdapterTest.kt`
- Keep or remove `.../asr/VlcAudioOutputTap.kt` only after a zero-reference search.

- [ ] Test observation/name/track ID, no fallback, time conversion, audio-generation change, and unavailable transition.
- [ ] Add VLC adapter/coordinator lifecycle; never instantiate the no-op tap as a working fallback.
- [ ] Preserve native subtitle surface for embedded subtitles and overlay an application `SubtitleView` subscribing to common cues with the same styling as Media3/IJK.
- [ ] Verify `AndroidView` and listener calls are in valid Compose context and overlay z-order is deterministic.
- [ ] Reread both full files; verify no behavior change for embedded subtitles or ordinary VLC playback.
- [ ] Commit `feat(asr): add VLC HLS ahead subtitle overlay`.

---

## Phase 2 — Discontinuity and raw audio

### Task 8: Model and reconcile discontinuity epochs

**Files:**
- Modify: `.../asr/HlsMediaPlaylist.kt`, `HlsMediaPlaylistParser.kt`
- Create: `.../asr/HlsTimelineReconciler.kt`
- Tests: parser test plus `HlsTimelineReconcilerTest.kt`

**Core types:**

```kotlin
data class HlsTimelineIdentity(
    val discontinuitySequence: Long,
    val mediaSequence: Long,
    val partIndex: Int? = null,
)
data class HlsTimelineEpoch(
    val sourceGeneration: SourceGeneration,
    val discontinuitySequence: Long,
)
sealed interface TimelineAnchorResult {
    data class Anchored(
        val epoch: HlsTimelineEpoch,
        val timelineStartUs: Long,
    ) : TimelineAnchorResult
    data object WaitForPlayerApproach : TimelineAnchorResult
    data class Rejected(
        val failure: TimelineReconciliationFailure,
    ) : TimelineAnchorResult
}
```

- [ ] Test discontinuity sequence accumulation, GAP duration, PDT anchoring, prior-coverage anchoring, wait instead of current-position guessing, backward rejection, and unchanged source generation.
- [ ] Add identity/discontinuity/gap fields with explicit defaults only where semantically safe; implement pure reconciler.
- [ ] Update every model constructor/test helper and verify sequence tracker/reconciler reset ownership.
- [ ] Commit `feat(asr): model HLS discontinuity epochs`.

### Task 9: Carry timeline epochs through ASR and cues

**Files:**
- Modify: `.../asr/AudioFrame.kt`, `AsrPipeline.kt`, `PtsSubtitleStore.kt`, `.../player/VideoPlayer.kt`
- Tests: `PtsSubtitleStoreEpochTest.kt`, `AsrPipelineBackpressureTest.kt`

- [ ] Test concurrent old/new epoch cues, source mismatch rejection, old cue natural expiry, reset synchronization with `feedAhead`, no cross-epoch chunking, and new-epoch result propagation.
- [ ] Add nullable epoch to `AudioFrame`/`AsrResult`; add `AsrPipeline.resetTimeline(epoch)` inside FIFO mutex, resetting chunks/VAD while rethrowing cancellation.
- [ ] Store source generation and timeline epoch in cue entries; source changes clear, discontinuity changes do not.
- [ ] Update all result/frame constructors using defaults for non-HLS paths; audit translation behavior.
- [ ] Commit `feat(asr): preserve cues across HLS epochs`.

### Task 10: Dispatch TS/fMP4 and raw audio formats

**Files:**
- Create: `.../asr/HlsMediaFormatSniffer.kt`
- Modify: `.../asr/MediaSegmentAudioDecoder.kt`
- Tests: `HlsMediaFormatSnifferTest.kt`, decoder tests.

**Core types:**

```kotlin
enum class HlsMediaContainer {
    MPEG_TS, ISO_BMFF, ADTS_AAC, MP3, AC3, EC3, AC4, UNKNOWN,
}
sealed interface SegmentDecodeOutcome {
    data class Success(val emittedFrames: Int, val lastPtsUs: Long?) : SegmentDecodeOutcome
    data class Unsupported(
        val container: HlsMediaContainer,
        val mimeType: String?,
    ) : SegmentDecodeOutcome
    data class Failure(val detail: String, val isPermanent: Boolean) : SegmentDecodeOutcome
}
```

- [ ] Add byte fixtures for robust two-sync TS, BMFF boxes, ADTS, ID3/MPEG audio, AC-3/EC-3 bitstream IDs, AC-4, and unknown/short data.
- [ ] Implement pure sniffer and typed decoder outcome; prepend init only for formats requiring it.
- [ ] Emit actual output sample rate/channels, carry epoch, release extractor/codec in all paths, and rethrow cancellation.
- [ ] Migrate every old integer-return call site and ensure GAP bypasses decoding.
- [ ] Commit `feat(asr): dispatch HLS raw audio containers`.

### Task 11: Integrate epoch reset and one rendition retry

**Files:**
- Modify: `.../asr/HlsAheadMediaDecoder.kt`, `HlsAheadCoordinator.kt`
- Tests: corresponding decoder/coordinator tests.

- [ ] Test two timeline epochs under one source generation, retained old cues, GAP coverage, one unsupported-rendition retry, one fallback, no irreconcilable frame, and stale-generation rejection.
- [ ] Add `AheadDecoderEvent.TimelineEpochChanged`; reset offline pipeline state or rebuild streaming session without clearing old valid cues.
- [ ] Map typed unsupported outcomes to the single retry plan and bounded timeline recovery.
- [ ] Audit cursor/sequence/reconciler reset scopes and confirm fallback never stops playback.
- [ ] Commit `feat(asr): decode across HLS discontinuities`.

---

## Phase 3 — LL-HLS

### Task 12: Parse LL-HLS tags and identities

**Files:**
- Create: `.../asr/HlsLowLatencyModels.kt`
- Modify: `.../asr/HlsMediaPlaylist.kt`, `HlsMediaPlaylistParser.kt`
- Test: `.../asr/HlsLowLatencyPlaylistParserTest.kt`

- [ ] Test PART-INF, PART, SERVER-CONTROL, SKIP, PART preload hints, rendition reports, query-preserving URIs, gap parts, malformed addressing, and classic-null behavior.
- [ ] Implement `HlsPart`, `HlsServerControl`, `HlsPreloadHint`, `HlsRenditionReport`, `HlsSkip`, and `HlsLowLatencyInfo`; derive part identity from discontinuity/media sequence/part index.
- [ ] Verify full segment and parts share media-sequence identity and non-PART hints are ignored.
- [ ] Commit `feat(asr): parse LL-HLS playlist parts`.

### Task 13: Merge full and delta snapshots

**Files:**
- Create: `.../asr/HlsPlaylistSnapshot.kt`, `HlsDeltaSnapshotMerger.kt`
- Test: `.../asr/HlsDeltaSnapshotMergerTest.kt`

- [ ] Test full/delta identity equivalence, skip mismatch, URI/range mutation, discontinuity mismatch, retained undecoded parts, deduplication, stable order, and immutable failure.
- [ ] Implement pure snapshot items and merger retaining at least three target durations plus undecoded selected parts.
- [ ] Return `RequireFullReload` on any uncertainty without mutating previous state.
- [ ] Commit `feat(asr): reconcile LL-HLS delta snapshots`.

### Task 14: Plan bounded part decode and coverage

**Files:**
- Create: `.../asr/HlsPartDecodePlanner.kt`, `HlsCoverageTracker.kt`
- Tests: matching planner/coverage tests.

- [ ] Test independent standalone, nearest boundary, 12-second/one-sequence caps, replay de-duplication, full-segment holes, complete-part suppression, GAP advance, and left-closed/right-open boundaries.
- [ ] Implement pure planner and PTS-based coverage tracker; never use URI/download order as coverage.
- [ ] Reject non-independent layouts with no bounded context instead of guessing.
- [ ] Commit `feat(asr): plan bounded LL-HLS part decoding`.

### Task 15: Add bounded preload cache and reload policy

**Files:**
- Create: `.../asr/HlsPreloadCache.kt`, `HlsReloadPolicy.kt`
- Tests: matching cache/policy tests.

- [ ] Test 4 MiB object/16 MiB generation limits, least-recently-needed eviction, incomplete invisibility, formal-part confirmation, exact MSN/part/skip query, timeout 10–30 seconds, two-rejection downgrade, success reset, no-skip full reload, signed-query preservation, and rendition-report seeding rules.
- [ ] Implement `Long` size accounting, URI+range cache keys, completion reasons, and a pure request policy.
- [ ] Use ordinary intervals `max(partTarget/2, 250ms)` and `max(targetDuration/2, 1s)`; cap transient backoff at target duration.
- [ ] Commit `feat(asr): add LL-HLS preload and reload policies`.

### Task 16: Integrate LL-HLS into the decoder

**Files:**
- Modify: `.../asr/HlsAheadMediaDecoder.kt`, `HlsAheadCoordinator.kt`
- Tests: decoder/coordinator integration tests.

- [ ] Test full/delta decode order, invalid-delta full reload, independent/bounded parts, replay suppression, full-segment suppression/hole filling, incomplete preload, 404/412/425 not-ready, blocking downgrade, generation cache clear, and unsupported-layout single fallback.
- [ ] Add snapshot merger, planner, coverage, preload, and reload policy ownership to decoder; prioritize contiguous formal parts and fetch preload only when it is exactly next.
- [ ] Make blocking failures transient; cancel calls before decoder/pipeline teardown; keep classic path outside part planner.
- [ ] Search `_HLS_msn|_HLS_part|_HLS_skip` and ensure only reload policy constructs them.
- [ ] Commit `feat(asr): complete LL-HLS ahead decoding`.

---

### Task 17: Final static verification and delivery record

**Files:**
- Create: `docs/superpowers/reports/2026-07-13-cross-player-complete-unencrypted-hls-ahead-report.md`
- Modify only production/test files that fail the static audit; make a focused fix commit for each independent defect.

- [ ] Reread every modified production/test file in full or in logically complete chunks.
- [ ] Search all new type/function names and verify signatures, nullability, imports, and call sites.
- [ ] Audit coroutine jobs, HTTP calls/streams, extractor/codec/pipeline ownership and cancellation order.
- [ ] Audit source generation versus timeline epoch, retry counts, stale callbacks, and cue clearing.
- [ ] Audit VLC Compose overlay and all caller/callee wiring.
- [ ] Run only non-compiling checks: `git status --short`, `git diff --check`, `git diff --name-only`, and inspect recent commits. Do not run Gradle.
- [ ] Write the report with implemented scope, commit list, tests added but not run, deferred CI command `./gradlew :tv:testOriginalDebugUnitTest`, device test matrix, and known runtime-dependent codec/native limitations.
- [ ] Commit report as `docs(asr): record cross-player HLS ahead delivery` after all code commits and static checks.

## Device acceptance matrix

The user tests each applicable stream/core and checks ASR cues against heard speech within ±750 ms:

- classic muxed TS;
- fMP4 with init map;
- master with muxed variants;
- master with alternate-language audio and explicit audio switch;
- raw AAC, MP3, AC-3/EC-3/AC-4 where the device exposes a decoder;
- live discontinuity;
- LL-HLS full/delta, independent and bounded-context parts, preload hints;
- encrypted negative case;
- seek, channel/source/audio-track switch, stop/restart, and fallback.

Zero stale cues from an invalidated source/seek/track generation may display. A future discontinuity may retain valid pre-boundary cues. Unsupported encryption/codec/layout must keep playback running and enter the expected fallback/unavailable state.
