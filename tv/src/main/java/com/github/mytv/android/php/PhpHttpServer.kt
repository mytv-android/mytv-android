package com.github.mytv.android.php

import android.util.Log
import kotlinx.serialization.Serializable
import com.github.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

@Serializable
private data class PhpServiceStateFile(
    val ready: Boolean,
    val address: List<String>? = null,
    val error: String? = null,
)

/**
 * 单个 PHP 服务的监听器：在服务端口上收 HTTP 请求，逐个交给 [PhpExecutor] 执行，
 * 把 runner 打印的原始 HTTP 响应字节直接回写。
 *
 * 说明：不用面板的 androidasync（其回调跑在共享 I/O 线程上，慢 PHP 请求会阻塞
 * 面板自身的 /api 流量）；这里手写 ServerSocket 循环，请求天然串行（解释器串行），
 * 访问日志追加到服务的 service.log，与脚本的 error_log 同文件。
 */
class PhpHttpServer(
    private val serviceId: String,
    private val port: Int,
    private val lanShare: Boolean,
) {
    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var thread: Thread? = null

    @Volatile
    var lastError: String? = null
        private set

    val isAlive: Boolean get() = thread?.isAlive == true

    /** 绑定端口并开始监听；失败返回 false（[lastError] 带原因） */
    fun start(): Boolean {
        val bindAddr = if (lanShare) "0.0.0.0" else "127.0.0.1"
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(bindAddr, port), 16)
            serverSocket = socket
            lastError = null
            thread = thread(name = "php-service-$serviceId", isDaemon = true) { acceptLoop(socket) }
            writeState(ready = true, bindAddr = bindAddr)
            true
        } catch (e: Exception) {
            lastError = e.message ?: "bind failed"
            writeState(ready = false, error = "端口 $port 无法监听：${e.message}")
            Log.e(TAG, "start($serviceId) failed on port $port: ${e.message}")
            false
        }
    }

    fun stop() {
        val socket = serverSocket
        serverSocket = null
        runCatching { socket?.close() }
        thread?.let { runCatching { it.join(3000) } }
        thread = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (true) {
            val client = try {
                socket.accept()
            } catch (e: Exception) {
                break // socket 被 stop() 关闭
            }
            try {
                handle(client)
            } catch (e: Exception) {
                Log.w(TAG, "handle($serviceId) failed: ${e.message}")
            } finally {
                runCatching { client.close() }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 30_000
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())

        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) {
            writeRaw(output, "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val method = parts[0].uppercase(Locale.US)
        val uri = parts[1]
        val query = uri.substringAfter('?', "")

        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }

        val contentLength = headers.entries
            .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
            ?.value?.toIntOrNull() ?: 0
        val body = readBody(input, contentLength)

        val remoteAddr = socket.inetAddress?.hostAddress ?: "127.0.0.1"
        val startedAt = System.currentTimeMillis()
        val result = PhpExecutor.executeRequest(
            serviceId = serviceId,
            method = method,
            uri = uri,
            query = query,
            headers = headers,
            body = body,
            serverPort = port,
            remoteAddr = remoteAddr,
        )
        val elapsed = System.currentTimeMillis() - startedAt

        val response: ByteArray
        val statusForLog: String
        if (result.ok) {
            response = result.output
            statusForLog = parseStatus(result.output)
        } else {
            val message = result.error ?: "PHP 执行失败"
            val bytes = message.toByteArray(Charsets.UTF_8)
            response = buildString {
                append("HTTP/1.1 502 Bad Gateway\r\n")
                append("Content-Type: text/plain; charset=utf-8\r\n")
                append("Content-Length: ${bytes.size}\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray() + bytes
            statusForLog = "502"
        }

        writeRaw(output, if (method == "HEAD") headOnly(response) else response)
        appendLog(remoteAddr, method, uri, statusForLog, elapsed)
    }

    private fun readLine(input: InputStream, max: Int = 8192): String? {
        val buffer = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buffer.isEmpty()) null else buffer.toString()
            if (b == '\n'.code) return buffer.toString().trimEnd('\r')
            if (buffer.length >= max) return buffer.toString()
            buffer.append(b.toChar())
        }
    }

    private fun readBody(input: InputStream, contentLength: Int): ByteArray {
        if (contentLength <= 0) return ByteArray(0)
        val size = contentLength.coerceAtMost(MAX_BODY_BYTES)
        val buffer = ByteArray(size)
        var read = 0
        while (read < size) {
            val n = input.read(buffer, read, size - read)
            if (n < 0) break
            read += n
        }
        return buffer.copyOf(read)
    }

    private fun writeRaw(output: BufferedOutputStream, bytes: ByteArray) {
        output.write(bytes)
        output.flush()
    }

    /** HEAD 请求只回响应头 */
    private fun headOnly(response: ByteArray): ByteArray {
        val sep = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        outer@ for (i in 0..(response.size - sep.size)) {
            for (j in sep.indices) {
                if (response[i + j] != sep[j]) continue@outer
            }
            return response.copyOfRange(0, i + sep.size)
        }
        return response
    }

    /** 从 "HTTP/1.1 200 OK" 提取状态码，仅用于访问日志 */
    private fun parseStatus(response: ByteArray): String {
        val firstLineEnd = response.indexOf(byteArrayOf('\r'.code.toByte())).takeIf { it > 0 } ?: return "-"
        val line = response.copyOfRange(0, firstLineEnd).decodeToString()
        return line.split(' ').getOrNull(1) ?: "-"
    }

    private fun ByteArray.indexOf(needle: ByteArray): Int {
        outer@ for (i in 0..(size - needle.size)) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun writeState(ready: Boolean, bindAddr: String? = null, error: String? = null) {
        runCatching {
            PhpRuntimeManager.ensureServiceDir(serviceId)
            val state = PhpServiceStateFile(
                ready = ready,
                address = bindAddr?.let { listOf(it, port.toString()) },
                error = error,
            )
            PhpRuntimeManager.serviceStateFile(serviceId)
                .writeText(Globals.json.encodeToString(PhpServiceStateFile.serializer(), state))
        }
    }

    private fun appendLog(remoteAddr: String, method: String, uri: String, status: String, elapsedMs: Long) {
        runCatching {
            val file = PhpRuntimeManager.serviceLogFile(serviceId)
            file.parentFile?.mkdirs()
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                val tail = file.readBytes().takeLast((MAX_LOG_BYTES / 2).toInt()).toByteArray()
                file.writeBytes(tail)
            }
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            file.appendText("$time $remoteAddr $method $uri -> $status (${elapsedMs}ms)\n")
        }
    }

    companion object {
        private const val TAG = "PhpHttpServer"
        private const val MAX_BODY_BYTES = 8 * 1024 * 1024
        private const val MAX_LOG_BYTES = 2L * 1024 * 1024
    }
}
