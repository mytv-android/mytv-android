package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import java.net.URI
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong

class HlsMediaPlaylistParser {
    fun parse(baseUrl: String, text: String): HlsMediaPlaylist? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != "#EXTM3U") return null
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            return HlsMediaPlaylist(0L, null, false, emptyList(), "master playlist is unsupported")
        }

        var mediaSequence = 0L
        var targetDurationUs: Long? = null
        var hasEndList = false
        var nextDurationUs: Long? = null
        var nextProgramDateTimeUs: Long? = null
        var currentInitSegment: HlsInitSegment? = null
        var nextByteRange: HlsByteRange? = null
        var currentEncryption: HlsEncryption? = null
        var startOffsetUs = 0L
        var lastByteRangeEnd: Long? = null
        val segments = mutableListOf<HlsMediaSegment>()
        var unsupportedReason: String? = null

        for (line in lines.drop(1)) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').toLongOrNull() ?: mediaSequence
                }
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    targetDurationUs = secondsToUs(line.substringAfter(':'))
                }
                line == "#EXT-X-ENDLIST" -> hasEndList = true
                line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> {
                    nextProgramDateTimeUs = parseProgramDateTimeUs(line.substringAfter(':'))
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    currentInitSegment = parseMap(baseUrl, line.substringAfter(':'))
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    nextByteRange = parseByteRange(line.substringAfter(':'), lastByteRangeEnd)
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = parseAttributeList(line.substringAfter(':'))["METHOD"]?.uppercase().orEmpty()
                    currentEncryption = if (method.isBlank() || method == "NONE") null else HlsEncryption(method)
                    if (currentEncryption != null) unsupportedReason = "encrypted HLS is unsupported: $method"
                }
                line.startsWith("#EXTINF:") -> {
                    nextDurationUs = secondsToUs(line.substringAfter(':').substringBefore(','))
                }
                !line.startsWith("#") -> {
                    val durationUs = nextDurationUs ?: 0L
                    val segment = HlsMediaSegment(
                        url = resolveUrl(baseUrl, line),
                        sequence = mediaSequence + segments.size,
                        durationUs = durationUs,
                        startOffsetUs = startOffsetUs,
                        programDateTimeUs = nextProgramDateTimeUs,
                        byteRange = nextByteRange,
                        initSegment = currentInitSegment,
                        encryption = currentEncryption,
                    )
                    segments += segment
                    startOffsetUs += durationUs
                    lastByteRangeEnd = segment.byteRange?.let { range ->
                        (range.offset ?: 0L) + range.length
                    }
                    nextDurationUs = null
                    nextProgramDateTimeUs = null
                    nextByteRange = null
                }
            }
        }

        return HlsMediaPlaylist(
            mediaSequence = mediaSequence,
            targetDurationUs = targetDurationUs,
            hasEndList = hasEndList,
            segments = segments,
            unsupportedReason = unsupportedReason,
        )
    }

    private fun secondsToUs(raw: String): Long = (raw.toDoubleOrNull() ?: 0.0).let {
        (it * 1_000_000.0).roundToLong()
    }

    private fun parseProgramDateTimeUs(raw: String): Long? = try {
        OffsetDateTime.parse(raw).toInstant().toEpochMilli() * 1000L
    } catch (_: DateTimeParseException) {
        null
    }

    private fun parseByteRange(raw: String, previousEnd: Long?): HlsByteRange? {
        val length = raw.substringBefore('@').toLongOrNull() ?: return null
        val explicitOffset = raw.substringAfter('@', missingDelimiterValue = "").toLongOrNull()
        return HlsByteRange(length, explicitOffset ?: previousEnd)
    }

    private fun parseMap(baseUrl: String, raw: String): HlsInitSegment? {
        val attrs = parseAttributeList(raw)
        val uri = attrs["URI"] ?: return null
        val byteRange = attrs["BYTERANGE"]?.let { parseByteRange(it, null) }
        return HlsInitSegment(resolveUrl(baseUrl, uri), byteRange)
    }

    private fun parseAttributeList(raw: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var start = 0
        var inQuotes = false
        for (i in raw.indices) {
            if (raw[i] == '"') inQuotes = !inQuotes
            if (raw[i] == ',' && !inQuotes) {
                putAttribute(raw.substring(start, i), result)
                start = i + 1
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

    private fun resolveUrl(baseUrl: String, child: String): String = try {
        URI(baseUrl).resolve(child).toString()
    } catch (_: Exception) {
        child
    }
}
