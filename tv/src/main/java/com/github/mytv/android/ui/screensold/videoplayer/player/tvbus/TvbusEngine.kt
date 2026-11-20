package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import android.content.Context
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** tvbus 源专用错误码，接在既有 100xx 段（10086–10098）之后 */
const val TVBUS_ERROR_CODE = 10099

/**
 * tvbus 引擎的进程内单例。
 *
 * 引擎从 broker 拿 peer 列表、P2P 换 block，最后在 `http://127.0.0.1:<port>/<chid>/index.m3u8`
 * 起一个本地 HLS 服务，所以对外只暴露"起播 → 拿到本地播放地址"这一件事，播放侧仍然走既有的
 * HLS/TS 路径，五个播放内核都不用改。
 *
 * 一个进程只持有一个引擎实例：本地 HLS 服务占着 8902，再 initialise 一个会撞端口。
 * 换一个 provider 的引擎只能重启应用（上游 FongMi 也是直接 `System.exit(0)`）。
 */
object TvbusEngine {

    private val log = Logger.create("TvbusEngine")

    /** 本地 HLS 服务端口，与官方 demo/FongMi 口径一致 */
    private const val PLAY_PORT = 8902

    /** 连接没有到 onPrepared 就放弃，避免换台后一直挂着 */
    private const val PREPARE_TIMEOUT_MS = 45_000L

    private val initMutex = Mutex()

    @Volatile private var core: TVCore? = null

    /** 当前引擎的来源：null = 内置公开 SDK 引擎，否则是 provider 的 `.so` 地址 */
    @Volatile private var loadedFrom: String? = null

    /** 一次起播对应一个等待中的 onPrepared/onStop */
    @Volatile private var pending: CompletableDeferred<String>? = null

    /** 引擎当前是否正播着一个频道；切回普通源时据此收尾，别让 P2P 在后台白拉 */
    @Volatile private var channelActive = false

    private var authServer: TvbusAuthServer? = null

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
     * 确保引擎就绪：按 [config] 取引擎 `.so`、装载、起主循环。已在运行时直接返回 true。
     *
     * @param config 订阅带的 provider 配置；为空用内置的公开 SDK 引擎
     * @throws TvbusEngineException 配置要换一个已加载的 provider 引擎
     */
    suspend fun ensureReady(config: TvbusCore?): Boolean = initMutex.withLock {
        val requested = config?.so
        core?.let {
            if (loadedFrom != requested) {
                throw TvbusEngineException(
                    "tvbus 引擎已加载另一个 provider 的（$loadedFrom），需要重启应用才能切换到 $requested",
                )
            }
            return@withLock true
        }

        val soFile = if (requested.isNullOrEmpty()) {
            // 公开 SDK 引擎：按 ABI 下载，缺失时自动补下并在此等待
            val state = NativeLibraryManager.downloadAndWait(NativeComponent.TVBUS, force = false)
            if (state !is ComponentState.Ready) {
                log.w("tvbus 引擎组件未就绪: $state")
                return@withLock false
            }
            NativeLibraryManager.installedFile(NativeComponent.TVBUS, "libtvcore.so")
        } else {
            TvbusEngineStore.obtain(requested)
        }

        withContext(Dispatchers.IO) {
            try {
                val instance = TVCore(soFile.absolutePath)
                applyConfig(instance, config)
                // FongMi 口径：init 的返回码不影响 run，run 必须调；start 也不必等 init 回来
                val initResult = instance.init(contextFor(config))
                log.i("engine init=$initResult from=${requested ?: "builtin"}")
                Thread({ instance.run() }, "tvbus-engine").apply { isDaemon = true }.start()
                core = instance
                loadedFrom = requested
                true
            } catch (e: TvbusEngineException) {
                throw e
            } catch (e: Throwable) {
                log.w("tvbus 引擎初始化失败: ${e.message}", e)
                false
            }
        }
    }

    /**
     * 把 provider 配置下到引擎上。
     *
     * `setAuthUrl`/`setUsername`/`setPassword`/`setMKBroker`/`setDomainSuffix`/`setOption`
     * 只有 provider 引擎才有（公开 SDK 把这几个 JNI 方法砍了），所以逐个包在
     * [applyOptional] 里：缺方法只记日志，不让整条起播链路崩掉。
     */
    private fun applyConfig(instance: TVCore, config: TvbusCore?) {
        instance.setServPort(0)
        instance.setPlayPort(PLAY_PORT)
        instance.setRunningMode(1)
        if (config == null) return

        config.authResp?.takeIf { it.isNotBlank() }?.let { resp ->
            val server = (authServer ?: TvbusAuthServer(resp).also { authServer = it })
            applyOptional(instance, "setAuthUrl") { it.setAuthUrl(server.start()) }
        } ?: config.authUrl?.takeIf { it.isNotBlank() }?.let { url ->
            applyOptional(instance, "setAuthUrl") { it.setAuthUrl(url) }
        }
        config.name?.takeIf { it.isNotBlank() }?.let { name ->
            applyOptional(instance, "setUsername") { it.setUsername(name) }
        }
        config.pass?.takeIf { it.isNotBlank() }?.let { pass ->
            applyOptional(instance, "setPassword") { it.setPassword(pass) }
        }
        config.broker?.takeIf { it.isNotBlank() }?.let { broker ->
            applyOptional(instance, "setMKBroker") { it.setMKBroker(broker) }
        }
        config.domain?.takeIf { it.isNotBlank() }?.let { domain ->
            applyOptional(instance, "setDomainSuffix") { it.setDomainSuffix(domain) }
        }
        config.options.forEach { (key, value) ->
            applyOptional(instance, "setOption($key)") { it.setOption(key, value) }
        }
    }

    /** provider 引擎才有的 setter；公开 SDK 缺这个方法时只记日志 */
    private fun applyOptional(instance: TVCore, name: String, block: (TVCore) -> Unit) {
        try {
            block(instance)
        } catch (e: Throwable) {
            log.w("引擎不支持 $name（${e.javaClass.simpleName}），跳过")
        }
    }

    /** 需要伪装身份时包一层 Context，其余照旧用 Application */
    private fun contextFor(config: TvbusCore?): Context {
        val pkg = config?.pkg?.takeIf { it.isNotBlank() } ?: return Globals.context
        val sign = config.sign?.takeIf { it.isNotBlank() } ?: return Globals.context
        val der = try {
            sign.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        } catch (e: Exception) {
            log.w("sign 不是合法的 hex：${e.message}")
            return Globals.context
        }
        return TvbusContext(Globals.context, pkg, der)
    }

    /**
     * 起播一个频道，挂起直到引擎给出本地播放地址。
     *
     * @return 本地 HLS（或 http-mpegts）地址，直接喂播放器
     * @throws TvbusEngineException 引擎报错、超时或未初始化
     */
    suspend fun play(address: String, config: TvbusCore? = null, accessCode: String? = null): String {
        ensureReady(config)
        val instance = core ?: throw TvbusEngineException("引擎未初始化")
        // 先收掉上一个频道再校验新地址：地址不合法时也不该让 P2P 在后台白拉
        stopChannel()
        // 前置校验：本机 broker 源、需要原 App 鉴权的源，直接给可读错误，
        // 不必等引擎跑完 45 秒超时。broker 与频道路径仍由引擎自己解析。
        TvbusAddress.route(address)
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
        val json = Json.parseToJsonElement(result).jsonObject
        json.string("hls") ?: json.string("http")
    } catch (e: Exception) {
        log.w("onPrepared 解析失败: ${e.message}")
        null
    }

    private fun String.parseErrno(): String = try {
        Json.parseToJsonElement(this).jsonObject.string("errno") ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }
}

class TvbusEngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
