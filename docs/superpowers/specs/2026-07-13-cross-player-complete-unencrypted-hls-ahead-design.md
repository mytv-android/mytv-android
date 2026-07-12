# Cross-player unencrypted HLS ahead-ASR program design

**Date:** 2026-07-13

## Goal and delivery shape

Deliver ahead-of-playback ASR for Media3, IJK, and VLC across the following explicit unencrypted HLS subset. The work is one user-visible program implemented in three dependency-ordered phases, each preserving existing classic Media3 behavior and independently falling back when unsupported.

1. **Classic cross-player HLS:** shared HTTP/coordinator infrastructure, master playlists, alternate audio renditions, and Media3/IJK/VLC wiring.
2. **Timeline and media expansion:** discontinuities plus raw ADTS AAC, MP3, AC-3, EC-3, and AC-4 segments when Android exposes a compatible extractor/decoder.
3. **LL-HLS:** parts, delta updates, preload hints, blocking reload, and rendition reports.

“Supported unencrypted HLS” means only the tags and combinations named below. Unknown tags are ignored when RFC semantics allow clients to ignore them. An unknown tag that changes media addressing, encryption, decode initialization, or timeline interpretation permanently rejects ahead mode for that selection.

Excluded: AES-128, SAMPLE-AES, all DRM/key formats, DASH, RTSP/RTMP ahead fetch, SmoothStreaming, WebView, and custom IJK/VLC native binaries.

## Supported-subset matrix

| Area | Supported | Handling outside subset |
|---|---|---|
| Playlist versions | HLS versions 3–10 syntax used by listed tags | Accept higher version only if no unknown required behavior is encountered |
| Master | `EXT-X-STREAM-INF`, `EXT-X-MEDIA` AUDIO, `EXT-X-INDEPENDENT-SEGMENTS` | Unknown media-addressing/session-key behavior rejects ahead |
| Classic media | media/discontinuity sequence, target duration, endlist, PDT, map, byte range, gap, full `EXTINF` segments | Unknown timeline/addressing behavior rejects ahead |
| Containers | MPEG-TS, fMP4/CMAF, ADTS AAC, MP3, AC-3/EC-3/AC-4 where runtime supports them | Try another compatible rendition once, then fallback |
| LL-HLS | part-inf, part, server-control, skip, preload-hint PART, rendition-report | Unreconcilable delta reloads a full snapshot; unsupported part decode falls back |
| Security | ordinary HTTP(S), redirects, existing source headers/cookies/proxy/hosts rules | Any non-`NONE` key method, session key, or DRM rejects ahead |

## Shared architecture

### Ahead coordinator

A small coordinator is owned by each player. It:

- evaluates eligibility and resolves master to one concrete audio-bearing media playlist;
- owns `HlsAheadMediaDecoder` and ahead-mode `AsrPipeline` lifecycle;
- routes offline frames through existing `feedAhead` FIFO backpressure and streaming frames through `feed`;
- protects all late callbacks with a source-generation token;
- maps typed permanent failures to one fallback transition;
- cancels and clears state on source, seek, or selected-audio changes.

It does not abstract ordinary playback. Player adapters provide only current position, optional live/PDT mapping, selected-track observation, fallback hooks, and cue-result delivery.

### Shared HTTP contract

Ahead fetching uses a new player-independent request contract backed by the same configured OkHttp/Media3 networking rules already used by Media3, not IJK/libVLC native networking:

```text
request(uri, range?, inheritedHeaders, mode) ->
  status, finalUri, responseHeaders, cancellable byte stream
```

The factory receives the channel source’s user agent, referer/custom headers, proxy, hosts/custom DNS, and cookie jar. Master, child playlist, init, segment, part, and preload requests inherit those settings. Range requests add only `Range`. Query parameters are preserved during URI resolution.

On same-origin redirects all headers remain. On cross-origin redirects, `Authorization`, explicit `Cookie`, and other credential-bearing custom headers are stripped; the configured cookie jar decides cookies for the new origin. The final redirect URI is returned and becomes the base for relative URIs.

Blocking playlist requests use a cancellable read timeout of `max(3 * partTarget, 10 seconds)`, capped at 30 seconds. Logs use a hash/source generation plus scheme, host, and path; query strings, headers, cookies, licenses, and signed full URLs are never logged.

### ASR state machine

Per source generation:

- `DISABLED`
- `STARTING_AHEAD`
- `AHEAD_ACTIVE`
- `FALLBACK_STARTING`
- `FALLBACK_ACTIVE`
- `UNAVAILABLE`

Only generation-matching transitions are accepted. A permanent ahead failure transitions once. Seek restarts `STARTING_AHEAD`; source/track changes create a new generation.

Fallbacks:

- Media3: renderer PCM.
- IJK: native tap, considered active only after its first PCM frame. If no frame arrives within five seconds of playing state, transition to `UNAVAILABLE`. This is a liveness heuristic, not a claim that the remote `.so` has a capability API.
- VLC: `UNAVAILABLE`; the current no-op tap is not started as if functional.

`UNAVAILABLE` is logged and exposed through an internal callback/state for future UI use; this change does not add a new user dialog or toast.

## Player track observation

Use a nullable observation rather than assuming every core exposes the same metadata:

```text
playlistUri?, audioGroupId?, renditionName?, language?, label?,
channelCount?, codec?, bitrate?, nativeTrackId?, generation
```

| Core | Reliable fields | Heuristic/unavailable fields |
|---|---|---|
| Media3 | selected format language, label, codec, bitrate, channels; explicit user track change | child playlist URI and audio group are normally unavailable |
| IJK | native stream ID/index and available language/title/codec metadata | adaptive child URI and automatic variant switches are unavailable |
| VLC | native track ID and track name; explicit user track change | language/group/URI/bitrate often unavailable |

Selection priority:

1. exact normalized playlist URI when actually observed;
2. group/name/language match;
3. language/label/channels/codec match;
4. `DEFAULT=YES` compatible rendition;
5. `AUTOSELECT=YES` compatible rendition;
6. first compatible URI-bearing rendition;
7. muxed-audio variant nearest observed bitrate;
8. lowest-bandwidth compatible muxed-audio variant.

Query parameters remain part of URI identity. When metadata cannot uniquely match, the first deterministic choice is pinned across refreshes; it does not drift with adaptive player switches that the core cannot observe. Explicit user audio-track changes increment observation generation and force reselection.

## Phase 1: classic cross-player HLS

### Master resolver

Parse variants (URI, bandwidth/average bandwidth, codecs, resolution, referenced audio group) and audio renditions (group ID, name, language, URI, default/autoselect/forced, channels, characteristics). `EXT-X-SESSION-KEY` or any key method other than `NONE` rejects ahead.

A URI-bearing selected audio rendition is decoded directly. Otherwise decode the selected muxed variant playlist. Redirected final URIs are bases for child resolution.

### Core wiring

- Media3 moves existing ahead orchestration behind the coordinator while retaining current live-position mapping and renderer fallback.
- IJK prefers shared ahead for eligible HLS and uses `currentPosition * 1000` plus PDT/sequence mapping. Existing native PCM becomes fallback only.
- VLC uses `mediaPlayer.time * 1000`. Its native subtitle surface remains for embedded subtitles, while an application `SubtitleView` subscribes to common cues for ASR/translation.
- WebView remains unchanged.

## Phase 2: discontinuity and raw audio

### Two distinct generations

Do not conflate source invalidation with HLS discontinuity:

- **Source generation** changes for source, seek, or selected track and immediately invalidates all pending work/cues.
- **Timeline epoch** identifies a continuous PTS interval. Multiple timeline epochs may coexist in `PtsSubtitleStore` while ahead decoding crosses a future discontinuity.

At a discontinuity, reset decoder/VAD streaming state but preserve already recognized old-epoch cues until their natural end.

Anchor the new epoch:

1. with PDT, map from the snapshot’s program time;
2. without PDT, use previous contiguous coverage end plus declared segment/part/gap durations;
3. if continuity cannot be established, stop at the boundary, refresh, and wait until the player approaches it before re-anchoring—never assign a future boundary to current playback time.

Timeline identity is `(discontinuitySequence, mediaSequence, partIndex?)`. Backward or irreconcilable timestamps reject emission and trigger bounded recovery/fallback.

### Raw audio dispatch

A format sniffer dispatches TS, ISO-BMFF, ADTS, MP3, AC-3/EC-3, and AC-4. It then uses `MediaExtractor`/`MediaCodec`. Runtime extractor/decoder absence is a typed unsupported-codec result. Initialization bytes are prepended only where required. The resolver may try one other compatible rendition before permanent fallback.

## Phase 3: LL-HLS

### Snapshot and identity

Parse `EXT-X-PART-INF`, `EXT-X-PART`, `EXT-X-SERVER-CONTROL`, `EXT-X-SKIP`, `EXT-X-PRELOAD-HINT:TYPE=PART`, and `EXT-X-RENDITION-REPORT`.

Part identity is `(discontinuitySequence, mediaSequence, partIndex)`. Full-segment identity covers the same media sequence. Snapshot state retains at least the latest three target durations and all undecoded selected parts. A delta merge verifies skipped count, overlapping segment/part identity, discontinuity sequence, and URI/byte-range consistency. Failure immediately issues a request without `_HLS_skip`; uncertain state is not reused.

### Part decoding strategy

- Independent parts may be decoded as standalone units with the active init map.
- Non-independent fMP4/CMAF and TS parts use a bounded decode window beginning at the latest independent part (or segment boundary) and ending at the target part.
- The decode window is capped at one full media sequence or 12 seconds, whichever is smaller. If no valid boundary exists within the cap, ahead mode falls back rather than guessing.
- Replayed context PCM is discarded by source media PTS; only PTS greater than the coverage high-water mark is emitted.
- Once a full segment appears, it is skipped when all of its part duration/PTS range is already covered. If part coverage is incomplete, the full segment may fill only uncovered PTS.
- GAP parts advance declared timeline duration but emit no PCM.

This avoids requiring a long-lived `MediaExtractor` across mutable HTTP objects while supporting common CMAF/TS part layouts.

### Preload cache

A preload hint is fetched only when it is the next contiguous item needed for the lead window. Completeness is accepted only when:

- the declared byte-range length is fully received; or
- a later formal `EXT-X-PART` confirms the same URI/range and the buffered bytes match its complete length; or
- the bounded decode window reaches extractor EOS with valid monotonic samples after the last high-water PTS.

No coverage is published before that point. Cache limits are 4 MiB per object and 16 MiB total per source generation, least-recently-needed first. Source/track/seek generation changes clear it. HTTP 404/412/425 and incomplete responses mean “not ready,” not permanent failure.

### Reload algorithm

If `CAN-BLOCK-RELOAD=YES`, request the next needed `_HLS_msn` and `_HLS_part`; add `_HLS_skip=YES` only when `CAN-SKIP-UNTIL` covers retained snapshot history. Timeout uses the shared HTTP rule. On timeout or a server that rejects blocking parameters twice consecutively, use ordinary reloads for that source generation.

Ordinary LL reload interval is `max(partTarget / 2, 250 ms)`. Classic reload is `max(targetDuration / 2, 1 second)`. Transient failures back off up to one target duration. Rendition reports seed MSN/part only when switching among renditions in the same master and are verified against the returned snapshot before use.

## Lifecycle and errors

Start requires ASR enabled, source-preferred mode, HTTP(S) HLS evidence, no license/DRM, and no discovered encryption. Source/model readiness gates coordinator startup.

Seek/source/selected-track changes cancel requests, decode, collectors, and ASR jobs; clear pending PTS/translation/sentence state; reset model streaming state; then restart under a new source generation. Stop/release cancels reloads before decoder and model cleanup. Late callbacks are discarded.

Typed outcomes distinguish encryption/DRM, unsupported playlist feature, no rendition, codec/container absence, transient not-ready, timeline reconciliation, network, and decode failures. Transient errors retry. A permanent failure attempts at most one compatible-rendition reselection and one fallback transition. Playback never stops because ASR is unavailable.

## Acceptance and verification

Repository policy forbids local compilation, so code/tests are written and statically reviewed here but not executed. CI/device execution remains required before claiming runtime verification.

### Pure logic fixtures and expected outcomes

- Master fixtures select exact language/rendition, deterministic default, and muxed bitrate fallback.
- Cross-origin redirect tests strip credential headers; query-safe log formatting contains no query.
- Discontinuity fixture retains old-epoch cues and maps the next epoch to PDT or prior coverage end.
- Raw audio signature fixtures dispatch to the correct format or typed unsupported result.
- LL full/delta fixtures produce the same merged segment/part identities.
- Invalid delta triggers a full reload request without skip.
- Part coverage prevents duplicate PCM when a complete segment later appears.
- Blocking reload builds exact MSN/part/skip parameters and degrades after two rejections.
- Preload cache enforces 4/16 MiB limits and publishes no incomplete coverage.
- State-machine tests allow one generation-matching fallback and discard stale callbacks.

### Device matrix

For each applicable Media3/IJK/VLC source, tester records selected rendition and verifies cue timing within ±750 ms of the same speech heard by the player:

- classic muxed TS;
- fMP4 with init map;
- master with muxed variants;
- master with alternate-language audio and explicit audio switch;
- raw AAC, MP3, AC-3/EC-3/AC-4 where device codec exists;
- live discontinuity;
- LL-HLS full and delta updates, independent and bounded-context parts, preload hints;
- encrypted negative case;
- seek, channel switch, stop/restart, and fallback.

After source/seek/audio-track generation changes, zero stale cues from the invalidated generation may display. A future discontinuity may retain valid pre-boundary cues. Unsupported codecs/encryption must leave playback running and produce the expected fallback/unavailable state.

## Implementation boundaries

Expected changes are confined to shared ASR/HLS classes, three player integrations, VLC’s video/subtitle composition, and focused tests. Do not modify native libraries, unrelated playback/UI, create a branch, or compile locally.

Implementation proceeds phase by phase, preserving a coherent tree after each phase. The final static check rereads every modified file, audits imports/types/coroutine and Compose context/caller wiring, reviews the diff for unrelated changes, then commits automatically as required by repository instructions.
