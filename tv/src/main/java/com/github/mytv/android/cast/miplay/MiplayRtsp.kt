package com.github.mytv.android.cast.miplay

import com.github.mytv.android.cast.WfdCaps
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * MiPlay 反向 WFD 的 RTSP 报文编解码与接收端状态机。
 *
 * 手机在 OPEN 的 `wfd://ip:port` 里给出自己的 WFD 端点；本端向它拨 3 条 TCP
 * （RTSP / 辅助 / 媒体），在第一条上按下面的阶梯推进：
 * 手机 OPTIONS(M1) → 本端 200 + 本端 OPTIONS(M4) → 手机 GET_PARAMETER(M5)
 * → 本端能力(M6) → 手机 SET_PARAMETER 选定(M7a) → 本端 200
 * → 手机 SET_PARAMETER wfd_trigger_method=SETUP(M7b) → 本端 200 + SETUP
 * → 手机 200(SETUP) → 本端 PLAY → 手机 200(PLAY) → 手机 TIME_OFFSET → 本端 200。
 *
 * 与 miplay-bridge 的差异：能力表带上项目已有的 H.264 视频格式（原实现仅 AAC），
 * 以便手机按镜像发送视频；选定参数校验接受视频或音频任一侧。
 */
internal class MiplayRtspSession(private val sourceAddress: String) {

    enum class Phase {
        AWAITING_SOURCE_OPTIONS,
        AWAITING_OPTIONS_ACK,
        AWAITING_CAPABILITY_QUERY,
        AWAITING_SELECTED_PARAMS,
        AWAITING_SETUP_TRIGGER,
        AWAITING_SETUP_ACK,
        AWAITING_PLAY_ACK,
        AWAITING_TIME_OFFSET,
        READY,
        STOPPED,
    }

    data class Transition(
        val accepted: Boolean,
        val writes: List<ByteArray>,
        val reason: String,
        val ready: Boolean,
    )

    var phase: Phase = Phase.AWAITING_SOURCE_OPTIONS
        private set

    var sessionId: String = ""
        private set

    var timeOffsetUs: Long = -1
        private set

    private var timeOffsetSeen = false

    private val capabilities: ByteArray = (
        "wfd_audio_codecs_v2: 15 3 3\r\n" +
            "wfd_video_formats: ${WfdCaps.VIDEO_FORMATS}\r\n" +
            "wfd_audio_codecs: ${WfdCaps.AUDIO_CODECS}\r\n" +
            "wfd_client_rtp_ports: RTP/AVP/TCP;interleaved mode=play\r\n" +
            "miplay_support_image: none\r\n" +
            "wfd_standby_resume_capability: supported\r\n" +
            "wfd_content_SP_protection: 4 1 256 3 1 1 0 0\r\n" +
            "wfd_support_secure_win:enable\r\n" +
            "device_info: -1 -1 -1 -1 -1 -1 -1\r\n"
        ).toByteArray(StandardCharsets.US_ASCII)

    /** SET_PARAMETER 里的 wfd_presentation_URL；给定时 SETUP/PLAY 用它替代固定 URL */
    private var presentationUrl: String? = null

    fun process(message: RtspMessage): Transition = when (phase) {
        Phase.AWAITING_SOURCE_OPTIONS -> sourceOptions(message)
        Phase.AWAITING_OPTIONS_ACK -> optionsAck(message)
        Phase.AWAITING_CAPABILITY_QUERY -> capabilityQuery(message)
        Phase.AWAITING_SELECTED_PARAMS -> selectedParameters(message)
        Phase.AWAITING_SETUP_TRIGGER -> setupTrigger(message)
        Phase.AWAITING_SETUP_ACK -> setupAck(message)
        Phase.AWAITING_PLAY_ACK -> playAck(message)
        Phase.AWAITING_TIME_OFFSET -> timeOffset(message)
        Phase.READY -> readyRequest(message)
        Phase.STOPPED -> Transition(false, emptyList(), "RTSP session is stopped", false)
    }

    private fun sourceOptions(message: RtspMessage): Transition {
        requireRequest(message, "OPTIONS", 1)?.let { return it }
        val response = response(1, null)
        val receiverOptions = RtspMessage("OPTIONS * RTSP/1.0").apply {
            addHeader("CSeq", "1")
            addHeader("Require", "org.wfa.wfd1.0")
            addHeader("lib_version", "audio-speaker-mico-cloud ${MiplayProtocol.CONTROL_SOURCE_VERSION}")
        }
        phase = Phase.AWAITING_OPTIONS_ACK
        return ok(listOf(response, receiverOptions), "bidirectional OPTIONS started", false)
    }

    private fun optionsAck(message: RtspMessage): Transition {
        requireResponse(message, 1)?.let { return it }
        phase = Phase.AWAITING_CAPABILITY_QUERY
        return ok(emptyList(), "receiver OPTIONS acknowledged", false)
    }

    private fun capabilityQuery(message: RtspMessage): Transition {
        requireRequest(message, "GET_PARAMETER", 2)?.let { return it }
        phase = Phase.AWAITING_SELECTED_PARAMS
        return ok(listOf(response(2, capabilities)), "receiver capabilities returned", false)
    }

    private fun selectedParameters(message: RtspMessage): Transition {
        requireRequest(message, "SET_PARAMETER", 3)?.let { return it }
        val body = String(message.body, StandardCharsets.UTF_8)
        val offsetInBody = absorbSetParameter(body)
        // 真机可能只回传 transport、复用先前协商的编码；只有明确选到非 none 才校验编码
        val mentionsCodec = body.contains("wfd_video_formats", ignoreCase = true) ||
            body.contains("wfd_audio_codecs", ignoreCase = true)
        val codecSelected = hasSelectedCodec(body, "wfd_video_formats") ||
            hasSelectedCodec(body, "wfd_audio_codecs")
        if (!body.contains("RTP/AVP/TCP", ignoreCase = true) || (mentionsCodec && !codecSelected)) {
            return Transition(false, emptyList(), "source did not select a supported TCP profile", false)
        }
        if (hasSetupTrigger(body)) {
            phase = Phase.AWAITING_SETUP_ACK
            return ok(
                listOf(response(3, null), setupRequest()),
                "selected parameters accepted; SETUP triggered",
                false,
            )
        }
        if (offsetInBody) {
            phase = Phase.READY
            return ok(listOf(response(3, null)), "selected parameters accepted; clock set", true)
        }
        phase = Phase.AWAITING_SETUP_TRIGGER
        return ok(listOf(response(3, null)), "selected parameters accepted", false)
    }

    /** SET_PARAMETER 可携带 presentation URL 与 wfd_timeoffset；返回是否见到 timeoffset */
    private fun absorbSetParameter(body: String): Boolean {
        val lines = body.split("\r\n", "\n")
        fun valueOf(name: String): String? = lines.firstOrNull { line ->
            line.substringBefore(':').trim().equals(name, ignoreCase = true)
        }?.substringAfter(':')?.trim()
        valueOf("wfd_presentation_URL")?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
            ?.let { presentationUrl = it }
        val offset = valueOf("wfd_timeoffset")?.toLongOrNull()
        if (offset != null) {
            timeOffsetUs = offset
            timeOffsetSeen = true
        }
        return offset != null
    }

    private fun hasSetupTrigger(body: String): Boolean =
        body.contains("wfd_trigger_method: SETUP")

    private fun hasSelectedCodec(body: String, key: String): Boolean {
        for (line in body.split("\r\n", "\n")) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            if (!line.substring(0, idx).trim().equals(key, ignoreCase = true)) continue
            val value = line.substring(idx + 1).trim()
            if (value.isNotEmpty() && !value.equals("none", ignoreCase = true)) return true
        }
        return false
    }

    private fun setupTrigger(message: RtspMessage): Transition {
        requireRequest(message, "SET_PARAMETER", 4)?.let { return it }
        val body = String(message.body, StandardCharsets.UTF_8)
        val offsetInBody = absorbSetParameter(body)
        if (!hasSetupTrigger(body)) {
            // 只带 wfd_timeoffset 的现代发送端：视为时钟同步并直接进入 READY
            if (offsetInBody) {
                phase = Phase.READY
                return ok(listOf(response(4, null)), "TIME_OFFSET folded into SET_PARAMETER", true)
            }
            return Transition(false, emptyList(), "SET_PARAMETER did not contain the SETUP trigger", false)
        }
        phase = Phase.AWAITING_SETUP_ACK
        return ok(listOf(response(4, null), setupRequest()), "SETUP requested", false)
    }

    private fun setupRequest(): RtspMessage =
        RtspMessage("SETUP ${streamTarget()} RTSP/1.0").apply {
            addHeader("CSeq", "2")
            addHeader("Transport", "RTP/AVP/TCP;interleaved=0-1")
        }

    private fun setupAck(message: RtspMessage): Transition {
        requireResponse(message, 2)?.let { return it }
        val sessionHeader = message.header("Session")
            ?: return Transition(false, emptyList(), "SETUP response omitted Session", false)
        val id = sessionHeader.substringBefore(';').trim()
        if (id.isEmpty() || id.any { it !in '0'..'9' }) {
            return Transition(false, emptyList(), "SETUP Session is not decimal", false)
        }
        sessionId = id
        val play = RtspMessage("PLAY ${streamTarget()} RTSP/1.0").apply {
            addHeader("CSeq", "3")
            addHeader("Session", id)
        }
        phase = Phase.AWAITING_PLAY_ACK
        return ok(listOf(play), "PLAY requested", false)
    }

    private fun playAck(message: RtspMessage): Transition {
        requireResponse(message, 3)?.let { return it }
        // 若 SET_PARAMETER 已携带 wfd_timeoffset，就不再等单独的 TIME_OFFSET
        if (timeOffsetSeen) {
            phase = Phase.READY
            return ok(emptyList(), "PLAY acknowledged; clock already synchronized", true)
        }
        phase = Phase.AWAITING_TIME_OFFSET
        return ok(emptyList(), "PLAY acknowledged", false)
    }

    private fun timeOffset(message: RtspMessage): Transition {
        // 部分 HyperOS 版本把时钟同步折进 SET_PARAMETER 的 wfd_timeoffset，而不是
        // 单独的 TIME_OFFSET 请求；两条路径都要接受，否则握手会卡到超时。
        if (message.startLine.startsWith("SET_PARAMETER ")) {
            val cseq = message.header("CSeq")?.trim()?.toIntOrNull()
                ?: return Transition(false, emptyList(), "RTSP message omitted numeric CSeq", false)
            if (!absorbSetParameter(String(message.body, StandardCharsets.UTF_8))) {
                return Transition(false, emptyList(), "SET_PARAMETER did not carry wfd_timeoffset", false)
            }
            phase = Phase.READY
            return ok(listOf(response(cseq, null)), "WFD session ready (clock folded)", true)
        }
        requireRequest(message, "TIME_OFFSET", 5)?.let { return it }
        val value = message.header("TimeOffset")
            ?: return Transition(false, emptyList(), "TIME_OFFSET omitted a numeric TimeOffset", false)
        val offset = value.trim().toLongOrNull()
            ?: return Transition(false, emptyList(), "TIME_OFFSET omitted a numeric TimeOffset", false)
        timeOffsetUs = offset
        timeOffsetSeen = true
        phase = Phase.READY
        return ok(listOf(response(5, null)), "WFD session ready", true)
    }

    private fun readyRequest(message: RtspMessage): Transition {
        val method = message.startLine.substringBefore(' ').uppercase()
        val cseq = message.header("CSeq")?.trim()?.toIntOrNull()
            ?: return Transition(false, emptyList(), "RTSP message omitted numeric CSeq", false)
        if (method == "SET_PARAMETER") absorbSetParameter(String(message.body, StandardCharsets.UTF_8))
        return when (method) {
            "OPTIONS", "GET_PARAMETER" ->
                ok(listOf(response(cseq, null)), "$method keepalive acknowledged", true)
            "SET_PARAMETER" -> {
                if (hasSetupTrigger(String(message.body, StandardCharsets.UTF_8))) {
                    phase = Phase.AWAITING_SETUP_ACK
                    ok(listOf(response(cseq, null), setupRequest()), "SETUP requested from ready state", false)
                } else {
                    ok(listOf(response(cseq, null)), "SET_PARAMETER acknowledged", true)
                }
            }
            "VIDEO_LATENCY" -> ok(emptyList(), "VIDEO_LATENCY observed", true)
            else -> {
                // 宽松处理：真机可能追加新方法，回 200 不让会话中断
                ok(listOf(response(cseq, null)), "unknown ready-state method $method acknowledged", true)
            }
        }
    }

    private fun streamTarget(): String =
        presentationUrl ?: "rtsp://$sourceAddress/wfd1.0/streamid=0"

    private fun response(cseq: Int, body: ByteArray?): RtspMessage {
        val message = RtspMessage("RTSP/1.0 200 OK", body ?: ByteArray(0))
        message.addHeader("CSeq", cseq.toString())
        if (body != null && body.isNotEmpty()) message.addHeader("Content-Type", "text/parameters")
        if (sessionId.isNotEmpty() && cseq != 1 && cseq != 2) message.addHeader("Session", sessionId)
        return message
    }

    private fun ok(messages: List<RtspMessage>, reason: String, ready: Boolean): Transition {
        val writes = messages.map { RtspCodec.encode(it) }
        return Transition(true, writes, reason, ready)
    }

    private fun requireRequest(message: RtspMessage, method: String, cseq: Int): Transition? {
        if (!message.startLine.startsWith("$method ")) {
            return Transition(false, emptyList(), "expected $method, got ${message.startLine.take(80)}", false)
        }
        return requireCSeq(message, cseq)
    }

    private fun requireResponse(message: RtspMessage, cseq: Int): Transition? {
        if (message.startLine != "RTSP/1.0 200 OK") {
            return Transition(false, emptyList(), "expected RTSP 200 OK, got ${message.startLine.take(80)}", false)
        }
        return requireCSeq(message, cseq)
    }

    private fun requireCSeq(message: RtspMessage, cseq: Int): Transition? {
        val parsed = message.header("CSeq")?.trim()?.toIntOrNull()
            ?: return Transition(false, emptyList(), "RTSP message omitted numeric CSeq", false)
        if (parsed != cseq) {
            return Transition(false, emptyList(), "expected RTSP CSeq $cseq, got $parsed", false)
        }
        return null
    }
}

/** 一条 RTSP 消息（start line + 有序头 + body） */
internal class RtspMessage(
    val startLine: String,
    val body: ByteArray = ByteArray(0),
) {
    private val headers = ArrayList<Pair<String, String>>(12)

    fun addHeader(name: String, value: String) {
        headers.add(name to value)
    }

    fun header(name: String): String? =
        headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second

    fun headers(): List<Pair<String, String>> = headers
}

internal object RtspCodec {

    private const val MAX_MESSAGE = 256 * 1024

    fun encode(message: RtspMessage): ByteArray {
        val out = ByteArrayOutputStream(256)
        out.write(message.startLine.toByteArray(StandardCharsets.US_ASCII))
        out.write(CRLF)
        var sawLength = false
        for ((name, value) in message.headers()) {
            if (name.equals("Content-Length", ignoreCase = true)) {
                sawLength = true
                out.write("$name: ${message.body.size}".toByteArray(StandardCharsets.US_ASCII))
            } else {
                out.write("$name: $value".toByteArray(StandardCharsets.US_ASCII))
            }
            out.write(CRLF)
        }
        if (message.body.isNotEmpty() && !sawLength) {
            out.write("Content-Length: ${message.body.size}".toByteArray(StandardCharsets.US_ASCII))
            out.write(CRLF)
        }
        out.write(CRLF)
        out.write(message.body)
        return out.toByteArray()
    }

    /** 增量拆分 RTSP 消息 */
    class Decoder {
        private var buffer = ByteArray(0)

        fun feed(data: ByteArray, off: Int = 0, len: Int = data.size): List<RtspMessage> {
            if (len <= 0) return emptyList()
            val merged = ByteArray(buffer.size + len)
            System.arraycopy(buffer, 0, merged, 0, buffer.size)
            System.arraycopy(data, off, merged, buffer.size, len)
            buffer = merged
            if (buffer.size > MAX_MESSAGE) throw MiplayProtocolException("RTSP input exceeds the safety limit")
            val messages = ArrayList<RtspMessage>(2)
            while (true) {
                val headerEnd = indexOfDoubleCrlf(buffer)
                if (headerEnd < 0) break
                val head = String(buffer, 0, headerEnd, StandardCharsets.US_ASCII)
                val lines = head.split("\r\n")
                if (lines.isEmpty() || lines[0].isEmpty()) {
                    throw MiplayProtocolException("RTSP start line is empty")
                }
                val headers = ArrayList<Pair<String, String>>(lines.size - 1)
                for (line in lines.drop(1)) {
                    val idx = line.indexOf(':')
                    if (idx <= 0) throw MiplayProtocolException("malformed RTSP header")
                    val name = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    if (name.isEmpty()) throw MiplayProtocolException("empty RTSP header name")
                    if (headers.any { it.first.equals(name, ignoreCase = true) }) {
                        throw MiplayProtocolException("duplicate RTSP header $name")
                    }
                    headers.add(name to value)
                }
                val lengthText = headers.firstOrNull { it.first.equals("Content-Length", ignoreCase = true) }
                    ?.second ?: "0"
                val bodyLength = lengthText.toIntOrNull()
                    ?: throw MiplayProtocolException("invalid RTSP Content-Length")
                if (bodyLength < 0 || bodyLength > MAX_MESSAGE) {
                    throw MiplayProtocolException("RTSP body exceeds the safety limit")
                }
                val messageLength = headerEnd + 4 + bodyLength
                if (buffer.size < messageLength) break
                val body = buffer.copyOfRange(headerEnd + 4, messageLength)
                val startLine = lines[0]
                val message = RtspMessage(startLine, body)
                for ((name, value) in headers) message.addHeader(name, value)
                messages.add(message)
                buffer = buffer.copyOfRange(messageLength, buffer.size)
            }
            return messages
        }
    }

    private val CRLF = byteArrayOf(13, 10)

    private fun indexOfDoubleCrlf(data: ByteArray): Int {
        var i = 0
        while (i + 3 < data.size) {
            if (data[i] == 13.toByte() && data[i + 1] == 10.toByte() &&
                data[i + 2] == 13.toByte() && data[i + 3] == 10.toByte()
            ) {
                return i
            }
            i++
        }
        return -1
    }
}
