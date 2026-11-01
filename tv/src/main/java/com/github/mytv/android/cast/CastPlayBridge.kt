package com.github.mytv.android.cast

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 投屏推送（DLNA / Google Cast / AirPlay 视频）到播放页的交接通道（:player 进程内）。
 *
 * [CastReceiverService] 在主进程把 URL 随 PlayerActivity Intent 传入（EXTRA_CAST_PLAY_*），
 * PlayerActivity 取出后写到这里，播放页 MainContent 消费并切台。不走 SP：跨进程 SP 缓存与
 * Activity 重建存在时序竞争，重建时读到的上次播放可能还是旧频道，推流会被旧频道顶掉。
 */
object CastPlayBridge {

    data class Request(val url: String, val title: String)

    /** 待播放的投屏推送；null 表示没有。Compose 可直接读取以触发重组 */
    var request: Request? by mutableStateOf(null)
        private set

    fun request(url: String, title: String) {
        request = Request(url, title)
    }

    fun consume() {
        request = null
    }
}
