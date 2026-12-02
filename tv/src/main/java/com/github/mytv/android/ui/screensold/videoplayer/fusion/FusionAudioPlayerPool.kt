package com.github.mytv.android.ui.screensold.videoplayer.fusion

import android.content.Context
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer
import kotlinx.coroutines.CoroutineScope

/**
 * 声音一路的 Media3 播放器：播放页里只建一个，跨融合会话复用。
 *
 * 销毁一个解过视频的播放器实例会漏掉它的视频解码输出缓冲（1080p 约 12 MB gralloc，永不回收），
 * 而校准页对照窗会让声音一路解视频。所以换台、换融合频道、离开融合频道时会话只把它交还
 * （停播、摘订阅、关回视频轨），播放页销毁（MainContentState 被丢弃）时才 [release] 一次。
 * 退回的 IJK / FS / MPV / VLC 起播就不解视频，不进池，按会话释放。
 */
class FusionAudioPlayerPool(context: Context, coroutineScope: CoroutineScope) {
    private val slot = ReusableSlot(
        create = {
            VideoPlayerState(Media3VideoPlayer(context, coroutineScope, fusionAudio = true), coroutineScope)
                .also { it.initialize() }
        },
        reset = ::resetForReuse,
        destroy = VideoPlayerState::release,
    )

    /** 借出：已 initialize，没在播、没挂画面、没有订阅；会话自己设标志、挂同步监听 */
    fun acquire(): VideoPlayerState = slot.acquire()

    /** 交还：调用前会话先摘掉自己挂的同步监听 */
    fun recycle(state: VideoPlayerState) = slot.recycle(state)

    /** 播放页销毁时调用一次 */
    fun release() = slot.release()

    /** 清成刚建好的样子，下一个会话拿到的是干净实例 */
    private fun resetForReuse(state: VideoPlayerState) {
        val player = state.instance
        player.setPcmTap(null)
        state.stop()
        // 校准页对照窗挂过的画面、打开过的视频轨；用户在音轨面板里选过的音轨
        state.clearVideoView()
        (player as? Media3VideoPlayer)?.resetFusionAudioTracks()
        // 识别字幕不再交给哪个画面一路；识别本身每次加载按当前设置起（stop 已停掉这一轮的）
        player.asrTextSink = null
        player.pcmTapArmed = false
        player.audioOnly = false
        state.applyConfiguredVolume()
    }
}

/**
 * 只放一个实例的复用槽：同一时间只借给一个使用方。还没还又来借（换台时旧会话没先释放）就临时另建一个、
 * 还时直接销毁，两个使用方不共用一个实例；[release] 之后借出的也都是临时的。
 */
internal class ReusableSlot<T : Any>(
    private val create: () -> T,
    private val reset: (T) -> Unit,
    private val destroy: (T) -> Unit,
) {
    private var pooled: T? = null
    private var lent = false
    private var released = false

    fun acquire(): T {
        if (released || lent) return create()
        lent = true
        return pooled ?: create().also { pooled = it }
    }

    fun recycle(item: T) {
        if (item !== pooled) {
            destroy(item)
            return
        }
        lent = false
        reset(item)
    }

    fun release() {
        if (released) return
        released = true
        val item = pooled ?: return
        pooled = null
        // 还借着的那个等交还时销毁（那时它已不是 pooled）
        if (!lent) destroy(item)
    }
}
