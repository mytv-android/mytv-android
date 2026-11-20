package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.URI
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * tvbus 地址解码。
 *
 * `tvbus://` 是对外分享用的编码地址，Base58 + DES/ECB 解开后是引擎真正的寻址串
 * `sop://<broker主机>:<端口>/<频道号>`。算法与 buhanzhe/NativeWasmTv 的
 * TvbusAddress.java 一致，已用 4 组 golden vector 逐字节验证（详见
 * tvbus-source-research-2026-11-20.md 第 2 节）。
 *
 * DES key 只由密文自带的 4 字节推导，防的是肉眼直读，不是加密。
 */
object TvbusAddress {

    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    /** 取 seed 的位置，每取一个就从缓冲里删掉该字节，后续位置因此左移 */
    private val SEED_POSITIONS = intArrayOf(2, 3, 6, 8)

    /** key 的写入位置，与 [SEED_POSITIONS] 逆序对应 */
    private val KEY_TARGETS = intArrayOf(6, 4, 2, 0)

    /** tvbus 引擎能认的地址：编码的 tvbus://，或已解开的 sop:// 明文 */
    fun matches(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase()
        return lower.startsWith("tvbus://") || lower.startsWith("sop://")
    }

    /**
     * 解出 `sop://` 寻址串；传入的本来就是 `sop://` 时原样返回。
     *
     * @throws TvbusAddressException 地址不是合法的 tvbus 编码
     */
    fun decode(url: String): String {
        val text = url.trim()
        if (!text.regionMatches(0, "tvbus://", 0, 8, ignoreCase = true)) return text
        val payload = text.substring(8)
        if (payload.isEmpty() || payload.length > 4096) throw TvbusAddressException("地址长度无效")
        return try {
            decodePayload(payload)
        } catch (e: TvbusAddressException) {
            throw e
        } catch (e: Exception) {
            throw TvbusAddressException("地址解析失败", e)
        }
    }

    /** broker 基础地址 + 频道路径，供引擎起播用 */
    data class Route(val broker: String, val path: String)

    /**
     * 把地址解析成引擎要的 broker 与频道路径。
     *
     * 本机 broker（`sop://127.0.0.1:<port>/...`）是原 App 在自己设备上跑的服务，
     * 脱离原 App 无法使用，直接给出可读的错误而不是换一个来路不明的 broker 重试。
     */
    fun route(url: String, providedBroker: String? = null): Route {
        val decoded = decode(url)
        val uri = try {
            URI(decoded)
        } catch (e: Exception) {
            throw TvbusAddressException("地址不是合法的 sop:// 寻址串", e)
        }
        if (!"sop".equals(uri.scheme, ignoreCase = true) || uri.host.isNullOrEmpty() ||
            uri.rawUserInfo != null || uri.fragment != null || uri.port > 65535
        ) {
            throw TvbusAddressException("地址缺少 broker 主机")
        }
        val host = uri.host
        val path = uri.rawPath
        if (path.isNullOrEmpty()) throw TvbusAddressException("地址缺少频道号")
        // 路径里出现 @ 说明原 App 在本地做了鉴权替换，缺了那一步播不了
        if (path.lastIndexOf('@') > path.lastIndexOf('/')) {
            throw TvbusAddressException("该源需要原应用的本机鉴权环境")
        }
        if (isLoopback(host)) {
            throw TvbusAddressException("该源依赖原应用在本机运行的 broker 服务，无法直接播放")
        }
        val provided = providedBroker?.trim().orEmpty()
        val broker = provided.ifEmpty { buildBrokerUrl(host, uri.port) }
        val fullPath = path + (uri.rawQuery?.let { "?$it" } ?: "")
        return Route(broker, fullPath)
    }

    private fun isLoopback(host: String): Boolean =
        host.equals("localhost", ignoreCase = true) || host == "::1" ||
            host == "[::1]" || host.matches(Regex("127\\.[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}"))

    private fun buildBrokerUrl(host: String, port: Int): String {
        // 端口 443 走 https，其余走 http；与引擎/中继的口径一致。URI 没写端口时（-1）按 80
        val effectivePort = if (port in 0..65535) port else 80
        val scheme = if (effectivePort == 443) "https" else "http"
        val hostPart = if (host.contains(':')) "[$host]" else host
        return URI(scheme, null, hostPart, effectivePort, null, null, null).toString()
    }

    private fun base58Decode(text: String): ByteArray {
        var number = BigInteger.ZERO
        for (ch in text) {
            val digit = ALPHABET.indexOf(ch)
            if (digit < 0) throw TvbusAddressException("地址编码无效")
            number = number.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(digit.toLong()))
        }
        val bytes = if (number.signum() == 0) ByteArray(0) else number.toByteArray()
        // BigInteger.toByteArray 是带符号最小表示，正值可能多一个前导 0x00
        val magnitude =
            if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
        var leading = 0
        while (leading < text.length && text[leading] == '1') leading++
        val raw = ByteArray(leading + magnitude.size)
        magnitude.copyInto(raw, leading)
        return raw
    }

    private fun decodePayload(payload: String): String {
        var raw = base58Decode(payload)
        if (raw.size <= 7) throw TvbusAddressException("地址过短")
        // 去掉长度前缀后密文必须是 8 的倍数；不是就再砍一个字节
        if ((raw.size - 4) % 8 != 0) raw = raw.copyOfRange(1, raw.size)

        val seed = ByteArray(SEED_POSITIONS.size)
        for (i in SEED_POSITIONS.indices) {
            val position = SEED_POSITIONS[i]
            seed[i] = raw[position]
            raw = raw.copyOfRange(0, position) + raw.copyOfRange(position + 1, raw.size)
        }
        if (raw.isEmpty() || raw.size % 8 != 0) throw TvbusAddressException("地址块长度无效")

        val key = ByteArray(8)
        for (i in KEY_TARGETS.indices) {
            val hex = String.format(Locale.US, "%02x", seed[i].toInt() and 0xFF)
            val target = KEY_TARGETS[i]
            // 十六进制字符半字节交换后当 key 字节
            key[target] = hex[1].code.toByte()
            key[target + 1] = hex[0].code.toByte()
        }

        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "DES"))
        val plain = ByteArrayOutputStream(raw.size)
        var offset = 0
        while (offset < raw.size) {
            val block = cipher.doFinal(raw, offset, 8)
            var length = 0
            while (length < block.size && block[length] != 0.toByte()) length++
            plain.write(block, 0, length)
            offset += 8
        }
        val result = String(plain.toByteArray(), Charsets.UTF_8)
        if (!result.startsWith("sop://")) throw TvbusAddressException("地址内容无效")
        return result
    }
}

class TvbusAddressException(message: String, cause: Throwable? = null) : Exception(message, cause)
