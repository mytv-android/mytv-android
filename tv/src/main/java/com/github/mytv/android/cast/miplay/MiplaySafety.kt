package com.github.mytv.android.cast.miplay

import org.json.JSONObject
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * MiPlay 现代 SafetyData 加密通道：能力协商、双向挑战、AES-128-CBC 状态化传输。
 *
 * 关键契约（与 miplay-bridge 的 Go 实现逐字节对齐）：
 * - 加密材料由 TCP 四元组派生：`localIp|localPort|peerIp|peerPort` 的数字 0-9 换成 a-j，
 *   MD5 后取 32 位小写 hex；
 * - 出站固定用 type-1（key 即 IV），入站先按 type-2（key 前半/后半）再回退 type-1 试探；
 * - blob 头 9 字节：headerLen=7(2B) + version=1 + flags=0xE0 + padding + CRC32/MPEG-2(4B LE)；
 * - 信封：`[tagLen][cmd|ack][0x1E][payloadLen 4B][payload]`。
 */
internal object MiplaySafety {

    const val VALUE_TYPE = 0x1E
    const val HEADER_SIZE = 9
    const val FLAGS = 0xE0

    class SafetyException(message: String) : Exception(message)

    fun crc32Mpeg2(data: ByteArray): Long {
        var crc = 0xFFFFFFFFL
        for (value in data) {
            crc = crc xor ((value.toLong() and 0xFF) shl 24)
            repeat(8) {
                crc = if ((crc and 0x80000000L) != 0L) {
                    ((crc shl 1) and 0xFFFFFFFFL) xor 0x04C11DB7L
                } else {
                    (crc shl 1) and 0xFFFFFFFFL
                }
            }
        }
        return crc and 0xFFFFFFFFL
    }

    fun deriveType1AuthKey(localHost: String, localPort: Int, peerHost: String, peerPort: Int): String {
        val material = "$localHost$localPort$peerHost$peerPort"
        val translated = buildString(material.length) {
            for (ch in material) {
                append(if (ch in '0'..'9') ('a' + (ch - '0')) else ch)
            }
        }
        return MiplayProtocol.md5(translated.toByteArray(StandardCharsets.US_ASCII))
            .joinToString("") { "%02x".format(it) }
    }

    /** 单向状态化 AES-128-CBC：IV 链到上一块密文，失败尝试不推进状态 */
    class SafetyCipher(key: ByteArray, iv: ByteArray) {
        private val keyBytes = key.copyOf()
        private var ivBytes = iv.copyOf()

        init {
            require(keyBytes.size == 16 && ivBytes.size == 16) {
                "SafetyData requires a 16-byte AES key and IV"
            }
        }

        fun encrypt(plaintext: ByteArray): ByteArray {
            val padding = 16 - plaintext.size % 16
            val padded = plaintext.copyOf(plaintext.size + padding)
            val ciphertext = transform(Cipher.ENCRYPT_MODE, padded)
            ivBytes = ciphertext.copyOfRange(ciphertext.size - 16, ciphertext.size)
            val blob = ByteArray(HEADER_SIZE + ciphertext.size)
            MiplayProtocol.putU16(blob, 0, 7)
            blob[2] = 1
            blob[3] = FLAGS.toByte()
            blob[4] = padding.toByte()
            putLeU32(blob, 5, crc32Mpeg2(ciphertext))
            System.arraycopy(ciphertext, 0, blob, HEADER_SIZE, ciphertext.size)
            return blob
        }

        fun decrypt(blob: ByteArray): ByteArray {
            if (blob.size < HEADER_SIZE + 16) throw SafetyException("SafetyData is truncated")
            val headerLength = MiplayProtocol.u16(blob, 0)
            val version = blob[2].toInt() and 0xFF
            val flags = blob[3].toInt() and 0xFF
            val padding = blob[4].toInt() and 0xFF
            val integrity = getLeU32(blob, 5)
            val ciphertext = blob.copyOfRange(HEADER_SIZE, blob.size)
            if (headerLength != 7 || version != 1 || flags != FLAGS ||
                padding !in 1..16 || ciphertext.size % 16 != 0 ||
                crc32Mpeg2(ciphertext) != integrity
            ) {
                throw SafetyException("SafetyData header or integrity is invalid")
            }
            val plaintext = transform(Cipher.DECRYPT_MODE, ciphertext)
            if (padding > plaintext.size) throw SafetyException("SafetyData padding is invalid")
            for (i in plaintext.size - padding until plaintext.size) {
                if (plaintext[i].toInt() != 0) throw SafetyException("SafetyData padding is invalid")
            }
            ivBytes = ciphertext.copyOfRange(ciphertext.size - 16, ciphertext.size)
            return plaintext.copyOfRange(0, plaintext.size - padding)
        }

        private fun transform(mode: Int, data: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(mode, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
            return cipher.doFinal(data)
        }
    }

    fun envelope(payload: ByteArray, acknowledgement: Boolean): ByteArray {
        val tag = if (acknowledgement) "ack" else "cmd"
        val tagBytes = tag.toByteArray(StandardCharsets.US_ASCII)
        val out = ByteArray(1 + tagBytes.size + 1 + 4 + payload.size)
        out[0] = tagBytes.size.toByte()
        System.arraycopy(tagBytes, 0, out, 1, tagBytes.size)
        out[1 + tagBytes.size] = VALUE_TYPE.toByte()
        MiplayProtocol.putU32(out, 2 + tagBytes.size, payload.size)
        System.arraycopy(payload, 0, out, 6 + tagBytes.size, payload.size)
        return out
    }

    fun decodeEnvelope(data: ByteArray, acknowledgement: Boolean?): ByteArray {
        if (data.size < 9) throw SafetyException("Safety envelope is truncated")
        val tagLength = data[0].toInt() and 0xFF
        val headerLength = 1 + tagLength + 1 + 4
        if (data.size < headerLength) throw SafetyException("Safety envelope header is truncated")
        val tag = String(data, 1, tagLength, StandardCharsets.US_ASCII)
        if (tag != "cmd" && tag != "ack") throw SafetyException("Safety envelope tag is invalid")
        if (acknowledgement != null && (tag == "ack") != acknowledgement) {
            throw SafetyException("Safety envelope direction is invalid")
        }
        if ((data[1 + tagLength].toInt() and 0xFF) != VALUE_TYPE) {
            throw SafetyException("Safety envelope value type is unsupported")
        }
        val payloadLength = MiplayProtocol.u32Long(data, 2 + tagLength)
        if (payloadLength > MiplayProtocol.MAX_PAYLOAD || data.size.toLong() != headerLength + payloadLength) {
            throw SafetyException("Safety envelope length is invalid")
        }
        return data.copyOfRange(headerLength, data.size)
    }

    class Result(val writes: List<ByteArray>, val plaintext: MiplayProtocol.CommandFrame?)

    /**
     * 一条控制连接上的 SafetyData 通道。调用方需保证 [acceptInfo]/[process] 串行；
     * 加密状态（出站 IV、入站候选）都在实例内。
     */
    class ModernSafetyReceiver(
        localHost: String,
        localPort: Int,
        peerHost: String,
        peerPort: Int,
    ) {
        private val authKey = deriveType1AuthKey(localHost, localPort, peerHost, peerPort)
        private val encrypt = SafetyCipher(
            authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII),
            authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII),
        )
        private var decryptCandidates: MutableList<Pair<String, SafetyCipher>> = mutableListOf(
            "type-2" to SafetyCipher(
                authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII),
                authKey.substring(16).toByteArray(StandardCharsets.US_ASCII),
            ),
            "type-1-compat" to SafetyCipher(
                authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII),
                authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII),
            ),
        )
        private var decrypt: SafetyCipher? = null

        private var localAuthMessage = ""
        private var peerAuthMessage = ""
        private var peerAuthSequence = 0
        private var hasPeerAuthSequence = false

        private var peerChallengeAcknowledged = false
        private var localChallengeVerified = false
        var phase: String = "created"
            private set

        fun mutualAuthComplete(): Boolean = peerChallengeAcknowledged && localChallengeVerified

        fun acceptInfo(frame: MiplayProtocol.CommandFrame): Result {
            if (phase != "created" || frame.command != MiplayProtocol.CMD_SAFETY_INFO) {
                throw SafetyException("unexpected SafetyInfo command")
            }
            val plaintext = decodeEnvelope(frame.payload, false)
            val offer = runCatching { JSONObject(String(plaintext, StandardCharsets.UTF_8)) }
                .getOrElse { throw SafetyException("Safety payload is not JSON") }
            val required = listOf(
                "authKeyTypes" to 1L,
                "authAlgorithmTypes" to 4L,
                "integrityTypes" to 1L,
                "aesKeyTypes" to 1L,
                "aesIvTypes" to 2L,
            )
            for ((field, selected) in required) {
                if (!offer.has(field)) throw SafetyException("SafetyInfo offer omits $field")
                val mask = maskValue(offer.opt(field), field)
                if ((mask and selected) != selected) {
                    throw SafetyException("SafetyInfo $field does not support the receiver selection")
                }
            }

            val timestampMicros = System.currentTimeMillis() * 1000
            localAuthMessage = MiplayProtocol.md5(timestampMicros.toString().toByteArray(StandardCharsets.US_ASCII))
                .joinToString("") { "%02x".format(it) }

            // 字段顺序与抓包一致，手写 JSON 避免 JSONObject 重排
            val selection = """{"result":"0","authKeyType":"1","authAlgorithmType":"4",""" +
                """"integrityType":"1","aesKeyType":"1","aesIvType":"2"}"""
            val selectionEnvelope = envelope(selection.toByteArray(StandardCharsets.UTF_8), true)

            val challenge = """{"authMsg":"$localAuthMessage"}"""
            val encryptedChallenge = encrypt.encrypt(
                envelope(challenge.toByteArray(StandardCharsets.UTF_8), false)
            )

            phase = "awaiting-mutual-auth"
            return Result(
                writes = listOf(
                    MiplayProtocol.encodeCommand(
                        MiplayProtocol.CMD_SAFETY_INFO_ACK,
                        frame.sequence,
                        selectionEnvelope,
                    ),
                    MiplayProtocol.encodeCommand(MiplayProtocol.CMD_SAFETY_AUTH, 0, encryptedChallenge),
                ),
                plaintext = null,
            )
        }

        fun process(frame: MiplayProtocol.CommandFrame): Result {
            return when (frame.command) {
                MiplayProtocol.CMD_SAFETY_AUTH -> {
                    if (peerChallengeAcknowledged) throw SafetyException("duplicate peer SafetyAuth challenge")
                    val payload = decryptEnvelope(frame.payload, false)
                    val challenge = runCatching { JSONObject(String(payload, StandardCharsets.UTF_8)) }
                        .getOrElse { throw SafetyException("peer SafetyAuth payload is not JSON") }
                    val authMsg = challenge.optString("authMsg")
                    if (authMsg.length != 32) throw SafetyException("peer SafetyAuth challenge is invalid")
                    peerAuthMessage = authMsg
                    peerAuthSequence = frame.sequence
                    hasPeerAuthSequence = true
                    val digest = authDigest(authMsg, "ascii-full")
                    val ack = """{"result":"0","authMsgAck":"$digest"}"""
                    val encryptedAck = encrypt.encrypt(envelope(ack.toByteArray(StandardCharsets.UTF_8), true))
                    peerChallengeAcknowledged = true
                    updatePhase()
                    Result(
                        writes = listOf(
                            MiplayProtocol.encodeCommand(MiplayProtocol.CMD_SAFETY_AUTH_ACK, frame.sequence, encryptedAck),
                        ),
                        plaintext = null,
                    )
                }

                MiplayProtocol.CMD_SAFETY_AUTH_ACK -> {
                    if (localAuthMessage.isEmpty() || localChallengeVerified) {
                        throw SafetyException("unsolicited or duplicate SafetyAuth acknowledgement")
                    }
                    val payload = decryptEnvelope(frame.payload, true)
                    val acknowledgement = runCatching { JSONObject(String(payload, StandardCharsets.UTF_8)) }
                        .getOrElse { throw SafetyException("peer SafetyAuth acknowledgement is not JSON") }
                    val received = acknowledgement.optString("authMsgAck")
                    val mode = if (received.isEmpty()) "" else matchAuthAck(received)
                    val resultValue = acknowledgement.optString("result")
                    if ((resultValue != "0" && resultValue != "1") || mode.isEmpty()) {
                        throw SafetyException("peer SafetyAuth acknowledgement failed verification")
                    }
                    localChallengeVerified = true
                    updatePhase()
                    if (mode != "ascii-full" && peerAuthMessage.isNotEmpty()) {
                        val digest = authDigest(peerAuthMessage, mode)
                        val ack = """{"result":"0","authMsgAck":"$digest"}"""
                        val encryptedAck = encrypt.encrypt(envelope(ack.toByteArray(StandardCharsets.UTF_8), true))
                        val sequence = if (hasPeerAuthSequence) peerAuthSequence else frame.sequence
                        Result(
                            writes = listOf(
                                MiplayProtocol.encodeCommand(MiplayProtocol.CMD_SAFETY_AUTH_ACK, sequence, encryptedAck),
                            ),
                            plaintext = null,
                        )
                    } else {
                        Result(writes = emptyList(), plaintext = null)
                    }
                }

                else -> {
                    if (!mutualAuthComplete()) {
                        throw SafetyException("business command arrived before mutual SafetyAuth")
                    }
                    val cipher = decrypt ?: throw SafetyException("SafetyData inbound cipher is not selected")
                    val plaintext = cipher.decrypt(frame.payload)
                    Result(
                        writes = emptyList(),
                        plaintext = MiplayProtocol.CommandFrame(frame.command, frame.sequence, plaintext),
                    )
                }
            }
        }

        /** 出站业务帧整体加密（保留 command/sequence） */
        fun wrapWrites(writes: List<ByteArray>): List<ByteArray> {
            val decoder = MiplayProtocol.FrameDecoder()
            val result = ArrayList<ByteArray>(writes.size)
            for (wire in writes) {
                val frames = decoder.feed(wire)
                if (frames.size != 1) throw SafetyException("outbound command encoding is incomplete")
                val frame = frames[0]
                result.add(
                    MiplayProtocol.encodeCommand(frame.command, frame.sequence, encrypt.encrypt(frame.payload))
                )
            }
            return result
        }

        private fun decryptEnvelope(payload: ByteArray, acknowledgement: Boolean): ByteArray {
            val selected = decrypt
            if (selected != null) {
                return decodeEnvelope(selected.decrypt(payload), acknowledgement)
            }
            var lastError: Exception? = null
            for ((_, candidate) in decryptCandidates) {
                val plaintext = try {
                    candidate.decrypt(payload)
                } catch (e: Exception) {
                    lastError = e
                    continue
                }
                val decoded = try {
                    decodeEnvelope(plaintext, acknowledgement)
                } catch (e: Exception) {
                    lastError = e
                    continue
                }
                decrypt = candidate
                decryptCandidates = mutableListOf()
                return decoded
            }
            throw SafetyException(
                "SafetyAuth payload did not decrypt with supported IV modes: ${lastError?.message}"
            )
        }

        private fun matchAuthAck(received: String): String {
            for (mode in listOf("ascii-full", "ascii-half", "binary-md5")) {
                val expected = authDigest(localAuthMessage, mode)
                if (expected.isNotEmpty() && expected.equals(received, ignoreCase = true)) return mode
            }
            return ""
        }

        private fun authDigest(message: String, mode: String): String {
            val key: ByteArray = when (mode) {
                "ascii-full" -> authKey.toByteArray(StandardCharsets.US_ASCII)
                "ascii-half" -> authKey.substring(0, 16).toByteArray(StandardCharsets.US_ASCII)
                "binary-md5" -> runCatching {
                    ByteArray(16) { i ->
                        authKey.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                    }
                }.getOrElse { return "" }
                else -> return ""
            }
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(message.toByteArray(StandardCharsets.US_ASCII))
                .joinToString("") { "%02x".format(it) }
        }

        private fun updatePhase() {
            phase = if (mutualAuthComplete()) "ready" else "awaiting-mutual-auth"
        }

        private fun maskValue(value: Any?, field: String): Long {
            val parsed = when (value) {
                is Number -> value.toLong()
                is String -> value.toLongOrNull()
                else -> null
            } ?: throw SafetyException("SafetyInfo $field is invalid")
            if (parsed < 0 || parsed > 0xFFFFFFFFL) throw SafetyException("SafetyInfo $field is out of range")
            return parsed
        }
    }

    private fun putLeU32(b: ByteArray, off: Int, value: Long) {
        b[off] = (value and 0xFF).toByte()
        b[off + 1] = ((value ushr 8) and 0xFF).toByte()
        b[off + 2] = ((value ushr 16) and 0xFF).toByte()
        b[off + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun getLeU32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)
}
