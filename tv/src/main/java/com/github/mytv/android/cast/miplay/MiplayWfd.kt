package com.github.mytv.android.cast.miplay

import com.github.mytv.android.cast.CastMirrorBus
import com.github.mytv.android.cast.WfdEsSink
import com.github.mytv.android.cast.WfdRtp
import com.github.mytv.android.cast.WfdTsDemux
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MiPlay 反向 WFD 接收：向手机给出的 `wfd://ip:port` 拨 3 条 TCP
 * （RTSP / 辅助 / 媒体），走完 RTSP 阶梯后从媒体连接收
 * `0x24 + 3 字节 BE 长度 + RTP(PT=33, MPEG-TS)`，解包后复用 [WfdTsDemux]
 * 直投 [CastMirrorBus]。
 *
 * 与 [com.github.mytv.android.cast.WfdSinkClient] 的区别：MiPlay 的媒体走独立
 * TCP 连接（RTP-over-TCP），不是 UDP；能力协商带视频格式。
 */
internal class MiplayWfd(
    private val host: String,
    private val port: Int,
    private val mirrorMode: Int,
    private val sourceAddress: String,
    private val onMirrorStart: () -> Unit,
    private val onMediaStarted: () -> Unit,
    private val onMediaActivity: () -> Unit,
    private val onEnd: () -> Unit,
) : WfdEsSink {

    private val log = Logger.create(TAG)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val finished = AtomicBoolean(false)
    private val demux = WfdTsDemux(this, log)

    @Volatile private var rtspSocket: Socket? = null
    @Volatile private var auxSocket: Socket? = null
    @Volatile private var mediaSocket: Socket? = null
    @Volatile private var active = false
    private var job: Job? = null
    private val mirrorStarted = AtomicBoolean(false)

    fun connect(): Boolean {
        if (active) return false
        active = true
        job = scope.launch {
            val connections = ArrayList<Socket>(3)
            try {
                repeat(3) {
                    val socket = Socket()
                    connections.add(socket)
                    socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                    socket.tcpNoDelay = true
                }
                rtspSocket = connections[0]
                auxSocket = connections[1].apply { runCatching { keepAlive = true } }
                mediaSocket = connections[2]
                log.i("MiPlay WFD 已连接 $host:$port（mirrorMode=$mirrorMode）")
                val mediaJob = launch { runMedia(connections[2]) }
                runRtsp(connections[0])
                mediaJob.cancel()
            } catch (t: Throwable) {
                if (scope.isActive) log.w("MiPlay WFD 会话异常: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                connections.forEach { runCatching { it.close() } }
                finish()
            }
        }
        return true
    }

    fun stop() {
        active = false
        runCatching { rtspSocket?.close() }
        runCatching { auxSocket?.close() }
        runCatching { mediaSocket?.close() }
        job?.cancel()
        job = null
        scope.cancel()
        finish()
    }

    private fun finish() {
        if (!finished.compareAndSet(false, true)) return
        active = false
        runCatching { rtspSocket?.close() }
        runCatching { auxSocket?.close() }
        runCatching { mediaSocket?.close() }
        rtspSocket = null
        auxSocket = null
        mediaSocket = null
        CastMirrorBus.onVideoStop()
        CastMirrorBus.onAudioStop()
        runCatching { onEnd() }
        log.i("MiPlay WFD 会话结束")
    }

    // ------------------------------------------------------------------
    // RTSP 阶梯
    // ------------------------------------------------------------------

    private fun runRtsp(socket: Socket) {
        socket.soTimeout = RTSP_READ_TIMEOUT_MS
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val decoder = RtspCodec.Decoder()
        val session = MiplayRtspSession(sourceAddress)
        val timeoutAt = System.currentTimeMillis() + HANDSHAKE_TIMEOUT_MS
        val buffer = ByteArray(16 * 1024)
        while (active && scope.isActive) {
            val read = try {
                input.read(buffer)
            } catch (_: SocketTimeoutException) {
                if (session.phase == MiplayRtspSession.Phase.READY) continue
                if (System.currentTimeMillis() > timeoutAt) {
                    log.w("MiPlay RTSP 握手超时（phase=${session.phase}）")
                    return
                }
                continue
            } catch (_: Exception) {
                return
            }
            if (read < 0) return
            val messages = try {
                decoder.feed(buffer, 0, read)
            } catch (e: Exception) {
                log.w("MiPlay RTSP 解析失败: ${e.message}")
                return
            }
            for (message in messages) {
                val transition = try {
                    session.process(message)
                } catch (e: Exception) {
                    log.w("MiPlay RTSP 处理失败: ${e.message}")
                    return
                }
                if (transition.writes.isNotEmpty()) {
                    try {
                        for (wire in transition.writes) output.write(wire)
                        output.flush()
                    } catch (_: Exception) {
                        return
                    }
                }
                log.i("MiPlay RTSP: ${message.startLine} -> ${transition.reason}")
                if (!transition.accepted) return
            }
        }
    }

    // ------------------------------------------------------------------
    // 媒体：RTP over TCP
    // ------------------------------------------------------------------

    private fun runMedia(socket: Socket) {
        socket.soTimeout = MEDIA_READ_TIMEOUT_MS
        val input = socket.getInputStream()
        val decoder = MediaFrameDecoder()
        val buffer = ByteArray(32 * 1024)
        var first = true
        while (active && scope.isActive) {
            val read = try {
                input.read(buffer)
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: Exception) {
                return
            }
            if (read < 0) return
            val frames = try {
                decoder.feed(buffer, 0, read)
            } catch (e: Exception) {
                log.w("MiPlay 媒体帧解析失败: ${e.message}")
                return
            }
            for (frame in frames) {
                onMediaActivity()
                val range = WfdRtp.payloadRange(frame, frame.size) ?: continue
                demux.feed(frame, range.first, range.second)
                if (first) {
                    first = false
                    runCatching { onMediaStarted() }
                }
            }
        }
    }

    /** `0x24 + 3 字节 BE 长度 + payload` 的媒体帧拆分 */
    private class MediaFrameDecoder {
        private var buffer = ByteArray(0)

        fun feed(data: ByteArray, off: Int, len: Int): List<ByteArray> {
            if (len <= 0) return emptyList()
            val merged = ByteArray(buffer.size + len)
            System.arraycopy(buffer, 0, merged, 0, buffer.size)
            System.arraycopy(data, off, merged, buffer.size, len)
            buffer = merged
            val frames = ArrayList<ByteArray>(2)
            var pos = 0
            while (buffer.size - pos >= 4) {
                if ((buffer[pos].toInt() and 0xFF) != 0x24) {
                    throw MiplayProtocolException("invalid media-frame magic")
                }
                val length = ((buffer[pos + 1].toInt() and 0xFF) shl 16) or
                    ((buffer[pos + 2].toInt() and 0xFF) shl 8) or
                    (buffer[pos + 3].toInt() and 0xFF)
                if (length <= 0) throw MiplayProtocolException("media payload is empty")
                val frameLength = 4 + length
                if (buffer.size - pos < frameLength) break
                frames.add(buffer.copyOfRange(pos + 4, pos + frameLength))
                pos += frameLength
            }
            buffer = if (pos == 0) buffer else buffer.copyOfRange(pos, buffer.size)
            return frames
        }
    }

    // ---- WfdEsSink ----

    override fun onVideoConfig(width: Int, height: Int, sps: ByteArray, pps: ByteArray) {
        log.i("MiPlay 视频参数就绪 ${width}x${height}")
        CastMirrorBus.onVideoStart(width, height, sps, pps, /* isH265 = */ false)
        launchMirrorPage()
    }

    override fun onVideoEs(data: ByteArray) {
        CastMirrorBus.onVideoData(data, 0L)
    }

    override fun onAudioAacConfig(sampleRate: Int, channels: Int, asc: ByteArray) {
        log.i("MiPlay AAC ${sampleRate}Hz ${channels}ch")
        CastMirrorBus.onAudioAacStart(sampleRate, channels, asc)
        launchMirrorPage()
    }

    private fun launchMirrorPage() {
        if (mirrorStarted.compareAndSet(false, true)) runCatching { onMirrorStart() }
    }

    override fun onAudioAacFrame(data: ByteArray) {
        CastMirrorBus.onAudioData(data, 0)
    }

    private companion object {
        const val TAG = "MiplayWfd"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val RTSP_READ_TIMEOUT_MS = 5_000
        const val MEDIA_READ_TIMEOUT_MS = 30_000
        const val HANDSHAKE_TIMEOUT_MS = 8_000
    }
}
