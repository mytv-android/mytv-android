# Media3 Audio Sidecar Report

**Date:** 2026-07-14
**Branch:** dev
**Base HEAD:** 2b4c72b7

## Summary

Replaced the hand-written `HlsAheadMediaDecoder` download/decode route with a hidden
Media3 audio sidecar (`Media3AudioSidecar`). The sidecar is a muted, surface-less
`ExoPlayer` that shares the same `PlayerHttpStack` / `DataSource.Factory` as the visible
player and captures PCM via a `BaseAudioProcessor` inserted into its audio sink.

### Player matrix

| Player | Eligible HLS source | Fallback |
|--------|--------------------|----------|
| **Media3** | Renderer PCM (no sidecar — avoids double-open) | Renderer PCM |
| **IJK** | Media3AudioSidecar | Native PCM (`IjkNativePcmTap`) |
| **VLC** | Media3AudioSidecar | Unavailable (`vlcFallbackAvailable() == false`) |

### Key design decisions

1. **Media3 bypasses the sidecar.** Media3 already decodes audio in its visible renderer;
   a second hidden ExoPlayer would double-open the Media3 HLS stack. Eligible HLS sources
   now go straight to renderer fallback (`startRendererFallback`), and the coordinator's
   decoder factory throws if ever invoked.

2. **IJK/VLC use the sidecar as `MediaAheadDecoder`.** The `HlsAheadCoordinator` treats
   the sidecar identically to the old `HlsAheadMediaDecoder` — same state/cue/contract
   wiring. The coordinator still fetches and parses master/media playlists for rendition
   selection; the sidecar receives the selected rendition URI and lets Media3 handle all
   m3u8/tag/segment parsing internally (no self-parsing).

3. **Shared HTTP stack.** `createSidecarDataSourceFactory(context, stack)` builds a
   `DefaultDataSource.Factory` from the same `OkHttpClient` (DNS/proxy/cookie/timeout),
   inherited headers, and user agent as the visible player. Headers/cookies/proxy/hosts
   are reused via `PlayerHttpStack`. DRM-protected sources are excluded by the coordinator's
   existing `hasLicenseOrDrm` eligibility check.

4. **Drift sync policy.** Every 1 s the sidecar compares its position to
   `visiblePos + leadTime`. If the sidecar falls **behind** the target by more than 500 ms
   (`DRIFT_THRESHOLD_US`), it seeks forward. Forward drift (sidecar ahead) is tolerated so
   that live-edge streams are not force-seeked into the future.

5. **Audio track selection.** Best-effort `DefaultTrackSelector.setPreferredAudioLanguage`
   using the visible player's observed audio language/label. If language is null/blank,
   default selection is used.

6. **PTS mapping.** `SidecarPcmCaptureProcessor` derives PTS from an externally-set base
   (sidecar player position) plus accumulated sample count. The base is set on initial
   configure, on seek (`resetPts`), and kept fresh by the drift loop (`syncPtsBase`).

## Files changed

### New files
- `tv/.../player/asr/Media3AudioSidecar.kt` — sidecar component + `SidecarPcmCaptureProcessor`
- `tv/.../player/asr/Media3AudioSidecarTest.kt` — pure source tests (sync policy, track
  preference, drift scenarios)

### Modified files
- `tv/.../player/asr/PlayerHttpStackFactory.kt` — added `createSidecarDataSourceFactory`
- `tv/.../player/IjkVideoPlayer.kt` — replaced `HlsAheadMediaDecoder` factory with
  `Media3AudioSidecar`; added `currentSidecarHttpStack` lifecycle
- `tv/.../player/VLCVideoPlayer.kt` — same as IJK
- `tv/.../player/Media3VideoPlayer.kt` — bypassed ahead decoder; eligible HLS uses renderer
  fallback; removed `HlsAheadMediaDecoder` import and factory body

### Retained (not deleted)
- `HlsAheadMediaDecoder.kt` and `HlsAheadMediaDecoderTest.kt` — existing committed classes;
  usage removed from the three players but file retained per surgical-change policy.

## Test status

**Tests were NOT run.** Per requirement 6, no Gradle/compile/lint/test execution.

The test file (`Media3AudioSidecarTest.kt`) covers:
- `shouldResync`: backward drift beyond threshold, within threshold, boundary, ahead
- Drift threshold constant (500 ms)
- Disabled/pause/seek drift scenarios
- Live-edge tolerance (no forward seek)
- Track preference fallback matrix (language available vs null/blank/und)

## Device test checklist

- [ ] **Media3 player, HLS eligible source:** ASR subtitles appear via renderer PCM (no
  sidecar). No double ExoPlayer.
- [ ] **IJK player, HLS eligible source:** sidecar starts, PCM flows to ASR pipeline,
  subtitles appear ahead of playback position.
- [ ] **IJK player, sidecar failure:** coordinator falls back to `IjkNativePcmTap`.
- [ ] **VLC player, HLS eligible source:** sidecar starts; no fallback when it fails.
- [ ] **Seek:** sidecar repositions within 1 drift cycle (1 s).
- [ ] **Pause/resume:** sidecar stops on pause, restarts on play (same eligible source).
- [ ] **Track switch:** coordinator restarts sidecar with new audio language preference.
- [ ] **User mute:** sidecar is already muted (volume 0); muting the visible player does
  not affect sidecar PCM capture.
- [ ] **Live edge:** sidecar does not seek beyond the live window.
- [ ] **Headers/proxy/cookie:** sidecar shares the same HTTP stack as the visible player.

## Known limitations

1. **PCM format.** The sidecar's `AudioProcessor` captures whatever format the ExoPlayer
   audio sink outputs (e.g., 48 kHz stereo 16-bit). The ASR pipeline handles resampling
   internally, matching the existing `RealTimeASRProcessor` behavior.

2. **Coordinator playlist parsing retained.** The coordinator still fetches/parses
   master+media playlists for rendition selection before creating the sidecar. This is
   existing committed behavior; the sidecar does not add its own parsing. A future pass
   could short-circuit the coordinator's playlist fetch when using the sidecar.

3. **DRM.** DRM-protected sources fall back via the coordinator's existing
   `hasLicenseOrDrm` eligibility check (sidecar is not started). The sidecar itself does
   not intercept DRM sessions.

4. **Media3 ahead path.** Media3 no longer benefits from ahead-of-playback ASR for
   eligible HLS. ASR runs at the current renderer position. This is the accepted
   trade-off for avoiding a double-open.
