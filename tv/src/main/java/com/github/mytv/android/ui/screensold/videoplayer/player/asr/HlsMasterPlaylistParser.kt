package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.net.URI

class HlsMasterPlaylistParser {
    fun parse(baseUrl: String, text: String): HlsMasterParseResult {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull()?.equals("#EXTM3U", ignoreCase = true) != true) {
            val hasMasterTag = lines.any { line ->
                val tag = line.uppercase()
                tag.startsWith("#EXT-X-STREAM-INF") ||
                    tag.startsWith("#EXT-X-MEDIA:") ||
                    tag.startsWith("#EXT-X-SESSION-KEY:") ||
                    tag.startsWith("#EXT-X-DEFINE:") ||
                    tag.startsWith("#EXT-X-CONTENT-STEERING:")
            }
            return if (hasMasterTag) {
                malformed("Master playlist requires EXTM3U header")
            } else {
                HlsMasterParseResult.NotMaster
            }
        }

        val hasMasterTag = lines.any { line ->
            val tag = line.uppercase()
            tag.startsWith("#EXT-X-STREAM-INF") ||
                tag.startsWith("#EXT-X-MEDIA:") ||
                tag.startsWith("#EXT-X-SESSION-KEY:") ||
                tag.startsWith("#EXT-X-DEFINE:") ||
                tag.startsWith("#EXT-X-CONTENT-STEERING:")
        }
        if (!hasMasterTag) return HlsMasterParseResult.NotMaster
        val hasStreamInf = lines.any {
            it.uppercase().startsWith("#EXT-X-STREAM-INF")
        }

        val finalUri = HlsUriNormalizer.normalize(baseUrl)
        val variants = mutableListOf<HlsVariant>()
        val audioRenditions = mutableListOf<HlsAudioRendition>()
        var independentSegments = false
        var index = 1

        while (index < lines.size) {
            val line = lines[index]
            val upper = line.uppercase()
            when {
                upper.startsWith("#EXT-X-SESSION-KEY:") -> {
                    return encryptionRejected("EXT-X-SESSION-KEY is unsupported")
                }

                upper.startsWith("#EXT-X-KEY:") -> {
                    if (!hasStreamInf) return HlsMasterParseResult.NotMaster
                    val attributes = parseAttributeList(line.substringAfter(':'))
                        ?: return encryptionRejected("EXT-X-KEY requires METHOD=NONE")
                    val method = attributes["METHOD"]
                    if (!method.equals("NONE", ignoreCase = true)) {
                        return encryptionRejected("EXT-X-KEY requires METHOD=NONE")
                    }
                }

                upper.startsWith("#EXT-X-DEFINE:") -> {
                    return unsupported("EXT-X-DEFINE changes URI addressing")
                }

                upper.startsWith("#EXT-X-CONTENT-STEERING:") -> {
                    return unsupported("EXT-X-CONTENT-STEERING changes rendition addressing")
                }

                upper.startsWith("#EXT-X-STREAM-INF:") -> {
                    val attributes = parseAttributeList(line.substringAfter(':'))
                        ?: return malformed("EXT-X-STREAM-INF has a malformed attribute list")
                    val bandwidth = attributes["BANDWIDTH"]?.toLongOrNull()
                        ?: return malformed("EXT-X-STREAM-INF requires numeric BANDWIDTH")
                    val uriLine = lines.getOrNull(index + 1)
                    if (uriLine == null || uriLine.startsWith("#")) {
                        return malformed("EXT-X-STREAM-INF requires a following URI")
                    }
                    val resolution = attributes["RESOLUTION"]?.let(::parseResolution)
                    if (attributes.containsKey("RESOLUTION") && resolution == null) {
                        return malformed("EXT-X-STREAM-INF has malformed RESOLUTION")
                    }
                    variants += HlsVariant(
                        uri = resolveUrl(finalUri, uriLine),
                        bandwidth = bandwidth,
                        averageBandwidth = attributes["AVERAGE-BANDWIDTH"]?.toLongOrNull(),
                        codecs = attributes["CODECS"]
                            ?.split(',')
                            ?.map(String::trim)
                            ?.filter(String::isNotEmpty)
                            ?: emptyList(),
                        resolution = resolution,
                        audioGroupId = attributes["AUDIO"],
                    )
                    index++
                }

                upper.startsWith("#EXT-X-MEDIA:") -> {
                    val attributes = parseAttributeList(line.substringAfter(':'))
                        ?: return malformed("EXT-X-MEDIA has a malformed attribute list")
                    if (attributes["TYPE"].equals("AUDIO", ignoreCase = true)) {
                        val groupId = attributes["GROUP-ID"]
                            ?.takeIf(String::isNotBlank)
                            ?: return malformed("EXT-X-MEDIA AUDIO requires GROUP-ID")
                        val name = attributes["NAME"]
                            ?.takeIf(String::isNotBlank)
                            ?: return malformed("EXT-X-MEDIA AUDIO requires NAME")
                        val channels = attributes["CHANNELS"]
                            ?.substringBefore('/')
                            ?.toIntOrNull()
                        if (attributes.containsKey("CHANNELS") && channels == null) {
                            return malformed("EXT-X-MEDIA AUDIO has malformed CHANNELS")
                        }
                        audioRenditions += HlsAudioRendition(
                            groupId = groupId,
                            name = name,
                            language = attributes["LANGUAGE"],
                            uri = attributes["URI"]?.let { resolveUrl(finalUri, it) },
                            isDefault = attributes["DEFAULT"].equals("YES", ignoreCase = true),
                            isAutoselect = attributes["AUTOSELECT"].equals("YES", ignoreCase = true),
                            isForced = attributes["FORCED"].equals("YES", ignoreCase = true),
                            channels = channels,
                            characteristics = attributes["CHARACTERISTICS"]
                                ?.split(',')
                                ?.map(String::trim)
                                ?.filter(String::isNotEmpty)
                                ?: emptyList(),
                        )
                    }
                }

                upper == "#EXT-X-INDEPENDENT-SEGMENTS" -> independentSegments = true
                upper.startsWith("#EXT-X-VERSION:") ||
                    upper.startsWith("#EXT-X-START:") ||
                    upper.startsWith("#EXT-X-SESSION-DATA:") ||
                    upper.startsWith("#") -> Unit
                else -> return malformed("Unexpected URI without EXT-X-STREAM-INF: $line")
            }
            index++
        }

        if (variants.isEmpty()) {
            return malformed("Master playlist has no EXT-X-STREAM-INF variants")
        }
        return HlsMasterParseResult.Success(
            HlsMasterPlaylist(
                finalUri = finalUri,
                variants = variants,
                audioRenditions = audioRenditions,
                independentSegments = independentSegments,
            ),
        )
    }

    private fun parseAttributeList(raw: String): Map<String, String>? {
        val result = mutableMapOf<String, String>()
        var start = 0
        var inQuotes = false
        for (index in raw.indices) {
            when {
                raw[index] == '"' -> inQuotes = !inQuotes
                raw[index] == ',' && !inQuotes -> {
                    if (!putAttribute(raw.substring(start, index), result)) return null
                    start = index + 1
                }
            }
        }
        if (inQuotes || !putAttribute(raw.substring(start), result)) return null
        return result
    }

    private fun putAttribute(part: String, target: MutableMap<String, String>): Boolean {
        val equalsIndex = part.indexOf('=')
        if (equalsIndex <= 0) return false
        val key = part.substring(0, equalsIndex).trim()
        if (key.isEmpty()) return false
        val rawValue = part.substring(equalsIndex + 1).trim()
        val value = if (rawValue.startsWith('"')) {
            if (!rawValue.endsWith('"') || rawValue.length < 2) return false
            rawValue.substring(1, rawValue.length - 1)
        } else {
            rawValue
        }
        target[key.uppercase()] = value
        return true
    }

    private fun parseResolution(raw: String): Pair<Int, Int>? {
        val separator = raw.indexOf('x', ignoreCase = true)
        if (separator <= 0 || separator == raw.lastIndex) return null
        val width = raw.substring(0, separator).toIntOrNull() ?: return null
        val height = raw.substring(separator + 1).toIntOrNull() ?: return null
        return width to height
    }

    private fun resolveUrl(baseUrl: String, child: String): String = try {
        HlsUriNormalizer.normalize(URI(baseUrl).resolve(child).toString())
    } catch (_: Exception) {
        HlsUriNormalizer.normalize(child)
    }

    private fun encryptionRejected(detail: String) = HlsMasterParseResult.Rejected(
        EncryptionOrDrmFailure(detail),
    )

    private fun unsupported(detail: String) = HlsMasterParseResult.Rejected(
        UnsupportedPlaylistFeatureFailure(detail),
    )

    private fun malformed(detail: String) = HlsMasterParseResult.Rejected(
        UnsupportedPlaylistFeatureFailure(detail),
    )
}
