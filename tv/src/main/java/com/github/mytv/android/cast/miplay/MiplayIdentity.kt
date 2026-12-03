package com.github.mytv.android.cast.miplay

import android.util.Base64
import com.github.mytv.core.data.utils.SP
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * MiPlay receiver identity: a stable 16-byte device UUID (persisted), the
 * DNS-SD labels derived from it, the mDNS TXT records and the `appsData`
 * base64 container that carries the control port.
 */
internal object MiplayIdentity {

    private const val SP_KEY = "CAST_MIPLAY_DEVICE_ID"

    /** 16 字节设备 ID；缺失时生成并持久化 */
    fun deviceId(): ByteArray {
        val saved = SP.getString(SP_KEY, "")
        if (saved.length == 32) {
            val decoded = runCatching { hexToBytes(saved) }.getOrNull()
            if (decoded != null && decoded.size == 16) return decoded
        }
        val uuid = UUID.randomUUID()
        val bytes = ByteArray(16)
        val most = uuid.mostSignificantBits
        val least = uuid.leastSignificantBits
        for (i in 0 until 8) bytes[i] = ((most ushr (56 - i * 8)) and 0xFF).toByte()
        for (i in 0 until 8) bytes[8 + i] = ((least ushr (56 - i * 8)) and 0xFF).toByte()
        SP.putString(SP_KEY, bytes.joinToString("") { "%02x".format(it) })
        return bytes
    }

    fun canonicalUuid(deviceId: ByteArray): String {
        val hex = deviceId.joinToString("") { "%02x".format(it) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20, 32)}"
    }

    /**
     * 3 位 ASCII 字母数字 shortId：由持久 deviceId 稳定派生。
     * `_mi-connect` 的 idHash 与 GetDeviceInfo 的 deviceId 必须使用同一个值。
     */
    fun shortId(deviceId: ByteArray): String {
        val digest = MiplayProtocol.sha256(deviceId)
        var value = ((digest[0].toInt() and 0xFF) shl 16) or
            ((digest[1].toInt() and 0xFF) shl 8) or
            (digest[2].toInt() and 0xFF)
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyz"
        val sb = StringBuilder(3)
        repeat(3) {
            sb.append(alphabet[value % alphabet.length])
            value /= alphabet.length
        }
        return sb.toString()
    }

    /** idHash = Base64(3 位 shortId 的 ASCII)，不是原始摘要字节 */
    fun idHash(deviceId: ByteArray): String =
        Base64.encodeToString(shortId(deviceId).toByteArray(StandardCharsets.US_ASCII), Base64.NO_WRAP)

    /** `appsData`：`0x81 0x00 0x04 0x04 0x83 <控制端口 BE16>`（7 字节） */
    fun appsData(controlPort: Int): String {
        val container = ByteArray(7)
        container[0] = 0x81.toByte()
        container[1] = 0x00
        container[2] = 0x04
        container[3] = 0x04
        container[4] = 0x83.toByte()
        MiplayProtocol.putU16(container, 5, controlPort)
        return Base64.encodeToString(container, Base64.NO_WRAP)
    }

    /**
     * `_mi-connect` TXT；顺序与 HyperOS 实证一致：
     * version/apps/flags/name/idHash/dev/sec/appsData/mac。
     * dev=2 表示 Television；mac 缺失会让 BonjourGovernor 走邻居表并在有线盒子上丢弃设备。
     */
    fun txtRecords(friendlyName: String, deviceId: ByteArray, controlPort: Int): Map<String, String> =
        linkedMapOf(
            "version" to "196608",
            "apps" to "[5]",
            "flags" to "CgE=",
            "name" to friendlyName,
            "idHash" to idHash(deviceId),
            "dev" to "2",
            "sec" to "2",
            "appsData" to appsData(controlPort),
            "mac" to Base64.encodeToString(lanMac(deviceId), Base64.NO_WRAP),
        )

    /**
     * DNS-SD 实例名/主机名前缀：只保留 ASCII 字母数字与 -_，末尾拼设备 ID 前 6 hex，
     * 保证同一局域网上同名设备不冲突且重启稳定。
     */
    fun instanceLabel(displayName: String, deviceId: ByteArray): String {
        val suffix = deviceId.take(3).joinToString("") { "%02x".format(it) }
        val sanitized = buildString {
            for (ch in displayName) {
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-' || ch == '_') {
                    append(ch)
                } else {
                    append('-')
                }
            }
        }.trim('-').ifEmpty { "MiplayBridge" }
        val room = (63 - suffix.length - 1).coerceAtLeast(1)
        val base = sanitized.take(room).trim('-').ifEmpty { "MiplayBridge" }
        return "$base-$suffix"
    }

    // ------------------------------------------------------------------
    // _miplay_lan._tcp（UDP 5355）通道：真机身份规则
    // ------------------------------------------------------------------

    /** 由持久 deviceId 派生的稳定 6 字节 MAC（单播 + 本地管理位） */
    fun lanMac(deviceId: ByteArray): ByteArray {
        val mac = MiplayProtocol.sha256(deviceId).copyOfRange(0, 6)
        mac[0] = ((mac[0].toInt() and 0xFC) or 0x02).toByte()
        return mac
    }

    fun macText(mac: ByteArray): String =
        mac.joinToString(":") { "%02X".format(it) }

    /** _miplay_lan 实例名 = MAC 后 4 字节大写 hex */
    fun lanDeviceId(mac: ByteArray): String =
        mac.copyOfRange(2, 6).joinToString("") { "%02X".format(it) }

    /** _miplay_lan 的 SRV 目标主机名（真机为 miplay-<MAC 后 3 字节大写 hex>） */
    fun lanHostLabel(mac: ByteArray): String =
        "miplay-" + mac.copyOfRange(3, 6).joinToString("") { "%02X".format(it) }

    /** 5355 TXT：`appdata=<json>`，字段顺序与真机一致 */
    fun lanTxtRecords(mac: ByteArray, idHash: String): Map<String, String> {
        val stableId = (((mac[2].toInt() and 0xFF) shl 24) or
            ((mac[3].toInt() and 0xFF) shl 16) or
            ((mac[4].toInt() and 0xFF) shl 8) or
            (mac[5].toInt() and 0xFF)) and 0x7FFFFFFF
        val json = """{"supportLyra":true,"mac":"${macText(mac)}","ID":$stableId,""" +
            """"type":3,"idhash":"$idHash","extraAbility":0}"""
        return linkedMapOf("appdata" to json)
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
