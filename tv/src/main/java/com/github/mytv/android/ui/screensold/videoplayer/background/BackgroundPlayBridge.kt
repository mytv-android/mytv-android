package com.github.mytv.android.ui.screensold.videoplayer.background

import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.utils.Configs

/**
 * 后台播放桥接：把 Compose 作用域内的 [MainContentState] 暴露给同进程（`:player`）的
 * [com.github.mytv.android.BackgroundPlayService] 与播放页 Activity。
 *
 * 只持有 [MainContentState] 一个引用：它由 `remember{}` 无 key 创建，整个 composition 期间稳定；
 * 而 `videoPlayerState` 会在切换播放内核/网页源时被替换，因此一律读穿 `state.videoPlayerState`，不缓存。
 *
 * 所有访问均在主线程。
 */
object BackgroundPlayBridge {
    private var state: MainContentState? = null

    /** 服务注册的状态失效回调，用于驱动 MediaSession 与通知刷新 */
    var onInvalidate: (() -> Unit)? = null

    fun attach(value: MainContentState) {
        state = value
        onInvalidate?.invoke()
    }

    fun detach(value: MainContentState) {
        if (state === value) state = null
    }

    /** 状态变化时由 Compose 侧调用 */
    fun invalidate() {
        onInvalidate?.invoke()
    }

    val isPlaying get() = state?.videoPlayerState?.isPlaying == true

    val isBuffering get() = state?.videoPlayerState?.isBuffering == true

    val channelName get() = state?.currentChannel?.name.orEmpty()

    val programmeTitle get() = state?.currentEpgProgramme?.title

    val logoUrl: String?
        get() {
            val channel = state?.currentChannel ?: return null
            return if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
                Configs.resolveChannelLogoUrl(channel.standardName)
            } else Configs.loadableChannelLogo(channel.logo)
        }

    /** 走 VideoPlayerState 而非 instance，以便正确维护 userPaused（通知里暂停后回前台不应自动续播） */
    fun play() {
        state?.videoPlayerState?.play()
    }

    fun pause() {
        state?.videoPlayerState?.pause()
    }

    /** 画中画关闭等生命周期暂停：不修改用户暂停意图，回前台仍按原意图续播。 */
    fun pauseForLifecycle() {
        state?.videoPlayerState?.pauseForLifecycle()
    }

    fun next() {
        state?.changeCurrentChannelToNext()
    }

    fun prev() {
        state?.changeCurrentChannelToPrev()
    }
}
