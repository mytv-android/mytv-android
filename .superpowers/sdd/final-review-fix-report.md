# Final Review Fix Report: ASR HLS Ahead Decoder + Streaming Fallback

Date: 2026-07-08

## Findings Fixed

### C1. Active HLS ahead decoding timeline mapping
- Updated `HlsAheadMediaDecoder` to stop using a persistent first-window `timelineStartUs`.
- Segment selection now uses the fetched playlist's own relative offsets for each iteration.
- Added per-iteration `playlistTimelineStartUs` anchoring so `playlistTimelineStartUs + segment.startOffsetUs` maps selected segments onto the media timeline for that playlist refresh.
- Kept monotonic PTS protection by clamping mapped frame PTS against `decodedUntilUs` and updating `decodedUntilUs` with media-timeline segment ends.

### I1. Farthest-future fallback selecting older pre-tail segments
- Updated `HlsAheadSegmentSelector` so target-beyond-horizon fallback first chooses the tail from the full playlist, then filters processed sequences from that tail.
- Added a regression test for the unchanged-playlist case where seq 3-7 are processed and seq 0-2 must not be selected as fallback.

### I2. Passive SourceTap blocking renderer fallback
- Disabled passive `Media3SourceTapAudioTap` takeover for non-A Media3 paths.
- Non-A paths now keep the normal data source and renderer ASR path, with logs showing `ASR input mode=RENDERER_STREAMING` or `RENDERER_OFFLINE` according to the playback-local resolved model.
- A-mode still suppresses renderer ASR feed with a no-op frame callback so active ahead decoding remains the only ASR input.

### I3. Late ahead results direct-displaying after fallback
- On ahead failure, Media3 now stops the decoder and detaches/discards the active ahead pipeline before renderer fallback setup.
- Added a Media3 ASR pipeline generation guard so subtitle results from stale pipeline collection jobs are ignored after rebuild/detach.
- Reset sentence-buffer state on ASR mode/pipeline changes so queued sentence collectors do not carry old mode semantics forward.
- Captured gated-display state at sentence completion and translation enqueue time so gated/ahead results cannot later direct-display if fallback has disabled gating.
- Added a future-entry guard to gated subtitle lookup.

### I4. Streaming fallback model init failure detaching ASR
- Media3 no longer stops an existing working ASR pipeline before a replacement model initializes successfully.
- Replacement pipelines are built first and swapped in only after successful initialization.
- If a playback-local streaming fallback model fails initialization, it is marked failed for this playback and the resolver retries with the user-selected model without overwriting `Configs.videoPlayerASRModel`.

## Modified Files

- `C:\PythonProject\mytv-android\tv\src\main\java\top\yogiczy\mytv\tv\ui\screensold\videoplayer\player\asr\HlsAheadMediaDecoder.kt`
- `C:\PythonProject\mytv-android\tv\src\main\java\top\yogiczy\mytv\tv\ui\screensold\videoplayer\player\asr\HlsAheadSegmentSelector.kt`
- `C:\PythonProject\mytv-android\tv\src\test\java\top\yogiczy\mytv\tv\ui\screensold\videoplayer\player\asr\HlsAheadSegmentSelectorTest.kt`
- `C:\PythonProject\mytv-android\tv\src\main\java\top\yogiczy\mytv\tv\ui\screensold\videoplayer\player\Media3VideoPlayer.kt`
- `C:\PythonProject\mytv-android\tv\src\main\java\top\yogiczy\mytv\tv\ui\screensold\videoplayer\player\VideoPlayer.kt`

## Static Check Results

- Re-read every modified Kotlin file after edits.
- Verified imports and references in modified files: no unresolved helper names remained; removed unused coroutine import after passive SourceTap branch removal.
- Verified new parameters/callbacks are wired locally: `translateCompleteSentence` call/signature, ASR generation guard, renderer fallback attach points, and HLS selector/decoder call sites.
- Verified no Compose code was modified and no `@Composable` context changes were introduced.
- Verified passive SourceTap is not used for non-A Media3 fallback paths.
- Verified playback-local fallback model selection does not write to `Configs.videoPlayerASRModel`.
- Ran `git diff --check`: passed with only existing Windows line-ending warnings for touched Kotlin/test files; no whitespace errors reported.
- Per instructions, did not compile locally and did not run Gradle tests.
