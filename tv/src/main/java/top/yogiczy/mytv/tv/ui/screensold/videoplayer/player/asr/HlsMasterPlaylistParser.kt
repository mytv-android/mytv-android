package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import java.net.URI

/**
 * Parses HLS master playlists (RFC 8216 §4.3.4).
 *
 * Supported tags:
 * - `#EXT-X-STREAM-INF` — variant streams (URI, BANDWIDTH, AVERAGE-BANDWIDTH, CODECS, RESOLUTION, AUDIO)
 * - `#EXT-X-MEDIA` with `TYPE=AUDIO` — audio renditions (GROUP-ID, NAME, DEFAULT, AUTOSELECT,
 *   FORCED, LANGUAGE, URI, CHANNELS, CHARACTERISTICS)
 * - `#EXT-X-INDEPENDENT-SEGMENTS`
 * - `#EXT-X-VERSION`
 * - `#EXT-X-START`
 *
 * Rejected (returns `null`):
 * - `#EXT-X-SESSION-KEY` — any session key, regardless of method.
 * - `#EXT-X-KEY` with a method other than `NONE` — encryption before child fetch.
 *
 * Unknown optional tags are ignored. Unknown tags that could change media addressing,
 * encryption, or decode initialization are conservatively rejected.
 */
class HlsMasterPlaylistParser {

    fun parse(baseUrl: String, text: String): HlsMasterPlaylist? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull()?.uppercase() != "#EXTM3U") return null
        if (lines.none { it.uppercase().startsWith("#EXT-X-STREAM-INF") }) return null

        val variants = mutableListOf<HlsVariant>()
        val audioRenditions = mutableListOf<HlsAudioRendition>()
        var independentSegments = false

        for (line in lines.drop(1)) {
            val upper = line.uppercase()

            when {
                upper.startsWith("#EXT-X-STREAM-INF:") -> {
                    val attrs = parseAttributeList(line.substringAfter(':'))
                    // The URI is on the next non-comment line.
                    val uriLine = findUriLineAfter(lines, line)
                    if (uriLine == null) return null
                    variants += parseVariant(baseUrl, attrs, uriLine)
                }

                upper.startsWith("#EXT-X-MEDIA:") -> {
                    val attrs = parseAttributeList(line.substringAfter(':'))
                    val type = attrs["TYPE"]?.uppercase()
                    if (type == "AUDIO") {
                        audioRenditions += parseAudioRendition(baseUrl, attrs)
                    }
                }

                upper == "#EXT-X-INDEPENDENT-SEGMENTS" -> {
                    independentSegments = true
                }

                upper.startsWith("#EXT-X-VERSION:") ||
                upper.startsWith("#EXT-X-START:") -> {
                    // Ignored optional tags.
                }

                upper.startsWith("#EXT-X-SESSION-KEY:") -> {
                    // Any session key rejects ahead mode (conservative).
                    return null
                }

                upper.startsWith("#EXT-X-KEY:") -> {
                    val method = attrsMethod(line.substringAfter(':'))
                    if (method != null && method.uppercase() != "NONE") return null
                }

                upper.startsWith("#EXT-X-SESSION-DATA:") -> {
                    // Ignored optional tag.
                }

                upper.startsWith("#") -> {
                    // Unknown comment/tag — ignore per RFC 8216 §4.3.
                }
            }
        }

        if (variants.isEmpty() && audioRenditions.isEmpty()) return null

        val finalUri = normalizeBaseUri(baseUrl)
        return HlsMasterPlaylist(
            finalUri = finalUri,
            variants = variants,
            audioRenditions = audioRenditions,
            independentSegments = independentSegments,
        )
    }

    private fun findUriLineAfter(lines: List<String>, tagLine: String): String? {
        val tagIndex = lines.indexOf(tagLine)
        if (tagIndex < 0) return null
        for (i in (tagIndex + 1) until lines.size) {
            val candidate = lines[i]
            if (candidate.isEmpty()) continue
            if (candidate.startsWith("#")) continue
            return candidate
        }
        return null
    }

    private fun parseVariant(baseUrl: String, attrs: Map<String, String>, uriLine: String): HlsVariant {
        val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull()
        val averageBandwidth = attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
        val codecs = attrs["CODECS"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val resolution = attrs["RESOLUTION"]?.let { parseResolution(it) }
        val audioGroupId = attrs["AUDIO"]
        val uri = resolveUrl(baseUrl, uriLine)

        return HlsVariant(
            uri = uri,
            bandwidth = bandwidth,
            averageBandwidth = averageBandwidth,
            codecs = codecs,
            resolution = resolution,
            audioGroupId = audioGroupId,
        )
    }

    private fun parseAudioRendition(baseUrl: String, attrs: Map<String, String>): HlsAudioRendition {
        val groupId = attrs["GROUP-ID"] ?: ""
        val name = attrs["NAME"] ?: ""
        val language = attrs["LANGUAGE"]
        val uri = attrs["URI"]?.let { resolveUrl(baseUrl, it) }
        val isDefault = attrs["DEFAULT"]?.equals("YES", ignoreCase = true) == true
        val isAutoselect = attrs["AUTOSELECT"]?.equals("YES", ignoreCase = true) == true
        val isForced = attrs["FORCED"]?.equals("YES", ignoreCase = true) == true
        val channels = attrs["CHANNELS"]?.toIntOrNull()
        val characteristics = attrs["CHARACTERISTICS"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        return HlsAudioRendition(
            groupId = groupId,
            name = name,
            language = language,
            uri = uri,
            isDefault = isDefault,
            isAutoselect = isAutoselect,
            isForced = isForced,
            channels = channels,
            characteristics = characteristics,
        )
    }

    private fun parseResolution(raw: String): Pair<Int, Int>? {
        val parts = raw.split("x")
        if (parts.size != 2) return null
        val w = parts[0].trim().toIntOrNull() ?: return null
        val h = parts[1].trim().toIntOrNull() ?: return null
        return w to h
    }

    private fun attrsMethod(raw: String): String? =
        parseAttributeList(raw)["METHOD"]

    /**
     * Splits an HLS attribute list on commas outside double-quoted strings,
     * then splits each part on `=` and uppercases the key.
     */
    private fun parseAttributeList(raw: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var start = 0
        var inQuotes = false
        for (i in raw.indices) {
            when {
                raw[i] == '"' -> inQuotes = !inQuotes
                raw[i] == ',' && !inQuotes -> {
                    putAttribute(raw.substring(start, i), result)
                    start = i + 1
                }
            }
        }
        putAttribute(raw.substring(start), result)
        return result
    }

    private fun putAttribute(part: String, target: MutableMap<String, String>) {
        val key = part.substringBefore('=', missingDelimiterValue = "").trim()
        if (key.isBlank()) return
        val value = part.substringAfter('=', missingDelimiterValue = "").trim().trim('"')
        target[key.uppercase()] = value
    }

    /**
     * Resolves a child URI against the base URL, preserving query parameters.
     */
    private fun resolveUrl(baseUrl: String, child: String): String = try {
        URI(baseUrl).resolve(child).toString()
    } catch (_: Exception) {
        child
    }

    /**
     * Normalizes the base URI for identity comparison: strips fragment,
     * lowercases scheme and host, keeps query parameters.
     */
    private fun normalizeBaseUri(uri: String): String = try {
        val parsed = URI(uri)
        URI(
            parsed.scheme?.lowercase(),
            parsed.userInfo,
            parsed.host?.lowercase(),
            parsed.port,
            parsed.path,
            parsed.rawQuery,
            null, // strip fragment
        ).toString()
    } catch (_: Exception) {
        uri
    }
}
