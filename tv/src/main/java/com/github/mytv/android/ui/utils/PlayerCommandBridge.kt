package com.github.mytv.android.ui.utils

/**
 * 播放器页命令入口（同进程，attach/dispatch 形态对照 [PlayerMediaKeyBridge]）：
 * PlayerActivity.onNewIntent 收到的跨进程命令（AirPlay 视频推送的 scrub/rate，见
 * PlayerActivity.EXTRA_AIRPLAY_COMMAND，随 Activity Intent 信道下发——同
 * EXTRA_PENDING_PLAYBACK_PROGRAMME 的跨进程先例）转给播放页注册的处理器执行。
 */
sealed interface PlayerCommand {
    data object Pause : PlayerCommand
    data object Play : PlayerCommand
    data class SeekTo(val positionMs: Long) : PlayerCommand

    companion object {
        /**
         * 线格式（CastReceiverService 生成）：`rate:0` 暂停、`rate:1` 播放
         * （uxplay on_video_rate 同款语义）、`scrub:<秒>` 跳转。
         */
        fun fromWire(raw: String): PlayerCommand? {
            val kind = raw.substringBefore(':', "")
            val value = raw.substringAfter(':', "")
            return when (kind) {
                "rate" -> when (value) {
                    "0" -> Pause
                    "1" -> Play
                    else -> null
                }
                "scrub" -> value.toFloatOrNull()?.let { SeekTo((it * 1000).toLong()) }
                else -> null
            }
        }
    }
}

object PlayerCommandBridge {
    private var owner: Any? = null
    private var handler: ((PlayerCommand) -> Boolean)? = null

    fun attach(owner: Any, handler: (PlayerCommand) -> Boolean) {
        this.owner = owner
        this.handler = handler
    }

    fun detach(owner: Any) {
        if (this.owner === owner) {
            this.owner = null
            this.handler = null
        }
    }

    /**
     * 派发命令到播放页；返回是否被处理。播放页未就绪（未 attach）返回 false，
     * 调用方忽略即可（无活跃播放会话时同样走不到这里）。
     */
    fun dispatch(command: PlayerCommand): Boolean = handler?.invoke(command) == true
}
