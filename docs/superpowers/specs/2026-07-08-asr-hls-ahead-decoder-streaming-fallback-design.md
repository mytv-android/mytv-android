# ASR HLS Active Ahead Decoder + Streaming Fallback Design

## Context

The current “leading subtitles” path does not actively decode future media. Media3 uses a passive `TeeDataSource`/`Media3SourceTapAudioTap` style path: ASR receives a copied segment only after the player has read and closed that segment. Increasing `videoPlayerASRLeadTimeMs` therefore only limits how far ahead a copied frame may be fed to ASR; it does not create future audio for ASR to recognize.

The target behavior is different:

- For Media3 HLS, actively decode and recognize future segments starting near `current playback position + leadTime`.
- For cases where active HLS ahead decoding is not applicable or fails, use a streaming ASR model by default when available.
- Do not pause playback to wait for subtitles.
- If subtitles are not ready by their PTS, do not show stale or unrelated text.

## Goals

1. Restore/rebuild an active HLS ahead decoder for Media3 HLS streams.
2. Interpret `videoPlayerASRLeadTimeMs` as the preferred future decode start offset: `currentPosition + leadTime`.
3. If the playlist does not yet contain `currentPosition + leadTime`, decode from the farthest available future point instead of waiting for the exact target.
4. Decode at most 5 future HLS segments per decode loop iteration.
5. Feed decoded future PCM frames into the existing `AsrPipeline` with stable media PTS.
5. Display ASR subtitles only when their PTS matches playback time; if no subtitle is ready, show none.
6. Automatically fall back to a streaming ASR model for non-HLS, unsupported HLS, or failed ahead decoding paths when enabled.
7. Keep playback uninterrupted: no automatic pause/hold for subtitle alignment.
8. Add enough logging to explain which ASR input mode is active and why fallback occurred.

## Non-Goals

- Do not implement active ahead decoding for VLC, IJK, RTSP, RTMP, or WebView in this change.
- Do not auto-download streaming ASR models during playback.
- Do not support DRM, AES-128, SAMPLE-AES, or other encrypted HLS segments in the active decoder.
- Do not implement LL-HLS partial segment or preload-hint decoding in the first version.
- Do not add a user-facing setting for the per-iteration segment count; keep it as a constant defaulting to 5.
- Do not pause video playback to wait for subtitle readiness.

## Recommended Approach

Use a two-layer ASR input strategy.

### Layer A: Media3 HLS Active Ahead Decoder

Enable this path when all conditions are true:

- Real-time ASR is enabled.
- Playback core is Media3.
- Current media is an HTTP/HTTPS HLS media playlist.
- The stream has no DRM/license key.
- The existing leading-subtitle mode is enabled (`ASRMode.SOURCE_TAP_PREFERRED`).
- The ahead decoder has not marked this stream unsupported.

When active, the player continues normal playback through the existing MediaSource. A separate HLS ahead decoder fetches the playlist, selects future segments starting near `currentPosition + videoPlayerASRLeadTimeMs`, decodes up to 5 unprocessed segments per iteration, maps their audio PTS to the playback media timeline, and emits `AudioFrame`s into `AsrPipeline`.

This path replaces passive `Media3SourceTapAudioTap` as the main leading-subtitle mechanism for Media3 HLS.

### Layer B: Streaming ASR Fallback

Use this path when Layer A is not applicable or fails:

- Non-HLS streams.
- HLS streams that are unsupported by the ahead decoder.
- HLS decode/fetch/PTS failures after retry thresholds.
- VLC/IJK/WebView/RTSP/RTMP paths.

Add a setting, default enabled:

```kotlin
Configs.videoPlayerASRAutoStreamingFallback: Boolean = true
```

When enabled and A is not active, model selection prefers a downloaded streaming model. If the user-selected model is already streaming, keep it. If the selected model is offline and a downloaded streaming model exists, use the streaming model for this playback session. If no downloaded streaming model exists, keep the selected model and log or surface that streaming fallback is unavailable.

## Components

### `MediaAheadDecoder`

Small interface for active ahead decoders:

```kotlin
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

Responsibilities:

- Actively locate future media around the playback position.
- Decode audio into PCM `AudioFrame`s.
- Report progress and unsupported/failure reasons.

It must not perform ASR recognition, subtitle rendering, model selection, or playback pause/hold logic.

### `HlsAheadMediaDecoder`

Implements `MediaAheadDecoder` for HTTP/HTTPS HLS media playlists.

Constructor shape:

```kotlin
class HlsAheadMediaDecoder(
    playlistUrl: String,
    dataSourceFactory: DataSource.Factory,
    scope: CoroutineScope,
    playerPositionUsProvider: () -> Long,
    leadTimeUsProvider: () -> Long,
    maxSegmentsPerIteration: Int = 5,
) : MediaAheadDecoder
```

Behavior:

1. Periodically fetch the playlist.
2. Parse HLS segment metadata.
3. Compute `targetUs = playerPositionUsProvider() + leadTimeUsProvider()`.
4. Select the segment covering `targetUs`, or the nearest segment after it.
5. If no segment reaches `targetUs`, select the farthest available future segment range in the current playlist window.
6. Decode at most 5 unprocessed segments per iteration.
7. Emit decoded `AudioFrame`s with media-timeline PTS.
8. Update `decodedUntilUs`, `unsupportedReason`, and `lastIterationSummary`.

Single segment failures should be skipped and logged. The decoder should only mark the stream unsupported after repeated failed iterations or hard unsupported playlist features.

### `HlsMediaPlaylistParser`

Keep playlist parsing independent and testable.

```kotlin
class HlsMediaPlaylistParser {
    fun parse(baseUrl: String, text: String): HlsMediaPlaylist?
}
```

Suggested output:

```kotlin
data class HlsMediaPlaylist(
    val mediaSequence: Long,
    val targetDurationUs: Long?,
    val hasEndList: Boolean,
    val segments: List<HlsMediaSegment>,
)

data class HlsMediaSegment(
    val url: String,
    val sequence: Long,
    val durationUs: Long,
    val startOffsetUs: Long,
    val programDateTimeUs: Long?,
    val byteRange: HlsByteRange?,
    val initSegment: HlsInitSegment?,
    val encryption: HlsEncryption?,
)
```

Parser support required for the first implementation:

- `#EXTM3U`
- `#EXTINF`
- `#EXT-X-MEDIA-SEQUENCE`
- `#EXT-X-TARGETDURATION`
- `#EXT-X-ENDLIST`
- `#EXT-X-PROGRAM-DATE-TIME`
- `#EXT-X-MAP`
- `#EXT-X-BYTERANGE`
- Basic `#EXT-X-KEY` detection for unsupported encryption.

Master playlists should be detected and reported unsupported in the first version.

### `MediaSegmentAudioDecoder`

Encapsulate media bytes to PCM frames.

```kotlin
object MediaSegmentAudioDecoder {
    suspend fun decodeSegment(
        segmentBytes: ByteArray,
        initSegmentBytes: ByteArray?,
        ptsMapper: (rawPtsUs: Long) -> Long,
        emitFrame: (AudioFrame) -> Unit,
    )
}
```

Responsibilities:

- Use `MediaExtractor` + `MediaCodec` to decode audio.
- Support TS segments.
- Support fMP4 segments when an init segment is available.
- Keep business timeline logic outside the decoder via `ptsMapper`.

### `Media3VideoPlayer` Wiring

`Media3VideoPlayer` orchestrates A vs B.

State to add:

- `aheadDecoder: MediaAheadDecoder?`
- `aheadDecoderCollectJob: Job?`
- `pendingAheadConfig: AheadDecoderConfig?`
- A simple ASR input mode enum or logging-only state: `AHEAD_HLS`, `RENDERER_STREAMING`, `RENDERER_OFFLINE`, `SOURCE_TAP_PASSIVE`.

When A starts:

- Close passive `sourceTap`.
- Disable renderer tap feeding to avoid duplicate ASR input.
- Clear timed/gated subtitle state for the stream.
- Enable PTS-gated subtitle display.
- Collect `aheadDecoder.frames` and call `asrPipeline.feed(frame)`.

When A stops or fails:

- Cancel collect job.
- Close ahead decoder.
- Clear future/timed subtitles from the failed path.
- Restore renderer tap feeding.
- Rebuild or choose the B pipeline if model selection changes to streaming fallback.

### Model Selection for B

Use a small function rather than a broad abstraction:

```kotlin
private fun resolveASRModelForPlayback(
    preferredModelId: String,
    allowStreamingFallback: Boolean,
    aIsActiveOrExpected: Boolean,
): ASRModel?
```

Rules:

1. If A is active or expected, respect the user-selected model.
2. If A is not active and streaming fallback is disabled, respect the user-selected model.
3. If A is not active and fallback is enabled:
   - use the selected model if it is streaming;
   - else use a downloaded streaming model if one exists;
   - else use the selected model and log that no streaming fallback model is available.

No model should be downloaded automatically during playback.

## Data Flow

### Active HLS Ahead Flow

1. `Media3VideoPlayer.prepare(line)` clears prior ASR/ahead state.
2. `getMediaSource(playData)` determines whether the URL is an eligible HLS media playlist and saves `AheadDecoderConfig`.
3. After `asrPipeline` is created, `startPendingAheadDecoderIfReady()` starts A if eligible.
4. `HlsAheadMediaDecoder` loops:
   - fetch playlist;
   - parse segments;
   - calculate `targetUs = playerPositionUs + leadTimeUs`;
   - select up to 5 unprocessed future segments at or after `targetUs`;
   - if `targetUs` is beyond the current playlist horizon, select the farthest available future segments instead;
   - fetch segment bytes and init bytes when needed;
   - decode audio;
   - emit mapped `AudioFrame`s.
5. `Media3VideoPlayer` feeds frames into `AsrPipeline`.
6. `AsrPipeline` emits `AsrResult`.
7. `VideoPlayer` stores results by PTS.
8. `triggerCurrentPosition()` refreshes PTS-gated cues.
9. If the cue for current PTS exists, show it; otherwise show no ASR subtitle.

### Fallback Flow

1. A is skipped or marked failed/unsupported.
2. `Media3VideoPlayer` stops A and restores renderer tap.
3. Model selection applies streaming fallback if enabled.
4. The renderer/audio tap feeds the selected ASR pipeline.
5. Streaming models emit partial/final results as soon as possible; offline models keep existing VAD/final behavior.

## PTS Mapping

Use the best available timeline anchor:

1. If segments have `#EXT-X-PROGRAM-DATE-TIME` and player position is also live-wall-clock based, use PDT-derived segment timing.
2. Otherwise use playlist-relative offsets anchored to the current playback position and the segment selected around `targetUs`.
3. For each decoded segment, map raw decoder PTS with a per-segment base:
   - first raw audio PTS in the segment becomes the estimated segment start PTS;
   - subsequent frames add `rawPtsUs - firstRawPtsUs`.
4. Detect obvious discontinuities or non-monotonic mapped PTS. Re-anchor per segment rather than allowing mapped PTS to go backwards.

This design favors monotonic media-timeline PTS over exact wall-clock precision.

## Failure and Fallback Policy

Hard unsupported cases should immediately disable A for the current stream and fall back to B:

- DRM/licenseKey on the channel line.
- HLS encryption tags with unsupported methods.
- Master playlist in the first version.
- Missing fMP4 init segment when required.
- No audio track detected across repeated segment decode attempts.

Transient cases should retry before fallback:

- Playlist fetch failure.
- Segment fetch failure.
- Individual segment decode failure.
- Empty media playlist during startup.

Recommended thresholds:

- Skip individual failed segments.
- Fall back after 3 consecutive decode loop iterations produce no frame and have a concrete error reason.
- Re-evaluate A on channel change or seek; do not permanently disable globally.

## Subtitle Display Semantics

In A mode:

- Only PTS-matched ASR entries may be displayed.
- If there is no current entry, show no ASR subtitle.
- Do not use `lastASRText` as a direct display fallback.
- Do not show stale floor entries whose end time has passed.
- Do not pause playback for subtitle readiness.
- Clear subtitle stores on seek/channel change to prevent old future subtitles from leaking into the new timeline.

`leadTime` affects future decode start, not display time. Subtitles still display at their media PTS.

## Settings

### Reuse Existing Leading Subtitle Mode

Reuse the existing experimental leading subtitle switch (`ASRMode.SOURCE_TAP_PREFERRED`) as the user-facing switch for active HLS ahead decoding.

Update text to clarify:

- Media3 HLS uses active future segment decoding.
- Unsupported streams automatically fall back.
- This does not display subtitles early; it prepares recognition early.

### Reuse Existing Lead Time

Continue using `videoPlayerASRLeadTimeMs`.

New semantics:

- `10s` means prefer starting active recognition around `current playback position + 10s`.
- If the playlist does not expose that much future media, use the farthest available future segment range.
- It is not an ahead window end.
- It is not a subtitle display offset.

### Add Streaming Fallback Setting

Add:

```kotlin
var videoPlayerASRAutoStreamingFallback by SpState.boolean(
    KEY.VIDEO_PLAYER_ASR_AUTO_STREAMING_FALLBACK.name,
    true,
)
```

Settings label idea:

- “非领先路径优先流式模型”
- Description: “当 HLS 主动领先不可用或失败时，优先使用已下载的流式 ASR 模型以降低字幕延迟；不会在播放中自动下载模型。”

### Segment Count

Keep max segments per iteration as an internal constant:

```kotlin
private const val DEFAULT_MAX_SEGMENTS_PER_ITERATION = 5
```

Do not expose in UI for this change.

## Compatibility

### Media3 + HLS

Primary supported path.

Supported first-version features:

- Media playlist.
- Live and VOD-like HLS media playlists.
- `EXT-X-MEDIA-SEQUENCE`.
- `EXT-X-PROGRAM-DATE-TIME`.
- TS segments.
- fMP4 segments with `EXT-X-MAP`.
- Byte ranges.

Unsupported first-version features:

- DRM/license key.
- Encrypted segments.
- Master playlist direct active decoding.
- LL-HLS partial segments/preload hints.

### Media3 + Non-HLS

Use B with renderer tap and streaming fallback when possible.

### IJK

Keep IJK native PCM tap. Do not implement active HLS ahead decoding for IJK. Streaming fallback model selection can still apply when A is not active.

### VLC

Keep current VLC path. Because the current VLC tap may not emit real PCM frames, this design does not promise VLC ASR improvements.

### WebView

No A path. B only helps if a real PCM tap exists; current WebView playback has no such tap.

## Observability

Add logs at mode transitions and each ahead loop iteration.

Mode logs:

- `ASR input mode=AHEAD_HLS`
- `ASR input mode=RENDERER_STREAMING`
- `ASR input mode=RENDERER_OFFLINE`
- `ASR fallback: reason=... model=...`

Ahead iteration summary:

- `playerPositionUs`
- `leadTimeUs`
- `targetUs`
- `playlistSegmentCount`
- `selectedCount`
- `attemptedDecodeCount`
- `emittedFrameCount`
- `decodedUntilUs`
- `unsupportedReason`

These logs are required for diagnosing “lead time feels unchanged.”

## Verification Strategy

The repository instruction says not to compile locally. Verification should use static review, focused unit tests where practical, and runtime logs on device.

### Static Checks After Code Changes

Re-read every modified file and verify:

- No missing imports or unresolved references.
- No unused imports/variables introduced.
- No Compose context violations.
- All new settings keys are wired through `Configs` and settings UI.
- Ahead decoder jobs are cancelled in `prepare`, `seek`, `reInitPlayer`, and `release` as appropriate.
- Renderer tap, passive SourceTap, and ahead decoder do not feed the same pipeline simultaneously.
- A failure restores renderer tap before B starts.
- `leadTimeMs` is used as decode start offset.
- A-mode display never direct-renders `lastASRText` when no PTS entry is ready.

### Unit Test Targets

Add or update JVM unit tests for pure Kotlin logic if the existing test setup supports it.

`HlsMediaPlaylistParserTest` cases:

- media sequence parsing;
- segment duration and start offset;
- relative URL resolution;
- program-date-time parsing;
- byte-range parsing;
- `EXT-X-MAP` parsing;
- encrypted playlist detection;
- master playlist detection.

Segment selection tests:

- prefer starting from `current + leadTime` when that target exists in the playlist window;
- fall back to the farthest available future segment range when `current + leadTime` is beyond the playlist horizon;
- select max 5 segments;
- avoid processed segment repeats;
- clear processed set on seek;
- prefer PDT anchors when present.

### Runtime Verification

On a device/TV:

1. Enable real-time ASR.
2. Enable leading subtitles.
3. Set lead time to 10 seconds.
4. Play a normal Media3 HLS stream.
5. Confirm logs show:
   - `ASR input mode=AHEAD_HLS`;
   - `leadTimeUs=10000000`;
   - `selectedCount` up to 5;
   - `decodedUntilUs` ahead of current playback PTS.
6. Confirm subtitles appear at the correct media time when ready.
7. Confirm no stale subtitles appear when ASR is not ready.
8. Test unsupported/non-HLS stream and confirm fallback to streaming model or documented offline fallback.

## Success Criteria

1. Media3 HLS with leading subtitles enabled uses active future segment decoding rather than passive `TeeDataSource` as the main path.
2. `videoPlayerASRLeadTimeMs` controls the preferred future decode start offset; when the target is unavailable, selection uses the farthest available future playlist range.
3. Each ahead decode loop processes no more than 5 future segments.
4. Subtitles that are recognized ahead of playback are displayed at the correct PTS.
5. If no subtitle is ready for the current PTS, no stale ASR subtitle is displayed.
6. A unsupported/failure conditions fall back to renderer tap and streaming model preference when possible.
7. Playback is never automatically paused for subtitle alignment.
8. Logs make it clear whether A or B is active and why fallback occurred.

## Implementation Notes

- Prefer surgical restoration of historical ahead decoder ideas, but adapt them to the current HEAD instead of copying stale wiring wholesale.
- Avoid reintroducing historical alignment hold/pause behavior.
- Keep parser and segment selection isolated from Android media decoding so they can be tested independently.
- Keep model auto-selection playback-local: do not overwrite the user’s saved ASR model setting when streaming fallback chooses a different model for one playback session.
