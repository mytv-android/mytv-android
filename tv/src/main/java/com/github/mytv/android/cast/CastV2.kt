package com.github.mytv.android.cast

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * CASTV2 帧编解码共享件：帧格式 4 字节大端长度 + CastMessage protobuf
 * （手写最小编解码，解码跳过未知字段）。
 * [CastV2Client]（发送侧）与 [CastV2Server]（接收侧）共用，代码从客户端原样抽出，
 * 编码输出与抽出前逐字节一致。
 */
internal object CastV2Codec {

    /** Cast 虚拟连接收发双方固定 ID（发送端恒 sender-0，接收端恒 receiver-0） */
    const val SOURCE_ID = "sender-0"
    const val RECEIVER_ID = "receiver-0"

    /** 命名空间：连接管理 / 心跳 / 接收端控制 / 媒体控制 */
    const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
    const val NS_MEDIA = "urn:x-cast:com.google.cast.media"

    /** 单帧上限：超过视为流错位，直接断开 */
    const val MAX_FRAME_BYTES = 1 shl 20

    // protobuf wire format
    private const val WIRE_VARINT = 0
    private const val WIRE_LEN = 2
    private const val FIELD_PROTOCOL_VERSION = 1
    private const val FIELD_SOURCE_ID = 2
    private const val FIELD_DESTINATION_ID = 3
    private const val FIELD_NAMESPACE = 4
    private const val FIELD_PAYLOAD_TYPE = 5
    private const val FIELD_PAYLOAD_UTF8 = 6

    /** 解出的 CastMessage（只取收发两侧需要的字段） */
    internal class CastV2Frame(
        val sourceId: String,
        val destinationId: String,
        val namespace: String,
        val payloadUtf8: String?,
    )

    /** 组帧：4 字节大端长度前缀 + CastMessage 各字段（wire format，varint 长度前缀字符串） */
    fun encodeFrame(sourceId: String, destinationId: String, namespace: String, payload: String): ByteArray {
        val out = ByteArrayOutputStream(256)
        out.write((FIELD_PROTOCOL_VERSION shl 3) or WIRE_VARINT)
        out.write(0) // protocol_version = CASTV2_1_0
        writeStringField(out, FIELD_SOURCE_ID, sourceId)
        writeStringField(out, FIELD_DESTINATION_ID, destinationId)
        writeStringField(out, FIELD_NAMESPACE, namespace)
        out.write((FIELD_PAYLOAD_TYPE shl 3) or WIRE_VARINT)
        out.write(0) // payload_type = STRING
        writeStringField(out, FIELD_PAYLOAD_UTF8, payload)
        val body = out.toByteArray()
        val frame = ByteArray(body.size + 4)
        frame[0] = ((body.size ushr 24) and 0xFF).toByte()
        frame[1] = ((body.size ushr 16) and 0xFF).toByte()
        frame[2] = ((body.size ushr 8) and 0xFF).toByte()
        frame[3] = (body.size and 0xFF).toByte()
        System.arraycopy(body, 0, frame, 4, body.size)
        return frame
    }

    /** 对端正常关闭连接（read 返回 EOF）：发送端例行扫描的常态，调用方据此降日志级别 */
    internal class CastV2PeerClosedException : IOException("CASTV2 连接被对端关闭")

    /** 读满 length 字节（流式 read 可能短读），对端先关即抛 [CastV2PeerClosedException] */
    fun readFully(input: InputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read < 0) throw CastV2PeerClosedException()
            offset += read
        }
        return buffer
    }

    /** 解 CastMessage：未知字段按 wire type 跳过，格式非法返回 null */
    fun decodeFrame(data: ByteArray): CastV2Frame? {
        var sourceId: String? = null
        var destinationId: String? = null
        var namespace: String? = null
        var payloadUtf8: String? = null
        var pos = 0
        while (pos < data.size) {
            val tag = data[pos++].toInt() and 0xFF
            val field = tag ushr 3
            when (tag and 0x07) {
                WIRE_VARINT -> {
                    var shift = 0
                    while (true) {
                        if (pos >= data.size) return null
                        val b = data[pos++].toInt() and 0xFF
                        if (b and 0x80 == 0) break
                        shift += 7
                        if (shift > 63) return null
                    }
                    // protocol_version / payload_type 恒为 0，只校验不取值
                }
                WIRE_LEN -> {
                    var length = 0
                    var shift = 0
                    while (true) {
                        if (pos >= data.size) return null
                        val b = data[pos++].toInt() and 0xFF
                        length = length or ((b and 0x7F) shl shift)
                        if (b and 0x80 == 0) break
                        shift += 7
                        if (shift > 28) return null
                    }
                    if (length < 0 || length > data.size - pos) return null
                    val bytes = data.copyOfRange(pos, pos + length)
                    when (field) {
                        FIELD_SOURCE_ID -> sourceId = String(bytes, Charsets.UTF_8)
                        FIELD_DESTINATION_ID -> destinationId = String(bytes, Charsets.UTF_8)
                        FIELD_NAMESPACE -> namespace = String(bytes, Charsets.UTF_8)
                        FIELD_PAYLOAD_UTF8 -> payloadUtf8 = String(bytes, Charsets.UTF_8)
                    }
                    pos += length
                }
                1 -> { // 64-bit 未知字段
                    if (pos + 8 > data.size) return null
                    pos += 8
                }
                5 -> { // 32-bit 未知字段
                    if (pos + 4 > data.size) return null
                    pos += 4
                }
                else -> return null
            }
        }
        val ns = namespace ?: return null
        return CastV2Frame(sourceId.orEmpty(), destinationId.orEmpty(), ns, payloadUtf8)
    }

    private fun writeStringField(out: ByteArrayOutputStream, field: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        out.write((field shl 3) or WIRE_LEN)
        writeVarint(out, bytes.size)
        out.write(bytes)
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (v and 0x7F.inv() != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v)
    }
}
