package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.tvbus.engine.Listener
import com.tvbus.engine.TVCore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** tvbus 源专用错误码，接在既有 100xx 段（10086–10098）之后 */
const val TVBUS_ERROR_CODE = 10099

/**
 * tvbus 引擎的进程内单例。
 *
 * 引擎从 broker 拿 peer 列表、P2P 换 block，最后在 `http://127.0.0.1:<port>/<chid>/index.m3u8`
 * 起一个本地 HLS 服务，所以对外只暴露"起播 → 拿到本地播放地址"这一件事，播放侧仍然走既有的
 * HLS/TS 路径，五个播放内核都不用改。
 */
object TvbusEngine {

    private val log = Logger.create("TvbusEngine")

    /** 本地 HLS 服务端口，与官方 demo/FongMi 口径一致 */
    private const val PLAY_PORT = 8902

    /** 连接没有到 onPrepared 就放弃，避免换台后一直挂着 */
    private const val PREPARE_TIMEOUT_MS = 45_000L

    private val initMutex = Mutex()

    @Volatile private var core: TVCore? = null

    /** 一次起播对应一个等待中的 onPrepared/onStop */
    @Volatile private var pending: CompletableDeferred<String>? = null

    /** 引擎当前是否正播着一个频道；切回普通源时据此收尾，别让 P2P 在后台白拉 */
    @Volatile private var channelActive = false

    private val listener = object : Listener {
        override fun onInited(result: String) {
            log.i("onInited $result")
        }

        override fun onStart(result: String) {
            log.i("onStart $result")
        }

        override fun onPrepared(result: String) {
            val url = parsePrepared(result)
            if (url == null) {
                log.w("onPrepared 没有可用的播放地址: $result")
                pending?.completeExceptionally(TvbusEngineException("引擎未给出播放地址"))
                return
            }
            log.i("onPrepared $url")
            pending?.complete(url)
        }

        override fun onInfo(result: String) {
            // buffer/download_rate 只在日志里留一份，UI 不额外加行
            log.i("onInfo $result")
        }

        override fun onStop(result: String) {
            val errno = result.parseErrno()
            log.w("onStop errno=$errno $result")
            pending?.completeExceptionally(TvbusEngineException("引擎停止：errno=$errno"))
        }

        override fun onQuit(result: String) {
            log.i("onQuit $result")
        }
    }

    val isChannelActive: Boolean get() = channelActive

    /**
     * 下载引擎、装载 .so 并起引擎主循环。已在运行时直接返回 true。
     * 组件缺失会自动补下并在这里等完，调用方不需要自己接"组件就绪重试"。
     *
     * System.load 与引擎 init 都压到 IO：调用方是各内核的起播协程，不保证不在主线程。
     */
    suspend fun ensureReady(): Boolean = initMutex.withLock {
        core?.let { return@withLock true }
        val state = NativeLibraryManager.downloadAndWait(NativeComponent.TVBUS, force = false)
        if (state !is ComponentState.Ready) {
            log.w("tvbus 引擎组件未就绪: $state")
            return@withLock false
        }
        withContext(Dispatchers.IO) {
            try {
                val soFile = NativeLibraryManager.installedFile(NativeComponent.TVBUS, "libtvcore.so")
                val instance = TVCore(soFile.absolutePath)
                instance.setServPort(0)
                instance.setPlayPort(PLAY_PORT)
                instance.setRunningMode(1)
                instance.setListener(listener)
                // FongMi 口径：init 的返回码不影响 run，run 必须调；start 也不必等 init 回来
                val initResult = instance.init(Globals.context)
                log.i("engine init=$initResult")
                Thread({ instance.run() }, "tvbus-engine").apply { isDaemon = true }.start()
                core = instance
                true
            } catch (e: Throwable) {
                log.w("tvbus 引擎初始化失败: ${e.message}", e)
                false
            }
        }
    }

    /**
     * 起播一个频道，挂起直到引擎给出本地播放地址。
     *
     * @return 本地 HLS（或 http-mpegts）地址，直接喂播放器
     * @throws TvbusEngineException 引擎报错、超时或未初始化
     */
    suspend fun play(address: String, accessCode: String? = null): String {
        val instance = core ?: throw TvbusEngineException("引擎未初始化")
        // 前置校验：本机 broker 源、需要原 App 鉴权的源，直接给可读错误，
        // 不必等引擎跑完 45 秒超时。broker 与频道路径仍由引擎自己解析。
        TvbusAddress.route(address)
        stopChannel()
        val deferred = CompletableDeferred<String>()
        pending = deferred
        channelActive = true
        withContext(Dispatchers.IO) {
            if (accessCode.isNullOrEmpty()) instance.start(address) else instance.start(address, accessCode)
        }
        return try {
            withTimeout(PREPARE_TIMEOUT_MS) { deferred.await() }
        } catch (e: Throwable) {
            // 超时/取消都要把等待位清掉，否则下一个频道的回调会补进这一个 deferred
            channelActive = false
            pending = null
            deferred.cancel()
            throw e
        } finally {
            if (pending === deferred) pending = null
        }
    }

    /**
     * 停止当前频道；换源（含切回普通源）/停止播放时调用。
     *
     * 引擎本身按进程生命周期留着：本地 HLS 服务占着 8902，重新 initialise 会撞端口，
     * 而 run() 是个啥都不干的常驻线程，留着比反复重建便宜。
     */
    fun stopChannel() {
        channelActive = false
        val deferred = pending
        pending = null
        deferred?.cancel()
        runCatching { core?.stop() }
            .onFailure { log.w("tvbus stop 失败: ${it.message}") }
    }

    /** onPrepared 优先取 hls，退化到 http（http-mpegts），五个播放内核都能直接吃 */
    private fun parsePrepared(result: String): String? = try {
        val json = JSONObject(result)
        json.optString("hls").ifEmpty { null } ?: json.optString("http").ifEmpty { null }
    } catch (e: Exception) {
        log.w("onPrepared 解析失败: ${e.message}")
        null
    }

    private fun String.parseErrno(): String = try {
        JSONObject(this).optString("errno", "unknown")
    } catch (_: Exception) {
        "unknown"
    }
}

class TvbusEngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
