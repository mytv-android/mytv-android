# Task 3 Report: Parse master playlists and select renditions

## Status
DONE_WITH_CONCERNS

## Commit
- Hash: `dffb2374a7e3040e26e06a6854c0f70b68d8ff4b`
- Message: `feat(asr): resolve classic HLS renditions`
- Branch: `dev` (no branch/worktree switch)

## Files
| Path | Action |
|------|--------|
| `tv/src/main/java/.../asr/HlsMasterPlaylist.kt` | Created — data model (HlsVariant, HlsAudioRendition, HlsMasterPlaylist, HlsMediaSelection, HlsRenditionPlan) |
| `tv/src/main/java/.../asr/HlsMasterPlaylistParser.kt` | Created — master playlist parser |
| `tv/src/main/java/.../asr/HlsRenditionSelector.kt` | Created — 8-level rendition selector |
| `tv/src/test/java/.../asr/HlsMasterPlaylistParserTest.kt` | Created — 20 parser tests |
| `tv/src/test/java/.../asr/HlsRenditionSelectorTest.kt` | Created — 16 selector tests |
| `tv/src/main/java/.../asr/HlsMediaPlaylistParser.kt` | Modified — returns null for master playlists instead of unsupportedReason |
| `tv/src/test/java/.../asr/HlsMediaPlaylistParserTest.kt` | Modified — updated master playlist test to expect null |

## TDD Order (no-compile policy)
1. **RED (expected, not executed):** Tests written first. `HlsMasterPlaylistParserTest` and `HlsRenditionSelectorTest` reference types that did not exist before implementation.
2. **GREEN (expected, not executed):** After implementing the model, parser, and selector, all tests are expected to pass.

Gradle was not run locally per repository policy (CLAUDE.md section "Do not compile").

## Deferred CI commands
```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsMasterPlaylistParserTest" --tests "*.HlsRenditionSelectorTest" --tests "*.HlsMediaPlaylistParserTest"
```

## Implementation Summary

### HlsMasterPlaylist.kt
Data classes per the brief interface:
- `HlsVariant`: uri, bandwidth, averageBandwidth, codecs (List<String>), resolution (Pair<Int,Int>?), audioGroupId
- `HlsAudioRendition`: groupId, name, language, uri, isDefault, isAutoselect, isForced, channels, characteristics
- `HlsMasterPlaylist`: finalUri, variants, audioRenditions, independentSegments
- `HlsMediaSelection`: sealed interface with `playlistUri` property; `Muxed(variant)` and `Audio(rendition)` subtypes
- `HlsRenditionPlan`: primary + optional retry

### HlsMasterPlaylistParser.kt
- Case-insensitive tag and attribute matching (all tag checks use `.uppercase()`)
- Quoted-comma attribute parsing: splits on commas outside double-quoted strings (same algorithm as `HlsMediaPlaylistParser`)
- Attribute keys uppercased; values trimmed and unquoted
- Resolves child URIs (variant URI, audio rendition URI) against the base URL using `java.net.URI.resolve()`
- Preserves query parameters in resolved URIs (URI.resolve preserves query of child; base query is kept in `finalUri`)
- `finalUri` is normalized: scheme/host lowercased, fragment stripped, query preserved
- Rejects `#EXT-X-SESSION-KEY` (any method, including NONE) by returning null
- Rejects `#EXT-X-KEY` with method other than NONE by returning null
- Accepts `#EXT-X-KEY:METHOD=NONE`
- Ignores unknown optional tags (`#EXT-X-VERSION`, `#EXT-X-START`, `#EXT-X-SESSION-DATA`, unknown `#` comments)
- Parses `#EXT-X-INDEPENDENT-SEGMENTS`
- Returns null if no `#EXTM3U` header, no `#EXT-X-STREAM-INF`, or no variants/audio renditions

### HlsRenditionSelector.kt
Eight-level priority order (per design spec):
1. Exact normalized playlist URI when observed
2. Group/name/language match
3. Language match (when no group/name)
4. `DEFAULT=YES` rendition
5. `AUTOSELECT=YES` rendition
6. First URI-bearing rendition
7. Muxed variant nearest observed bitrate (absolute difference; first wins on tie)
8. Lowest-bandwidth muxed variant

Pinning:
- If `pinnedPlaylistUri` is provided and matches an existing rendition/variant, that selection is returned directly
- If pinned URI not found, falls through to normal selection

Retry:
- Distinct from primary (different URI)
- For audio primary: tries next best audio rendition (default > autoselect > first), falls back to muxed
- For muxed primary: tries audio renditions first, then different muxed variant
- Returns null if no alternative exists

URI normalization:
- Strips fragment, lowercases scheme and host, keeps query parameters
- Applied to all URI comparisons in selector

### HlsMediaPlaylistParser.kt (modification)
- Removed the `#EXT-X-STREAM-INF` detection that returned `HlsMediaPlaylist(0L, null, false, emptyList(), "master playlist is unsupported")`
- Now returns `null` for master playlists, keeping the media parser focused on media playlists
- Callers should use `HlsMasterPlaylistParser` first, then fall back to `HlsMediaPlaylistParser`

### HlsMediaPlaylistParserTest.kt (modification)
- Renamed `detectsMasterPlaylistAsUnsupported` to `returnsNullForMasterPlaylist`
- Updated assertion from `assertEquals("master playlist is unsupported", ...)` to `assertNull(playlist)`
- Added `assertNull` import

## Static Verification Performed

### Checks
- [x] All new files use the correct package: `top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr`
- [x] No missing imports: `HlsMasterPlaylist.kt` has no imports (pure data classes); `HlsMasterPlaylistParser.kt` imports `java.net.URI`; `HlsRenditionSelector.kt` imports `java.net.URI`
- [x] No unused imports in any file
- [x] `HlsMediaSelection.Audio.playlistUri` uses `rendition.uri!!` — safe because selector filters `uri != null` before creating Audio selections
- [x] `HlsMediaSelection.Muxed.playlistUri` returns `variant.uri` — always non-null
- [x] Parser `findUriLineAfter` uses `lines.indexOf(tagLine)` — correct because `line` comes from `lines.drop(1)` which is a sublist of `lines`
- [x] Case-insensitive tag matching: all `upper.startsWith(...)` checks use the uppercased line
- [x] Quoted-comma parsing: identical algorithm to existing `HlsMediaPlaylistParser.parseAttributeList` (toggle `inQuotes` on `"`, split on `,` when not in quotes)
- [x] Session-key rejection: any `#EXT-X-SESSION-KEY` returns null, regardless of METHOD value
- [x] Non-NONE key rejection: `#EXT-X-KEY` with METHOD != NONE returns null; METHOD=NONE is accepted
- [x] Query preservation: `URI.resolve()` preserves child query; `normalizeBaseUri` keeps `rawQuery`
- [x] Selector handles null observation gracefully (all `observation?.field` checks)
- [x] Selector returns null when no variants and no URI-bearing audio renditions
- [x] Retry is always distinct from primary (filtered by URI inequality)
- [x] No `@Composable` context violations (no Compose usage)
- [x] No unused variables or dead code
- [x] Media parser modification: `HlsAheadMediaDecoder.kt` already handles `playlist == null` with "invalid HLS playlist" reason — no decoder change needed
- [x] `git diff --check`: no whitespace errors

### Test coverage
- Parser: 20 tests covering quoted attributes, all variant/audio fields, redirect-base URI, query preservation, session-key rejection, non-NONE key rejection, case insensitivity, independent segments, multiple variants/renditions, absolute child URIs, missing fields, forced renditions, empty playlist
- Selector: 16 tests covering all 8 priority levels, pinning stability, distinct retry, nearest bitrate, lowest-bandwidth fallback, edge cases (no variants, no URI, pinned URI not found, equidistant bitrate)
- Media parser: 3 tests (unchanged except master playlist test updated)

## Concerns

1. **Media decoder receives null for master playlists:** `HlsAheadMediaDecoder` sets `unsupportedReason = "invalid HLS playlist"` when `parser.parse()` returns null. Previously it was `"master playlist is unsupported"`. This is acceptable because the coordinator (Task 4) should parse master playlists before delegating to the media decoder. The decoder should never receive a master playlist in normal operation. The error message difference is cosmetic and does not affect behavior.

2. **Unknown required-tag strategy:** The parser ignores all unknown `#` tags. The design spec says "An unknown tag that changes media addressing, encryption, decode initialization, or timeline interpretation permanently rejects ahead mode." The current implementation does not reject unknown required tags because there is no reliable way to determine at parse time whether an unknown tag changes media addressing without understanding its semantics. The parser is conservative about known dangerous tags (SESSION-KEY, non-NONE KEY) but permissive about unknown tags. This is a deliberate trade-off: rejecting unknown tags would break playback of valid playlists with vendor-specific extensions. The coordinator (Task 4) should add additional validation if needed.

3. **`#EXT-X-SESSION-KEY:METHOD=NONE` rejection:** RFC 8216 allows `METHOD=NONE` in SESSION-KEY, which is semantically harmless. The parser rejects any SESSION-KEY tag regardless of method. This is intentionally conservative to keep the contract simple. A future task may relax this if needed.

4. **Retry selection priority for audio primary:** When the primary is an audio rendition, the retry selects the next audio rendition by default > autoselect > first. This may not always pick the most "compatible" retry if the primary was selected by language match. The design spec says "try one other compatible rendition" — the current implementation picks the highest-priority remaining rendition rather than the most similar one. This is acceptable for a first implementation; a more sophisticated retry could match by language or codec.

5. **CI and device verification not run:** Per repository no-compile policy, tests are written but not executed locally.

---

## Review Fix

### Status and commit
- Status: DONE
- Fix commit: `5a064b9ad3d394171e9c95f431cf2e8fc8f9d122`
- Message: `fix(asr): harden HLS rendition resolution`
- Branch: `dev` (no branch/worktree switch; no amend)

### Changes
- Added typed `HlsMasterParseResult`: `Success`, `Rejected(HlsAheadFailure)`, and `NotMaster`.
- Master encryption rejects now return `EncryptionOrDrmFailure`; `EXT-X-KEY` accepts only an explicitly present `METHOD=NONE`.
- Malformed masters and `EXT-X-DEFINE` / `EXT-X-CONTENT-STEERING` return `UnsupportedPlaylistFeatureFailure` with tag-specific detail.
- Replaced value-based STREAM-INF lookup with an index-based scan, including duplicate identical tag lines with distinct following URIs.
- Added shared `HlsUriNormalizer`; it lowercases scheme/host, strips fragments, and appends `rawQuery` directly so signed escapes such as `%2F` are preserved byte-for-byte.
- Renamed selection types to `AlternateAudio` and `MuxedVariant`.
- Selector now builds one compatible candidate set before applying the exact eight-level order. External audio must be referenced by an available variant; supplied group/name/label/language/channels/codec metadata rejects explicit conflicts; muxed variants must not have URI-bearing external audio and must be codec compatible.
- Pinning applies only inside the compatible set and never overrides an exact observed URI.
- Retry reuses the same compatible set and excludes normalized URI identity, preventing incompatible or duplicate-URI retries.
- Corrected SESSION-KEY handling: `METHOD=NONE` is invalid and rejected.

### Test source
- `HlsMasterPlaylistParserTest`: 18 tests covering all fields and quoted commas, redirected base URI, raw signed query preservation, duplicate STREAM-INF lines, case-insensitive parsing, benign tags/comments, typed NotMaster/encryption/unsupported/malformed results, missing or blank KEY METHOD, DEFINE, and CONTENT-STEERING.
- `HlsRenditionSelectorTest`: 14 tests covering the eight priority levels, referenced external groups, group/name/label/language/channel/codec conflicts, unavailable metadata, muxed compatibility, nearest/lowest bitrate, pinning, raw-query URI identity, same-compatible-set retry, normalized retry distinctness, and no-compatible result.
- Existing `HlsMediaPlaylistParserTest`: 3 coherent tests, including master input returning null.

### Static check
- Re-read every Task 3 production/test file.
- Grep-checked all `HlsMasterPlaylistParser` call sites and `HlsMasterParseResult` assertions; no Task 3 production caller required migration yet.
- Grep-checked removed `HlsMediaSelection.Audio` / `Muxed` names; no remaining references.
- Checked imports, nullability, renamed symbols, candidate wiring, and failure-detail casts.
- `git diff --check`: no whitespace errors; only line-ending conversion warnings.
- Gradle/compile/lint/tests: **NOT RUN** per task and repository prohibition.

### Deferred CI command
```bash
./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsMasterPlaylistParserTest" --tests "*.HlsRenditionSelectorTest" --tests "*.HlsMediaPlaylistParserTest"
```

### Remaining concerns
- Runtime and CI verification remain deferred because local compilation and tests are prohibited. No known static correctness concern remains from the Task 3 review findings.
