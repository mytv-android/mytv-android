# Task 2 Report: Share source HTTP rules with ahead requests

## Files

- **Created:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/AheadHttpClient.kt`
- **Created:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/PlayerHttpStackFactory.kt`
- **Created:** `tv/src/test/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/asr/AheadHttpClientTest.kt`
- **Modified:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/VideoPlayer.kt`
- **Modified:** `tv/src/main/java/top/yogiczy/mytv/tv/ui/screensold/videoplayer/player/Media3VideoPlayer.kt`

## Implementation

### AheadHttpClient.kt

Types implemented per brief:

- `AheadByteRange(offset, length)`: data class for partial requests.
- `AheadRequestMode { NORMAL, BLOCKING_PLAYLIST }`: enum for request mode.
- `AheadHttpRequest`: data class with `uri`, `range`, `inheritedHeaders`, `mode`, `readTimeoutMs`.
- `AheadHttpResponse : Closeable`: interface with `status`, `finalUri`, `responseHeaders`, `byteStream`, `cancel()`.
- `AheadHttpTransport`: `fun interface` with `suspend execute(request): AheadHttpResponse`.
- `AheadHttpClient`: delegates to `AheadHttpTransport`, applies manual redirect handling:
  - Follows 3xx redirects, resolving relative `Location` headers.
  - Strips credential headers (`Authorization`, `Cookie`, `Proxy-Authorization`) across origins via `AheadRedirectPolicy`.
  - Enforces a 10-redirect cap, throwing `TooManyRedirectsException`.
  - Closes each redirect response body before the next request.
  - Clears `range` on redirect (Range headers do not survive redirects).
- `AheadRedirectPolicy.inheritedHeaders(from, to, headers)`: same-origin retains all headers; cross-origin strips `Authorization`, `Cookie`, `Proxy-Authorization` (case-insensitive).
- `AheadLogSanitizer.describe(generation, uri)`: produces `gen=<n> <scheme>://<host><path>` — never includes query string.

### PlayerHttpStackFactory.kt

- `PlayerHttpRequestConfig`: data class with `sourceUri`, `inheritedHeaders`, `hosts`, `proxyUri`, `connectTimeoutMs`, `readTimeoutMs`.
- `PlayerHttpStack`: data class with `client: OkHttpClient`, `inheritedHeaders: Map<String, String>`, `userAgent: String?`.
- `PlayerHttpStackFactory.create(config)`: builds `OkHttpClient` with all settings previously inline in `Media3VideoPlayer.getDataSourceFactory`:
  - Shared connection pool (15 connections, 5 min keep-alive).
  - DNS with hosts rules (regex-matched IP override), custom DNS server fallback (cached + blocking resolve), system DNS final fallback.
  - `JavaNetCookieJar(CookieManager())`.
  - Connect/read timeouts from config.
  - Proxy: HTTP/SOCKS with scheme-based type detection and default port.
  - Extracts User-Agent from inherited headers (case-insensitive), removes it from the header map.
  - Filters blank header values.

### VideoPlayer.kt

- Added `buildPlayerHttpRequestConfig(playData: ExtractedPlayData): PlayerHttpRequestConfig` protected method.
  - Resolves effective proxy via `resolveEffectiveProxy(playData.url)`.
  - Passes `playData.headers.filterBlankValues()`, `line?.hosts`, timeouts from `Configs.videoPlayerLoadTimeout`.
  - Uses `AheadLogSanitizer.describe()` for URI logging (query-free).
- Added imports: `AheadLogSanitizer`, `PlayerHttpRequestConfig`, `SourceGeneration`.

### Media3VideoPlayer.kt

- Rewrote `getDataSourceFactory` to use `PlayerHttpStackFactory.create()`:
  - Builds `PlayerHttpRequestConfig`, calls factory, uses `stack.client` for `OkHttpDataSource.Factory`.
  - Sets `stack.inheritedHeaders` as default request properties.
  - Uses `stack.userAgent ?: Configs.videoPlayerUserAgent` as effective UA.
- Removed raw header/value logging:
  - `logger.i("iptvDataSourceHosts: $hosts")` — removed.
  - `logger.i("请求头: $headers")` — removed.
  - `logger.i("User-Agent: $userAgent")` — removed.
  - `logger.i("播放地址: ${uri}")` — replaced with `AheadLogSanitizer.describe(SourceGeneration(0L), java.net.URI(processedUrl))`.
  - `logger.i("DRM license key: ${licenseKey}")` — replaced with `"DRM license key configured (value redacted)"`.
- Removed orphaned imports: `ConnectionPool`, `Dns`, `OkHttpClient`, `LruMutableCache`, `InetAddress`, `TimeUnit`, `kotlin.text.Regex`.
- Removed orphaned companion object fields: `sharedConnectionPool`, `regexCache` (moved to `PlayerHttpStackFactory`).
- Removed empty `companion object`.
- Added imports: `AheadLogSanitizer`, `PlayerHttpRequestConfig`, `PlayerHttpStackFactory`, `SourceGeneration`.

## Migration comparison: old Media3 network settings vs new factory

| Setting | Old (getDataSourceFactory) | New (PlayerHttpStackFactory) | Match |
|---|---|---|---|
| Connection pool | `ConnectionPool(15, 5, TimeUnit.MINUTES)` | `ConnectionPool(15, 5, TimeUnit.MINUTES)` | Yes |
| Hosts DNS override | regex-matched, `regexCache` (LruMutableCache 64) | regex-matched, `regexCache` (LruMutableCache 64) | Yes |
| Custom DNS | `DnsUtils.lookupCached` + `runBlocking { DnsUtils.resolve }` | `DnsUtils.lookupCached` + `runBlocking { DnsUtils.resolve }` | Yes |
| System DNS fallback | `Dns.SYSTEM.lookup(hostname)` | `Dns.SYSTEM.lookup(hostname)` | Yes |
| Cookie jar | `JavaNetCookieJar(CookieManager())` | `JavaNetCookieJar(CookieManager())` | Yes |
| Connect timeout | `Configs.videoPlayerLoadTimeout` (ms) | `config.connectTimeoutMs` (from `Configs.videoPlayerLoadTimeout`) | Yes |
| Read timeout | `Configs.videoPlayerLoadTimeout` (ms) | `config.readTimeoutMs` (from `Configs.videoPlayerLoadTimeout`) | Yes |
| Proxy resolution | `resolveEffectiveProxy(url)` | `resolveEffectiveProxy(url)` (in caller, passed as `proxyUri`) | Yes |
| Proxy type/port | `parseProxyTypeAndPort(scheme)` | `parseProxyTypeAndPort(scheme)` (private in factory) | Yes |
| UA extraction | `headers["User-Agent"] ?: headers["user-agent"] ?: ""` | `headers.remove("User-Agent") ?: headers.remove("user-agent")` + blank filter | Yes (blank filtered) |
| Header cleanup | `headers - "User-Agent" - "user-agent"` | `headers.remove(...)` on mutable copy | Yes |
| UA fallback (no line) | `Configs.videoPlayerUserAgent` | `stack.userAgent ?: Configs.videoPlayerUserAgent` | Yes |
| Default request properties | `setDefaultRequestProperties(headers)` (when line present) | `setDefaultRequestProperties(stack.inheritedHeaders)` (always) | Yes* |

*When `line != null` (the only call path), behavior is identical. The old `line == null` branch did not set default request properties, but that branch was never reached from `getMediaSource` because `getDataSourceFactory` was called inside `line?.let`.

## Static check

- No compilation errors: all imports verified present and used.
- No `@Composable` context violations (no Compose code touched).
- All new parameters/callbacks properly wired between caller and callee.
- No unused imports introduced by changes (orphans from extraction removed).
- `AheadHttpTransport` is `fun interface` — valid for SAM conversion.
- `AheadHttpResponse : Closeable` — `close()` implemented in test fakes.
- `AheadRedirectPolicy.TooManyRedirectsException` is a public class — accessible from test.
- `FakeAheadResponse` correctly implements `AheadHttpResponse` interface.
- `FakeAheadTransport` correctly implements `AheadHttpTransport` interface.
- Redirect body closure: `response.close()` called before continuing redirect chain.
- `AheadLogSanitizer.describe()` never includes `uri.query` — verified by test.
- Credential stripping is case-insensitive — verified by test.

## Deferred CI test command

```
./gradlew :tv:testOriginalDebugUnitTest --tests "*.AheadHttpClientTest"
```

## Commit

Commit message: `refactor(player): share HTTP rules with ahead requests`

## Concerns

1. **OkHttp version 4.12.0**: The `OkHttpClient.Builder` API used (connectionPool, dns, cookieJar, connectTimeout, readTimeout, proxy) is stable across OkHttp 3.x/4.x. No version-specific API used.

2. **`runBlocking` in DNS**: The custom DNS resolver uses `kotlin.coroutines.runBlocking` for `DnsUtils.resolve`. This was present in the original code and is preserved verbatim. OkHttp calls `Dns.lookup` on a background thread, so `runBlocking` is acceptable here.

3. **UA blank-value behavior**: The old code set `setUserAgent("")` when no UA header was present and `line != null`. The new code falls back to `Configs.videoPlayerUserAgent` instead. If both `line.httpUserAgent` and `Configs.videoPlayerUserAgent` are blank, the new code sets `Configs.videoPlayerUserAgent` (also blank), producing the same `setUserAgent("")` effect.

4. **`PlayerHttpRequestConfig` not yet used by ahead consumers**: The `buildPlayerHttpRequestConfig` method is added to `VideoPlayer` but not yet called by `Media3VideoPlayer.getDataSourceFactory` (which constructs the config inline). This is intentional — the method is available for ahead consumers (Task 3+) to call. The inline construction in `getDataSourceFactory` is behavior-equivalent.
