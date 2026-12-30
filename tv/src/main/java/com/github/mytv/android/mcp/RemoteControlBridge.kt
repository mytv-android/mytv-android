package com.github.mytv.android.mcp

import android.os.Handler
import android.os.Looper
import com.github.mytv.core.data.utils.Logger

/**
 * `:player` 进程内的远程控制入口。
 *
 * 播放页（MainContent）在组合期 attach 一个 handler，handler 闭包里持有
 * MainContentState / VideoPlayerState / 频道表与切源回调——这些都是 Compose 状态，
 * 只能在主线程读写，因此 [dispatch] 一律 post 到主线程执行。
 *
 * 与 [com.github.mytv.android.ui.utils.PlayerCommandBridge] 的分工：那边走 Activity Intent
 * 单向下发（AirPlay 的 rate/scrub），这边是 ContentProvider.call 的同步 RPC，要回包。
 */
object RemoteControlBridge {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val log = Logger.create("RemoteControlBridge")

    private var owner: Any? = null
    private var handler: ((RemoteRequest) -> RemoteResponse)? = null

    /** 冷启动命令：Activity 创建时播放页还没 attach，先寄存，等 attach 后消费 */
    @Volatile
    private var pendingCommand: String? = null

    fun attach(owner: Any, handler: (RemoteRequest) -> RemoteResponse) {
        this.owner = owner
        this.handler = handler
    }

    /**
     * 消费冷启动寄存的命令。由播放页在频道表就绪后调用：命令要落到换台上，
     * 提前执行只会拿到「频道表加载中」。
     */
    fun consumePendingCommand() {
        val raw = takePendingCommand() ?: return
        val handler = handler ?: run {
            // 还没 attach：放回去，等下一轮
            pendingCommand = raw
            return
        }
        runCatching {
            McpJson.decodeFromString(RemoteRequest.serializer(), raw)
        }.onSuccess { request ->
            runCatching { handler(request) }
                .onFailure { log.e("消费待处理远程命令失败: ${it.message}", it) }
        }.onFailure {
            log.e("待处理远程命令解析失败: ${it.message}", it)
        }
    }

    fun detach(owner: Any) {
        if (this.owner === owner) {
            this.owner = null
            this.handler = null
        }
    }

    /**
     * 同步执行：post 到主线程并阻塞等待结果（ContentProvider.call 跑在 binder 线程上，
     * 而播放状态只能在主线程读写）。已在主线程时直接执行，避免自己等自己。
     */
    fun dispatch(request: RemoteRequest, timeoutMs: Long = McpProtocol.COMMAND_TIMEOUT_MS): RemoteResponse {
        val handler = handler ?: return RemoteResponse(
            ok = false,
            error = "not_ready|播放页尚未就绪",
        )

        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { handler(request) }
                .getOrElse { RemoteResponse(ok = false, error = "internal|${it.message}") }
        }

        val latch = java.util.concurrent.CountDownLatch(1)
        val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
        var result: RemoteResponse? = null
        val posted = mainHandler.post {
            if (timedOut.get()) {
                // 调用方已超时放弃，不再迟到执行（尤其是换台/切源等写操作）
                latch.countDown()
                return@post
            }
            result = runCatching { handler(request) }
                .getOrElse { RemoteResponse(ok = false, error = "internal|${it.message}") }
            latch.countDown()
        }
        if (!posted) return RemoteResponse(ok = false, error = "not_ready|主线程不可用")
        if (!latch.await(timeoutMs.coerceAtMost(4_000L), java.util.concurrent.TimeUnit.MILLISECONDS)) {
            timedOut.set(true)
            // 主线程卡住（起播、解析大节目单）：交给调用方决定是否重试
            return RemoteResponse(ok = false, error = "busy|电视端忙，请稍后重试")
        }
        return result ?: RemoteResponse(ok = false, error = "internal|无结果")
    }

    /** 冷启动：PlayerActivity 从 Intent extra 读到命令后寄存 */
    fun setPendingCommand(raw: String?) {
        pendingCommand = raw?.takeIf { it.isNotBlank() }
    }

    fun takePendingCommand(): String? = pendingCommand.also { pendingCommand = null }
}
