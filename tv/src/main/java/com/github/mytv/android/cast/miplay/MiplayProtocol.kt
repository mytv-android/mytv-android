package com.github.mytv.android.cast.miplay

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 小米 MiPlay（妙播/米连）控制协议编解码：帧格式、legacy HMAC-SHA1 挑战、
 * 标量/设备信息/通知容器、OPEN 的 `wfd://ip:port?mirrorMode=N` 解析。
 *
 * 线上格式（8899，手机作为 TCP client）：
 * `0x24 + command(2B BE) + sequence(2B BE) + payloadLength(4B BE) + payload`。
 */
internal object MiplayProtocol {

    const val MAGIC = 0x24
    const val FRAME_HEADER_SIZE = 9
    const val MAX_PAYLOAD = 4 * 1024 * 1024

    const val CMD_OPEN = 0x0000
    const val CMD_OPEN_ACK = 0x0001
    const val CMD_CLOSE = 0x0002
    const val CMD_PAUSE = 0x0004
    const val CMD_PAUSE_ACK = 0x0005
    const val CMD_RESUME = 0x0006
    const val CMD_RESUME_ACK = 0x0007
    const val CMD_SET_VOLUME = 0x000C
    const val CMD_SET_VOLUME_ACK = 0x000D
    const val CMD_GET_VOLUME = 0x000E
    const val CMD_GET_VOLUME_ACK = 0x000F
    const val CMD_GET_POSITION = 0x0010
    const val CMD_GET_POSITION_ACK = 0x0011
    const val CMD_SET_MEDIA_INFO = 0x0012
    const val CMD_SET_MEDIA_INFO_ACK = 0x0013
    const val CMD_GET_MEDIA_INFO = 0x0014
    const val CMD_GET_MEDIA_INFO_ACK = 0x0015
    const val CMD_HEARTBEAT = 0x001A
    const val CMD_HEARTBEAT_ACK = 0x001B
    const val CMD_GET_STATE = 0x001C
    const val CMD_GET_STATE_ACK = 0x001D
    const val CMD_GET_DEVICE_INFO = 0x001E
    const val CMD_GET_DEVICE_INFO_ACK = 0x001F
    const val CMD_NOTIFY = 0x0022
    const val CMD_LEGACY_CHALLENGE = 0x0028
    const val CMD_LEGACY_CHALLENGE_ACK = 0x0029
    const val CMD_ADD_MIRROR = 0x002E
    const val CMD_ADD_MIRROR_ACK = 0x002F
    const val CMD_GET_MIRROR_MODE = 0x0034
    const val CMD_GET_MIRROR_MODE_ACK = 0x0035
    const val CMD_SOURCE_VERSION = 0x0036
    const val CMD_SOURCE_VERSION_ACK = 0x0037
    const val CMD_SET_PLAY_SOURCE = 0x0040
    const val CMD_SET_PLAY_SOURCE_ACK = 0x0041
    const val CMD_SET_POSITION = 0x0056
    const val CMD_SET_POSITION_ACK = 0x0057
    const val CMD_SET_LOCAL_DEVICE_INFO = 0x0058
    const val CMD_SET_LOCAL_DEVICE_INFO_ACK = 0x0059
    const val CMD_SET_MEDIA_STATE = 0x005E
    const val CMD_SET_MEDIA_STATE_ACK = 0x005F
    const val CMD_SET_MIRROR_KEY = 0x006C
    const val CMD_SET_MIRROR_KEY_ACK = 0x006D
    const val CMD_SOURCE_CAPABILITY_UPDATE = 0x0416
    const val CMD_SOURCE_CAPABILITY_UPDATE_ACK = 0x0417
    const val CMD_SAFETY_INFO = 0x1400
    const val CMD_SAFETY_INFO_ACK = 0x1401
    const val CMD_SAFETY_AUTH = 0x1402
    const val CMD_SAFETY_AUTH_ACK = 0x1403

    /** 接收端在 GetDeviceInfo 里上报的版本；手机按此判断协议能力 */
    const val CONTROL_SOURCE_VERSION = "2.1.5091615"

    data class CommandFrame(val command: Int, val sequence: Int, val payload: ByteArray)

    /** 增量帧拆分；magic/长度非法视为协议错误（调用方断开连接） */
    class FrameDecoder {
        private var buffer = ByteArray(0)

        fun feed(data: ByteArray, off: Int = 0, len: Int = data.size): List<CommandFrame> {
            if (len <= 0) return emptyList()
            val merged = ByteArray(buffer.size + len)
            System.arraycopy(buffer, 0, merged, 0, buffer.size)
            System.arraycopy(data, off, merged, buffer.size, len)
            buffer = merged
            val frames = ArrayList<CommandFrame>(2)
            var pos = 0
            while (buffer.size - pos >= FRAME_HEADER_SIZE) {
                if ((buffer[pos].toInt() and 0xFF) != MAGIC) {
                    throw MiplayProtocolException("invalid command-frame magic")
                }
                val command = u16(buffer, pos + 1)
                val sequence = u16(buffer, pos + 3)
                val payloadLength = u32(buffer, pos + 5)
                if (payloadLength < 0 || payloadLength > MAX_PAYLOAD) {
                    throw MiplayProtocolException("command payload exceeds the safety limit")
                }
                val frameLength = FRAME_HEADER_SIZE + payloadLength
                if (buffer.size - pos < frameLength) break
                val payload = buffer.copyOfRange(pos + FRAME_HEADER_SIZE, pos + frameLength)
                frames.add(CommandFrame(command, sequence, payload))
                pos += frameLength
            }
            buffer = if (pos == 0) buffer else buffer.copyOfRange(pos, buffer.size)
            return frames
        }
    }

    fun encodeCommand(command: Int, sequence: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(FRAME_HEADER_SIZE + payload.size)
        out[0] = MAGIC.toByte()
        putU16(out, 1, command)
        putU16(out, 3, sequence)
        putU32(out, 5, payload.size)
        System.arraycopy(payload, 0, out, FRAME_HEADER_SIZE, payload.size)
        return out
    }

    /** legacy 挑战应答：HMAC-SHA1(key = md5("0.0.0.0") 的小写 hex, challenge) 的小写 hex */
    fun legacyChallengeResponse(challenge: ByteArray): ByteArray {
        val keyHex = MessageDigest.getInstance("MD5")
            .digest("0.0.0.0".toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(it) }
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(keyHex.toByteArray(Charsets.US_ASCII), "HmacSHA1"))
        return mac.doFinal(challenge).joinToString("") { "%02x".format(it) }
            .toByteArray(Charsets.US_ASCII)
    }

    /**
     * 现代 HyperOS 的 `DEVICE_ID(0x28)` 载荷：稳定 14 位十进制数字。
     * 由设备 UUID 的 MD5 前 8 字节取模生成，跨连接稳定（FusionPlay 实证）。
     */
    fun numericDeviceId(canonicalUuid: String): ByteArray {
        val digest = md5(canonicalUuid.toByteArray(Charsets.US_ASCII))
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (digest[i].toLong() and 0xFF)
        // 8 字节按无符号处理，避免高位为 1 时取模得到负数（FusionPlay 用 u64）
        val remainder = java.lang.Long.remainderUnsigned(value, 100_000_000_000_000L)
        return "%014d".format(remainder).toByteArray(Charsets.US_ASCII)
    }

    // ------------------------------------------------------------------
    // 标量 / 设备信息 / 通知
    // ------------------------------------------------------------------

    /** `0x00 + uint32 BE` 五字节标量 */
    fun encodeScalar(value: Long): ByteArray {
        val out = ByteArray(5)
        putU32(out, 1, value)
        return out
    }

    fun decodeScalar(payload: ByteArray): Long? {
        if (payload.size != 5 || payload[0].toInt() != 0) return null
        return u32(payload, 1).toLong()
    }

    /**
     * GetDeviceInfo 表体：`00 01 55` 三字节信封 + 重复的
     * [nameLen][name][0x0C][valueLen u16][value]。
     *
     * Android 原生命令层会先消费这 3 字节再交给 DeviceManager.analysisDeviceInfo；
     * 缺了它整张表会错位，deviceId/deviceType 不生效（FusionPlay 实证）。
     */
    fun encodeDeviceInfo(fields: List<Pair<String, String>>): ByteArray {
        val body = ByteArrayOutputStream(256)
        body.write(0x00)
        body.write(0x01)
        body.write(0x55)
        for ((name, value) in fields) {
            require(name.isNotEmpty() && name.length <= 255 && name.all { it.code <= 0x7F })
            val valueBytes = value.toByteArray(Charsets.UTF_8)
            require(valueBytes.size <= 0xFFFF)
            body.write(name.length)
            body.write(name.toByteArray(Charsets.US_ASCII))
            body.write(0x0C)
            body.write((valueBytes.size ushr 8) and 0xFF)
            body.write(valueBytes.size and 0xFF)
            body.write(valueBytes)
        }
        return body.toByteArray()
    }

    /** `[labelLen][label][0x03][value]` */
    fun encodeNotifyScalar(label: String, value: Int): ByteArray {
        val labelBytes = label.toByteArray(Charsets.US_ASCII)
        val out = ByteArray(labelBytes.size + 3)
        out[0] = labelBytes.size.toByte()
        System.arraycopy(labelBytes, 0, out, 1, labelBytes.size)
        out[1 + labelBytes.size] = 0x03
        out[2 + labelBytes.size] = value.toByte()
        return out
    }

    /** `[labelLen][label][0x07][uint32 BE]`，HyperOS 的 volume 通知形态 */
    fun encodeNotifyUint32(label: String, value: Long): ByteArray {
        val labelBytes = label.toByteArray(Charsets.US_ASCII)
        val out = ByteArray(labelBytes.size + 6)
        out[0] = labelBytes.size.toByte()
        System.arraycopy(labelBytes, 0, out, 1, labelBytes.size)
        out[1 + labelBytes.size] = 0x07
        putU32(out, 2 + labelBytes.size, value)
        return out
    }

    /**
     * 空 mediaInfoEx 通知体（29 字节，FusionPlay 实证布局）：
     * `0b "mediaInfoEx" 16 0000000c 06 "mTitle" 14 00000000`。
     */
    fun emptyMediaInfoNotification(): ByteArray {
        val label = "mediaInfoEx".toByteArray(Charsets.US_ASCII)
        val key = "mTitle".toByteArray(Charsets.US_ASCII)
        val out = ByteArray(1 + label.size + 1 + 4 + 1 + key.size + 1 + 4)
        var pos = 0
        out[pos++] = label.size.toByte()
        System.arraycopy(label, 0, out, pos, label.size); pos += label.size
        out[pos++] = 0x16
        putU32(out, pos, 12); pos += 4
        out[pos++] = key.size.toByte()
        System.arraycopy(key, 0, out, pos, key.size); pos += key.size
        out[pos++] = 0x14
        putU32(out, pos, 0)
        return out
    }

    // ------------------------------------------------------------------
    // OPEN
    // ------------------------------------------------------------------

    data class OpenRequest(val host: String, val port: Int, val mirrorMode: Int)

    private val OPEN_PATTERN = Regex("^wfd://([^:/?]+):(\\d+)\\?mirrorMode=(\\d+)$")

    fun parseOpenRequest(payload: ByteArray, allowMissingNul: Boolean): OpenRequest {
        var content = payload
        if (content.isNotEmpty() && content.last().toInt() == 0) {
            content = content.copyOfRange(0, content.size - 1)
        } else if (!allowMissingNul) {
            throw MiplayProtocolException("Open payload must have one NUL terminator")
        }
        if (content.any { it.toInt() == 0 }) {
            throw MiplayProtocolException("Open payload contains an embedded NUL")
        }
        val text = String(content, Charsets.US_ASCII)
        val match = OPEN_PATTERN.matchEntire(text)
            ?: throw MiplayProtocolException("invalid Open WFD URL")
        val host = match.groupValues[1]
        if (!isCanonicalIPv4(host)) {
            throw MiplayProtocolException("Open WFD host must be an IPv4 address")
        }
        val port = match.groupValues[2].toIntOrNull()
        if (port == null || port !in 1..65535) {
            throw MiplayProtocolException("Open WFD port out of range")
        }
        val mirrorMode = match.groupValues[3].toIntOrNull()
            ?: throw MiplayProtocolException("Open WFD mirror mode is not numeric")
        return OpenRequest(host, port, mirrorMode)
    }

    fun isCanonicalIPv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return false
            if (part.length > 1 && part[0] == '0') return false
            val value = part.toIntOrNull() ?: return false
            if (value !in 0..255) return false
        }
        return true
    }

    // ------------------------------------------------------------------
    // JSON 小工具
    // ------------------------------------------------------------------

    fun jsonObject(payload: ByteArray): JSONObject? = runCatching {
        JSONObject(String(payload, Charsets.UTF_8))
    }.getOrNull()

    fun isJsonObject(payload: ByteArray): Boolean {
        val text = String(payload, Charsets.UTF_8).trim()
        if (!text.startsWith("{")) return false
        return runCatching { JSONObject(text) }.isSuccess
    }

    // ------------------------------------------------------------------
    // 字节序工具
    // ------------------------------------------------------------------

    fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    fun u32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    fun u32Long(b: ByteArray, off: Int): Long = u32(b, off).toLong() and 0xFFFFFFFFL

    fun putU16(b: ByteArray, off: Int, value: Int) {
        b[off] = ((value ushr 8) and 0xFF).toByte()
        b[off + 1] = (value and 0xFF).toByte()
    }

    fun putU32(b: ByteArray, off: Int, value: Int) {
        b[off] = ((value ushr 24) and 0xFF).toByte()
        b[off + 1] = ((value ushr 16) and 0xFF).toByte()
        b[off + 2] = ((value ushr 8) and 0xFF).toByte()
        b[off + 3] = (value and 0xFF).toByte()
    }

    fun putU32(b: ByteArray, off: Int, value: Long) = putU32(b, off, value.toInt())

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    fun md5(bytes: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(bytes)
}

internal class MiplayProtocolException(message: String) : Exception(message)
