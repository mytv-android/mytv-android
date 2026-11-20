package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import com.github.mytv.core.data.utils.Logger
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * 本机鉴权服务：把 provider 配置里的预制响应 `resp` 吐给引擎。
 *
 * 引擎的鉴权 URL 由 `setAuthUrl` 指到这里，来取时原样返回那段 JSON
 * （`user_id`/`peer_id`/`session_key`）。FongMi 是拿常驻的 `Server` 顺带吐这个，
 * 我们只为这一件事起一个最小回环服务。
 *
 * 只绑 127.0.0.1：这段响应里带着会话密钥，不能暴露到局域网。
 */
internal class TvbusAuthServer(private val response: String) {

    private val log = Logger.create("TvbusAuthServer")

    private var server: ServerSocket? = null
    private val clients = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "tvbus-auth").apply { isDaemon = true }
    }

    /** 起服务并返回鉴权地址；已在跑就复用，返回同一个地址 */
    @Synchronized
    fun start(): String {
        server?.let { return address(it) }
        val socket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        server = socket
        Thread({ acceptLoop(socket) }, "tvbus-auth-accept").apply { isDaemon = true }.start()
        val url = address(socket)
        log.i("鉴权服务就绪: $url")
        return url
    }

    private fun address(socket: ServerSocket): String = "http://127.0.0.1:${socket.localPort}$PATH"

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            try {
                clients.execute { serve(socket.accept()) }
            } catch (_: IOException) {
                return
            }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = 10_000
                readHeaders(BufferedInputStream(socket.getInputStream()))
                val body = response.toByteArray(Charsets.UTF_8)
                socket.getOutputStream().apply {
                    write(
                        (
                            "HTTP/1.1 200 OK\r\n" +
                                "Content-Type: application/json\r\n" +
                                "Content-Length: ${body.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(Charsets.US_ASCII),
                    )
                    write(body)
                    flush()
                }
            }
        } catch (_: IOException) {
            // 引擎探活断开是常态，不上报
        }
    }

    /** 读到请求头结束（空行）即返回，不管什么方法、什么路径都回同一段响应 */
    private fun readHeaders(input: BufferedInputStream) {
        var lineBreaks = 0
        while (lineBreaks < 2) {
            when (input.read()) {
                -1 -> return
                '\r'.code -> Unit
                '\n'.code -> lineBreaks++
                else -> lineBreaks = 0
            }
        }
    }

    private companion object {
        const val PATH = "/tvbus"
    }
}
