package com.github.mytv.android.cast.miplay

import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * 一条 MiPlay 8899 控制连接的接收端会话。
 *
 * 时序（手机为 TCP client，本端先发 legacy 挑战）：
 * 挑战 → 0x0029 应答 → （现代手机）0x1400 SafetyInfo → 0x1402/0x1403 双向鉴权
 * → 0x0036 源版本 → 业务命令（0x001E 设备信息、0x0040 播放源、0x0000 OPEN 等）。
 *
 * 所有状态变更与回包在同一把锁内完成：SafetyData 的 CBC 状态与线上次序必须一致。
 */
internal class MiplayControlSession(
    private val localHost: String,
    private val localPort: Int,
    private val peerHost: String,
    private val peerPort: Int,
    private val friendlyName: String,
    private val deviceId: ByteArray,
    initialVolume: Int,
    private val volumeProvider: () -> Int,
    private val onVolumeChanged: (Int) -> Unit,
    private val write: (List<ByteArray>) -> Unit,
) {

    enum class Phase { CREATED, AWAITING_AUTH, READY, OPENED, STOPPED }

    data class Result(
        val accepted: Boolean,
        val writes: List<ByteArray> = emptyList(),
        val reason: String = "",
        val openRequest: MiplayProtocol.OpenRequest? = null,
        val volumeSet: Boolean = false,
        val volume: Int = 0,
        val pauseRequested: Boolean = false,
        val resumeRequested: Boolean = false,
        val closeRequested: Boolean = false,
    )

    private val lock = Any()
    // 现代 HyperOS：首帧 0x28 是稳定数值 DEVICE_ID（序号 4），手机回 AUTH_ACK 后
    // 直接进入 SafetyData 双向鉴权；旧实现（15 位随机挑战 + HMAC）作为兼容分支保留。
    private val challenge = MiplayProtocol.numericDeviceId(MiplayIdentity.canonicalUuid(deviceId))
    private val challengeSequence = 4

    private var phase = Phase.CREATED
    private var authenticated = false
    private var sourceVersionSeen = false
    private var sourceName = ""
    private var mediaInfo = LinkedHashMap<String, String>()
    private var setPlaySourceSeen = false
    private var mediaStarted = false
    private var paused = false
    private var mediaInfoNotificationSent = false
    // 5..7 是鉴权通过后的 raw mode/mediaInfoEx/state；首个加密通知从 8 开始
    private var notificationSequence = 5
    private var volume = initialVolume.coerceIn(0, 100)
    private var safety: MiplaySafety.ModernSafetyReceiver? = null

    fun phase(): Phase = synchronized(lock) { phase }

    fun isAuthenticated(): Boolean = synchronized(lock) { authenticated }

    fun sourceName(): String = synchronized(lock) { sourceName }

    /** 连接建立后立即发挑战 */
    fun start() {
        synchronized(lock) {
            if (phase != Phase.CREATED) return
            phase = Phase.AWAITING_AUTH
            write(listOf(MiplayProtocol.encodeCommand(
                MiplayProtocol.CMD_LEGACY_CHALLENGE, challengeSequence, challenge,
            )))
        }
    }

    /** 处理一帧；返回结果由调用方决定是否结束连接（accepted=false 或 closeRequested） */
    fun step(frame: MiplayProtocol.CommandFrame): Result = synchronized(lock) {
        val result = handle(frame)
        if (result.accepted && result.writes.isNotEmpty()) write(result.writes)
        result
    }

    private fun handle(frame: MiplayProtocol.CommandFrame): Result {
        if (phase == Phase.STOPPED) return stop("control session is stopped")
        when (frame.command) {
            MiplayProtocol.CMD_SAFETY_INFO -> return startSafety(frame)
            MiplayProtocol.CMD_SAFETY_AUTH, MiplayProtocol.CMD_SAFETY_AUTH_ACK -> return processSafety(frame)
            MiplayProtocol.CMD_SAFETY_INFO_ACK -> return stop("unexpected SafetyInfo acknowledgement")
            MiplayProtocol.CMD_SOURCE_VERSION -> return sourceVersionStep(frame)
            MiplayProtocol.CMD_LEGACY_CHALLENGE_ACK -> return authenticate(frame)
        }
        if (!authenticated) return stop("authentication must complete before business commands")
        if (phase != Phase.READY && phase != Phase.OPENED) {
            return stop("business command arrived in an invalid phase")
        }
        val safetyChannel = safety
        if (safetyChannel != null) {
            val decoded = runCatching { safetyChannel.process(frame) }
                .getOrElse { return stop(it.message ?: "SafetyData failed") }
            val plaintext = decoded.plaintext
                ?: return Result(true, decoded.writes, safetyChannel.phase)
            val result = processBusiness(plaintext)
            if (!result.accepted || result.writes.isEmpty()) return result
            val wrapped = runCatching { safetyChannel.wrapWrites(result.writes) }
                .getOrElse { return stop(it.message ?: "SafetyData encrypt failed") }
            return result.copy(writes = wrapped)
        }
        return processBusiness(frame)
    }

    /** 首帧媒体到达后补发两条通知（每个会话只发一次） */
    fun mediaStarted() {
        synchronized(lock) {
            if (phase != Phase.OPENED || mediaStarted) return
            mediaStarted = true
            var writes = listOf(
                notify(MiplayProtocol.encodeNotifyScalar("first-audiopcm", 1)),
                notify(MiplayProtocol.encodeNotifyScalar("state", 2)),
            )
            safety?.let { channel ->
                writes = runCatching { channel.wrapWrites(writes) }.getOrElse { return }
            }
            write(writes)
        }
    }

    fun close() {
        synchronized(lock) { phase = Phase.STOPPED }
    }

    // ------------------------------------------------------------------
    // 握手
    // ------------------------------------------------------------------

    private fun startSafety(frame: MiplayProtocol.CommandFrame): Result {
        if (!authenticated) return stop("SafetyInfo arrived before legacy authentication")
        if (safety != null) return stop("duplicate SafetyInfo offer")
        if (localHost.isEmpty() || peerHost.isEmpty()) {
            return stop("modern Safety protocol requires TCP endpoint context")
        }
        val channel = runCatching {
            MiplaySafety.ModernSafetyReceiver(localHost, localPort, peerHost, peerPort)
        }.getOrElse { return stop(it.message ?: "Safety receiver init failed") }
        val result = runCatching { channel.acceptInfo(frame) }
            .getOrElse { return stop(it.message ?: "SafetyInfo failed") }
        safety = channel
        return Result(true, writes = result.writes, reason = "SafetyInfo negotiated")
    }

    private fun processSafety(frame: MiplayProtocol.CommandFrame): Result {
        val channel = safety ?: return stop("SafetyAuth arrived before SafetyInfo")
        val result = runCatching { channel.process(frame) }
            .getOrElse { return stop(it.message ?: "SafetyAuth failed") }
        val plaintext = result.plaintext
        if (plaintext == null) return Result(true, writes = result.writes, reason = channel.phase)
        val business = processBusiness(plaintext)
        if (!business.accepted || business.writes.isEmpty()) return business
        val writes = runCatching { channel.wrapWrites(business.writes) }
            .getOrElse { return stop(it.message ?: "SafetyData encrypt failed") }
        return business.copy(writes = writes)
    }

    private fun sourceVersionStep(frame: MiplayProtocol.CommandFrame): Result {
        if (sourceVersionSeen) return stop("duplicate source version")
        if (frame.payload.isEmpty() || frame.payload.last().toInt() != 0) {
            return stop("source version is not NUL terminated")
        }
        val value = String(frame.payload, 0, frame.payload.size - 1, StandardCharsets.US_ASCII)
        if (value.any { it.code > 0x7F }) return stop("source version is not ASCII")
        sourceVersionSeen = true
        val reply = (MiplayProtocol.CONTROL_SOURCE_VERSION + "\u0000").toByteArray(StandardCharsets.US_ASCII)
        return ack(MiplayProtocol.CMD_SOURCE_VERSION_ACK, frame.sequence, reply)
    }

    private fun authenticate(frame: MiplayProtocol.CommandFrame): Result {
        if (authenticated) return stop("duplicate device-id acknowledgement")
        // 现代手机只回一个 AUTH_ACK（可能为空载荷），真正的鉴权在随后的
        // SafetyInfo/SafetyAuth 双向 HMAC 里完成；旧发送端会回 HMAC 挑战，能对上就记一笔。
        val legacyVerified = frame.sequence == challengeSequence &&
            constantTimeEquals(frame.payload, MiplayProtocol.legacyChallengeResponse(challenge))
        authenticated = true
        phase = Phase.READY
        // 鉴权通过后立即补发三条 raw NOTIFY（不加密）：mode / 空 mediaInfoEx / state
        val writes = listOf(
            notify(MiplayProtocol.encodeNotifyScalar("mode", 2)),
            notify(MiplayProtocol.emptyMediaInfoNotification()),
            notify(MiplayProtocol.encodeNotifyScalar("state", 0)),
        )
        return Result(
            true,
            writes = writes,
            reason = if (legacyVerified) "legacy challenge verified" else "device id acknowledged",
        )
    }

    // ------------------------------------------------------------------
    // 业务命令
    // ------------------------------------------------------------------

    private fun processBusiness(frame: MiplayProtocol.CommandFrame): Result {
        return when (frame.command) {
            MiplayProtocol.CMD_GET_DEVICE_INFO -> {
                if (frame.payload.isNotEmpty()) return stop("getDeviceInfo payload must be empty")
                val payload = MiplayProtocol.encodeDeviceInfo(
                    listOf(
                        "alonePlayCapacity" to "0",
                        "canAlonePlayCtrl" to "0",
                        "canHeadsetCtrl" to "0",
                        "canRevCtrl" to "1",
                        "channel" to "",
                        "deviceId" to MiplayIdentity.shortId(deviceId),
                        "deviceType" to "2",
                        "model" to "Android TV",
                        "needAblum" to "1",
                        "needLrc" to "1",
                        "needPos" to "1",
                        "romVersion" to "",
                        "support" to "audio",
                    )
                )
                ack(MiplayProtocol.CMD_GET_DEVICE_INFO_ACK, frame.sequence, payload)
            }

            MiplayProtocol.CMD_SET_LOCAL_DEVICE_INFO -> {
                val payload = MiplayProtocol.jsonObject(frame.payload)
                    ?: return stop("setLocalDeviceInfo payload is not JSON")
                val name = payload.optString("sourceName")
                if (name.isNotEmpty()) sourceName = name.take(120)
                ack(MiplayProtocol.CMD_SET_LOCAL_DEVICE_INFO_ACK, frame.sequence)
            }

            MiplayProtocol.CMD_SOURCE_CAPABILITY_UPDATE -> Result(true, reason = "source capability update observed")

            MiplayProtocol.CMD_GET_MIRROR_MODE ->
                emptyQueryAck(frame, MiplayProtocol.CMD_GET_MIRROR_MODE_ACK, MiplayProtocol.encodeScalar(2L))

            // 镜像入口命令：参考实现（音频桥）未处理，但「投屏」可能先发它；
            // 回空 ACK 让会话继续，真正的 WFD 端点仍以随后的 OPEN 为准。
            MiplayProtocol.CMD_ADD_MIRROR ->
                ack(MiplayProtocol.CMD_ADD_MIRROR_ACK, frame.sequence)

            MiplayProtocol.CMD_GET_POSITION ->
                emptyQueryAck(frame, MiplayProtocol.CMD_GET_POSITION_ACK, MiplayProtocol.encodeScalar(0L))

            MiplayProtocol.CMD_GET_VOLUME ->
                ack(MiplayProtocol.CMD_GET_VOLUME_ACK, frame.sequence, MiplayProtocol.encodeScalar(currentVolume().toLong()))

            MiplayProtocol.CMD_SET_VOLUME -> {
                val decoded = decodeVolumePayload(frame.payload)
                if (decoded != null) {
                    volume = decoded
                    val result = ack(MiplayProtocol.CMD_SET_VOLUME_ACK, frame.sequence)
                    val withNotify = result.copy(
                        writes = result.writes + listOf(
                            notify(MiplayProtocol.encodeNotifyUint32("volume", decoded.toLong())),
                        ),
                        volumeSet = true,
                        volume = decoded,
                    )
                    onVolumeChanged(decoded)
                    withNotify
                } else {
                    ack(MiplayProtocol.CMD_SET_VOLUME_ACK, frame.sequence)
                }
            }

            MiplayProtocol.CMD_GET_STATE -> {
                // OPEN 前 idle=0；媒体中 playing=2；暂停=3（HyperOS 据此接受状态回推）
                val state = when {
                    !mediaStarted -> 0L
                    paused -> 3L
                    else -> 2L
                }
                ack(MiplayProtocol.CMD_GET_STATE_ACK, frame.sequence, MiplayProtocol.encodeScalar(state))
            }

            // 不再回 0x0015，改为一条空 mediaInfoEx 通知（首个加密通知序号从这里开始）
            MiplayProtocol.CMD_GET_MEDIA_INFO -> {
                mediaInfoNotificationSent = true
                val wire = notify(MiplayProtocol.emptyMediaInfoNotification())
                Result(true, writes = listOf(wire), reason = "media info notification")
            }

            MiplayProtocol.CMD_HEARTBEAT ->
                emptyQueryAck(frame, MiplayProtocol.CMD_HEARTBEAT_ACK, ByteArray(0))

            MiplayProtocol.CMD_SET_PLAY_SOURCE -> {
                if (!MiplayProtocol.isJsonObject(frame.payload)) {
                    return stop("setPlaySource payload is not JSON")
                }
                setPlaySourceSeen = true
                ack(MiplayProtocol.CMD_SET_PLAY_SOURCE_ACK, frame.sequence)
            }

            // SetMirrorKey 的 JSON 内容可忽略（电视路径不参与账号派生的流密钥），但必须应答
            MiplayProtocol.CMD_SET_MIRROR_KEY ->
                ack(MiplayProtocol.CMD_SET_MIRROR_KEY_ACK, frame.sequence, byteArrayOf(0))

            MiplayProtocol.CMD_SET_POSITION ->
                ack(MiplayProtocol.CMD_SET_POSITION_ACK, frame.sequence)

            MiplayProtocol.CMD_SET_MEDIA_STATE -> {
                updatePaused(frame.payload)
                ack(MiplayProtocol.CMD_SET_MEDIA_STATE_ACK, frame.sequence)
            }

            MiplayProtocol.CMD_OPEN -> {
                if (!setPlaySourceSeen && safety == null) {
                    return stop("Open arrived before setPlaySource")
                }
                val request = runCatching {
                    MiplayProtocol.parseOpenRequest(frame.payload, safety != null)
                }.getOrElse { return stop(it.message ?: "Open payload invalid") }
                phase = Phase.OPENED
                // 先回 OPEN_ACK（5 字节全 0），手机随后才连 WFD
                val writes = ArrayList<ByteArray>(2)
                writes.add(MiplayProtocol.encodeCommand(MiplayProtocol.CMD_OPEN_ACK, frame.sequence, ByteArray(5)))
                // 旧发送端可能没先发 GetMediaInfo：OPEN 后补一条空 mediaInfoEx
                if (!mediaInfoNotificationSent) {
                    mediaInfoNotificationSent = true
                    writes.add(notify(MiplayProtocol.emptyMediaInfoNotification()))
                }
                Result(true, writes = writes, reason = "WFD source endpoint accepted", openRequest = request)
            }

            MiplayProtocol.CMD_SET_MEDIA_INFO -> {
                val payload = MiplayProtocol.jsonObject(frame.payload)
                    ?: return stop("setMediaInfo payload is not JSON")
                captureMediaInfo(payload)
                ack(MiplayProtocol.CMD_SET_MEDIA_INFO_ACK, frame.sequence)
            }

            MiplayProtocol.CMD_PAUSE -> {
                paused = true
                ack(MiplayProtocol.CMD_PAUSE_ACK, frame.sequence).copy(pauseRequested = true)
            }

            MiplayProtocol.CMD_RESUME -> {
                paused = false
                ack(MiplayProtocol.CMD_RESUME_ACK, frame.sequence).copy(resumeRequested = true)
            }

            MiplayProtocol.CMD_CLOSE -> {
                phase = Phase.STOPPED
                Result(true, reason = "source closed the session", closeRequested = true)
            }

            else -> stop("unsupported legacy command 0x%04x".format(frame.command))
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun notify(payload: ByteArray): ByteArray {
        val sequence = notificationSequence
        notificationSequence = (notificationSequence + 1) and 0xFFFF
        return MiplayProtocol.encodeCommand(MiplayProtocol.CMD_NOTIFY, sequence, payload)
    }

    private fun currentVolume(): Int {
        val live = volumeProvider()
        return if (live in 0..100) live else volume
    }

    private fun decodeVolumePayload(payload: ByteArray): Int? {
        decodeVolumeScalar(payload)?.let { return it }
        if (localHost.isEmpty() || peerHost.isEmpty()) return null
        val authKey = MiplaySafety.deriveType1AuthKey(localHost, localPort, peerHost, peerPort)
        val key = authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII)
        val ivs = listOf(
            authKey.substring(16).toByteArray(StandardCharsets.US_ASCII),
            key,
        )
        for (iv in ivs) {
            val plaintext = runCatching { MiplaySafety.SafetyCipher(key, iv).decrypt(payload) }
                .getOrNull() ?: continue
            decodeVolumeScalar(plaintext)?.let { return it }
        }
        return null
    }

    private fun decodeVolumeScalar(payload: ByteArray): Int? {
        val bytes = when {
            payload.size == 4 -> payload
            payload.size == 5 && payload[0].toInt() == 0 -> payload.copyOfRange(1, 5)
            else -> return null
        }
        val value = MiplayProtocol.u32(bytes, 0)
        if (value < 0 || value > 100) return null
        return value
    }

    /** SetMediaState：4 字节/5 字节标量或 JSON 的 setState/state/mediaState/playState（2=播放，3=暂停） */
    private fun updatePaused(payload: ByteArray) {
        val state = when {
            payload.size == 4 -> MiplayProtocol.u32(payload, 0)
            payload.size == 5 && payload[0].toInt() == 0 -> MiplayProtocol.u32(payload, 1)
            else -> {
                val json = MiplayProtocol.jsonObject(payload) ?: return
                val names = arrayOf("setState", "state", "mediaState", "playState")
                var value: Int? = null
                for (name in names) {
                    val raw = json.opt(name) ?: continue
                    value = when (raw) {
                        is Number -> raw.toInt()
                        is String -> raw.trim().toIntOrNull()
                        else -> null
                    }
                    if (value != null) break
                }
                value ?: return
            }
        }
        when (state) {
            2 -> paused = false
            3 -> paused = true
        }
    }

    private fun captureMediaInfo(payload: JSONObject) {
        val sources = ArrayList<JSONObject>()
        sources.add(payload)
        for (key in arrayOf("mediaInfo", "media_info")) {
            payload.optJSONObject(key)?.let { sources.add(it) }
        }
        for (source in sources) {
            for (key in arrayOf("title", "artist", "album")) {
                val value = source.optString(key)
                if (value.isNotEmpty() && !mediaInfo.containsKey(key)) {
                    mediaInfo[key] = value.take(120)
                }
            }
        }
    }

    private fun emptyQueryAck(
        frame: MiplayProtocol.CommandFrame,
        command: Int,
        payload: ByteArray,
    ): Result {
        if (frame.payload.isNotEmpty()) return stop("command payload must be empty")
        return ack(command, frame.sequence, payload)
    }

    private fun ack(command: Int, sequence: Int, payload: ByteArray = ByteArray(0)): Result {
        val wire = MiplayProtocol.encodeCommand(command, sequence, payload)
        return Result(true, writes = listOf(wire), reason = "acknowledged")
    }

    private fun stop(reason: String): Result {
        phase = Phase.STOPPED
        return Result(false, reason = reason)
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}
