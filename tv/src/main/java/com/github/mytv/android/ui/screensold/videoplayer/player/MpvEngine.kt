package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import com.github.mytv.core.data.utils.Logger
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * libmpv 原生会话的进程级所有者。
 *
 * libmpv 只有一个全局句柄（native 侧 `g_mpv`，重复 create 会 abort 进程），
 * 所以句柄的所有权必须跟着进程走，而不是跟着 [MpvVideoPlayer] 实例走。
 * 把所有权放在实例上会派生出一整套协议：新实例要等旧实例让出句柄、销毁要
 * 排队等锁、等不到就超时放弃——而这些问题的根源只是「谁该拥有那个句柄」。
 *
 * 现在实例只是订阅方：[MpvVideoPlayer.initialize] 确保会话就绪，
 * [MpvVideoPlayer.release] 结束自己的会话。会话在进程内复用，实例之间
 * 互不等待。
 */
internal object MpvEngine {

    private val logger = Logger.create("MpvEngine")

    /** 串行化 create/init 与 destroy，保证两次 native 调用不会交错。 */
    private val mutex = Mutex()

    /** 原生句柄是否已创建并初始化完成。 */
    @Volatile
    var initialized = false
        private set

    /** 上次初始化时下发的选项签名；为空表示句柄尚未创建。 */
    private var appliedSignature: String? = null

    /**
     * 当前会话的属主。实例释放时只有属主匹配才停播，避免旧实例的异步 stop
     * 落在新实例已经 loadfile 之后，把新播放停掉。
     */
    @Volatile
    private var owner: Any? = null

    /** 声明某个实例开始使用会话；上一个属主随之失效。 */
    fun claim(instance: Any) {
        owner = instance
    }

    /**
     * 确保会话存在并完成初始化。
     *
     * mpv 只接受初始化前的选项，所以句柄创建时下发的那批配置是固定的。签名变化
     * （用户改了缓存、软解、探测等设置）时必须重建句柄，否则新设置永远不生效。
     *
     * @param signature 影响初始化选项的配置指纹
     * @param applyOptions 仅在真正创建句柄时调用
     * @return 是否可用
     */
    suspend fun ensureStarted(
        appContext: Context,
        signature: String,
        applyOptions: () -> Unit,
    ): Boolean {
        if (initialized && appliedSignature == signature) return true
        return mutex.withLock {
            if (initialized && appliedSignature == signature) return@withLock true
            if (initialized) {
                logger.i("MPV 初始化配置已变化，重建原生会话")
                runCatching { MPVLib.detachSurface() }
                runCatching { MPVLib.destroy() }
                initialized = false
            }
            runCatching {
                MPVLib.create(appContext.applicationContext)
                applyOptions()
                MPVLib.init()
            }.onFailure {
                logger.e("MPV 原生会话初始化失败: ${it.message}", it)
                runCatching { MPVLib.destroy() }
                appliedSignature = null
                return@withLock false
            }
            initialized = true
            appliedSignature = signature
            logger.i("MPV 原生会话就绪")
            true
        }
    }

    /**
     * 结束 [instance] 的会话：停止播放并解绑 Surface，但不销毁句柄。
     *
     * 句柄留给下一个实例复用，所以这里既不会失败，也不需要等任何人。
     * 只有仍持有会话的实例才有权停播——否则旧实例晚到的清理会把新实例的播放停掉。
     */
    suspend fun stopSession(instance: Any) {
        if (!initialized) return
        mutex.withLock {
            if (owner !== instance) return@withLock
            owner = null
            runCatching { MPVLib.command(arrayOf("stop")) }
            runCatching { MPVLib.command(arrayOf("playlist-clear")) }
            runCatching { MPVLib.detachSurface() }
        }
    }
}
