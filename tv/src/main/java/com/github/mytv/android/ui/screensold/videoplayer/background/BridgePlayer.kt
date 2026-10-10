package com.github.mytv.android.ui.screensold.videoplayer.background

import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * 把 [BackgroundPlayBridge]（即真实的三内核播放器）包装成 media3 的 [Player]，
 * 仅用于驱动 [androidx.media3.session.MediaSession] —— 锁屏 / 系统媒体面板 / 蓝牙按键。
 *
 * 它不持有任何真实播放器资源，本身无需释放；真实播放器由 PlayerActivity 侧管理。
 */
@OptIn(UnstableApi::class)
class BridgePlayer : SimpleBasePlayer(Looper.getMainLooper()) {

    /** 桥接状态变化后调用，触发 [getState] 重新求值 */
    fun onBridgeChanged() {
        invalidateState()
    }

    override fun getState(): SimpleBasePlayer.State {
        val metadata = MediaMetadata.Builder()
            .setTitle(BackgroundPlayBridge.channelName)
            .setArtist(BackgroundPlayBridge.programmeTitle)
            .setArtworkUri(BackgroundPlayBridge.logoUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build()

        val item = SimpleBasePlayer.MediaItemData.Builder(MEDIA_ITEM_UID)
            .setMediaItem(
                MediaItem.Builder()
                    .setMediaId(MEDIA_ITEM_UID)
                    .setMediaMetadata(metadata)
                    .build()
            )
            .setMediaMetadata(metadata)
            // 直播语义：非 null 的 liveConfiguration 让 Window.isLive() 为 true，
            // 系统面板据此不显示进度条
            .setLiveConfiguration(MediaItem.LiveConfiguration.UNSET)
            .setIsSeekable(false)
            .setIsDynamic(true)
            .setDurationUs(C.TIME_UNSET)
            .build()

        return SimpleBasePlayer.State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlayWhenReady(
                BackgroundPlayBridge.isPlaying,
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
            // 不可为 STATE_IDLE：否则通知不显示
            .setPlaybackState(
                if (BackgroundPlayBridge.isBuffering) Player.STATE_BUFFERING else Player.STATE_READY
            )
            // 单曲列表 + REPEAT_MODE_ALL 才能让「上/下一个」抵达 handleSeek，
            // 否则 BasePlayer.getNextMediaItemIndex() 返回 INDEX_UNSET，点击被静默丢弃
            .setRepeatMode(Player.REPEAT_MODE_ALL)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(0L)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) BackgroundPlayBridge.play() else BackgroundPlayBridge.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        // 列表恒为 1 项，index 无意义，靠 seekCommand 区分方向
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> BackgroundPlayBridge.next()

            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> BackgroundPlayBridge.prev()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        BackgroundPlayBridge.pause()
        return Futures.immediateVoidFuture()
    }

    companion object {
        private const val MEDIA_ITEM_UID = "mytv-live"

        private val COMMANDS = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                // 缺少 COMMAND_GET_TIMELINE 会让 controller 侧 timeline 被过滤成空 → 通知不显示
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                // 缺少 COMMAND_GET_METADATA 则标题/台标不显示
                Player.COMMAND_GET_METADATA,
            )
            .build()
    }
}
