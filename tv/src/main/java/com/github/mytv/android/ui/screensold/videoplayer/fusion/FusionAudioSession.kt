package com.github.mytv.android.ui.screensold.videoplayer.fusion

import android.content.Context
import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState.SyncEvent
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackCoordinator.Side
import com.github.mytv.android.ui.screensold.videoplayer.player.FsVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.IjkVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.MpvVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.VLCVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionSource
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.utils.Loggable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 一个融合频道的声音一路，连同两路的协调：画面一路就是播放页现有的 [VideoPlayerState]
 * （静音、内核关音频直通），声音一路是这里另开的播放器（默认 Media3，关视频轨、不挂 Surface）。
 * 声音一路的 Media3 从 [FusionAudioPlayerPool] 借、用完交还，不销毁；退回的内核起播就只放声音，按会话释放。
 *
 * 声音一路从钉住的线路开始；Media3 播不出时用这条线路原本的内核（解码配置 / 它那一组的分组参数 DE / 全局）
 * 再试一次，再不行换下一条（跳过画面在用的地址）；全部失败退回画面源原声（画面一路取消静音，不用重开）。
 * 起播的线路套上它自己那一组的线路级分组参数（不是画面一路的）。
 * 换台、换线、退出播放页时由 MainContentState 释放；后台播放（息屏听、画中画）两路都留着，
 * 画面一路被暂停或生命周期停住时声音一路跟着停（见 [FusionPlaybackCoordinator]）。
 *
 * 实时字幕跟着听到的声音走：声音一路照设置跑识别，识别出的字幕（按它自己的播放位置出）交给画面一路显示；
 * 画面一路自己不识别，自带的字幕轨照旧由它出。退回原声后画面一路放开识别（内核能不重开流就当场起）。
 */
class FusionAudioSession(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    /** 已按当前画面线路钉好的融合频道 */
    val fusion: ChannelFusion,
    videoState: VideoPlayerState,
    /** 画面一路在用的线路地址，声音一路跳过它 */
    private val videoLineUrl: String,
    /**
     * 解析声音一路（在它自己的订阅源里找台、钉线路，跳过给定地址），连同台所在分组的分组级参数
     * （总开关关着时为空），见 FusionListOps.resolveSideWithGroup
     */
    private val resolveAudioSide: suspend (avoidUrl: String) -> FusionListOps.ResolvedSide,
    /** 把声音一路那一组的线路级分组参数（SCRIPT / HEADERS / HOST / IJKAD / EXOBM）套到要起播的线路上 */
    private val configureLine: (line: ChannelLine, groupConfig: Map<String, String>) -> ChannelLine,
    /** 线路不走融合时本该用的内核（解码配置 / 分组参数 DE / 全局）：声音一路 Media3 播不出时退回它 */
    private val configuredCoreOf: (url: String, groupConfig: Map<String, String>) -> Configs.VideoPlayerCore,
    private val disabledUrlsProvider: () -> Set<String>,
    /** 声音一路的 Media3 从这里借、交还（换台不销毁，见 [FusionAudioPlayerPool]） */
    private val audioPlayerPool: FusionAudioPlayerPool,
    /** 自动对齐的互相关在这上面算 */
    alignDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Loggable("FusionAudioSession") {

    /** 画面一路；播放页换内核重建播放器时由 [rebindVideo] 换掉 */
    var videoState: VideoPlayerState = videoState
        private set

    /** 声音一路；还没起播或已退回原声时为 null。音轨选择、校准页都用它 */
    var audioState by mutableStateOf<VideoPlayerState?>(null)
        private set

    private var audioCore: Configs.VideoPlayerCore? = null

    /** 声音一路正在放的线路 */
    var audioLine: ChannelLine? = null
        private set

    /** 声音一路全部播不出，改用了画面源原声 */
    var originalAudio by mutableStateOf(false)
        private set

    /** 偏移要让某一路停的时长超出它的缓冲能力：偏移过大，可能会重新起播。改偏移时清掉，校准页提示行看它 */
    var offsetTooLarge by mutableStateOf(false)
        private set

    /** 这次播放已经弹过「偏移过大」 */
    private var offsetTooLargeNotified = false

    /** 校准页开着（取着波形）：偏移过大在页面提示行里说，不另弹 Snackbar */
    private var calibrating = false

    private var candidates: List<ChannelLine> = emptyList()
    private var candidateIdx = 0

    /** 声音一路那一组的分组级参数：起播线路、退回的内核都按它算 */
    private var groupConfig: Map<String, String> = emptyMap()

    /** 当前线路改用它原本的内核在试 */
    private var useConfiguredCore = false

    /** 非 Media3 内核本轮加载已兜底关过视频轨 */
    private var audioVideoTrackDropped = false
    private var resolveJob: Job? = null
    private var released = false

    private val coordinator = FusionPlaybackCoordinator(
        video = VideoPort(),
        audio = AudioPort(),
        scheduler = object : FusionPlaybackCoordinator.Scheduler {
            override fun nowMs(): Long = SystemClock.elapsedRealtime()

            override fun schedule(delayMs: Long, action: () -> Unit): FusionPlaybackCoordinator.Cancellable {
                val job = coroutineScope.launch {
                    delay(delayMs)
                    action()
                }
                return FusionPlaybackCoordinator.Cancellable { job.cancel() }
            }
        },
        offsetMs = fusion.audioOffsetMs,
        audioTimeoutMs = Configs.videoPlayerLoadTimeout,
        listener = object : FusionPlaybackCoordinator.Listener {
            override fun onAudioRestartNeeded(failed: Boolean) {
                // 可能正在声音一路自己的回调里：换内核要释放它，挪到下一轮再做
                coroutineScope.launch {
                    if (released) return@launch
                    if (failed) switchAudioCandidate() else restartAudio()
                }
            }

            override fun onHoldExceedsBuffer(side: Side, holdMs: Long, budgetMs: Long) {
                val sideName = if (side == Side.VIDEO) "画面" else "声音"
                log.w("偏移过大：要让${sideName}一路停 ${holdMs}ms，它的缓冲只能再装约 ${budgetMs}ms，可能会重新起播")
                offsetTooLarge = true
                if (calibrating || offsetTooLargeNotified) return
                offsetTooLargeNotified = true
                Snackbar.show(context.getString(R.string.ui_fusion_offset_too_large))
            }
        },
    )

    /** 自动对齐、波形与播放中复测，入口见下面的 startCapture / requestAutoAlign / waveformSnapshot */
    private val alignment = FusionAlignment(coroutineScope, alignDispatcher, AlignmentHost())

    private val videoListener: (SyncEvent) -> Unit = { dispatch(Side.VIDEO, it) }

    private val audioListener: (SyncEvent) -> Unit = { event ->
        if (event == SyncEvent.RESTARTED) audioVideoTrackDropped = false
        // 退回的内核起播前已经只要音频（VideoPlayer.audioOnly），平时这一步是空操作；兜底：
        // mijkplayer / FS 遇到多路视频流时「优先 h264」的分支会绕过 vn 打开视频轨，就绪后再关一次
        if (event == SyncEvent.READY && audioCore != Configs.VideoPlayerCore.MEDIA3 && !audioVideoTrackDropped) {
            audioVideoTrackDropped = true
            audioState?.instance?.selectVideoTrack(null)
        }
        dispatch(Side.AUDIO, event)
    }

    /** 声音偏移（毫秒），正 = 声音延后 */
    val audioOffsetMs: Int get() = coordinator.offsetMs

    /** 本轮对齐按直播偏移量（两路都是 Media3 且流里带真实时间）还是按同时起播估 */
    val liveMeasured: Boolean get() = coordinator.liveMeasured

    /** 能不能自动对齐、对到哪了（校准页按钮置灰与提示用），Compose 可观察 */
    val alignStatus: FusionAlignStatus get() = alignment.status

    /** 在画面一路 prepare 之前调用：订阅画面一路，开始解析并起播声音一路 */
    fun start() {
        videoState.fusionMuted = true
        videoState.seekLocked = true
        // 字幕跟着声音一路：画面一路这次加载不识别，显示声音一路交来的
        videoState.instance.asrSuppressed = true
        videoState.onSyncEvent(videoListener)
        coordinator.onSuspendChanged(videoState.isPlaybackSuspended)
        coordinator.start()
        // 自动对齐成功过的组合：播放中每 10 秒复测，应对某一路重连后延迟变了
        alignment.setRecheckEnabled(fusion.autoAligned)
        resolveJob = coroutineScope.launch {
            val resolved = try {
                resolveAudioSide(videoLineUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w("解析声音一路失败，用快照：${fusion.audio.channel.name}", e)
                // 快照不知道在哪个分组，没有分组参数
                FusionListOps.ResolvedSide(fusion.audio, emptyMap())
            }
            if (released) return@launch
            val side = resolved.side
            groupConfig = resolved.groupConfig
            candidates = audioCandidates(side)
            val configNote = if (groupConfig.isEmpty()) "" else "，分组参数 ${groupConfig.keys.joinToString()}"
            log.i("融合频道 ${fusion.name.ifBlank { fusion.video.channel.name }}：声音一路 ${side.channel.name}，可用线路 ${candidates.size} 条$configNote")
            playCandidate()
        }
    }

    /** 改声音偏移，立即生效（只改这次播放；保存由校准页写回融合频道） */
    fun setAudioOffset(ms: Int) {
        // 新偏移重新判断缓冲放不放得下（纠正时协调器会再报）
        if (ms != coordinator.offsetMs) offsetTooLarge = false
        coordinator.setOffset(ms)
    }

    /** 当前声音比画面晚多少（毫秒），给 2b 复测、3 校准页看；没在协调或量不到为 null */
    fun currentLagMs(): Long? = coordinator.currentLagMs()

    /** 校准页进来时调用：开始订阅两路 PCM（波形、自动对齐）；换线路、换内核后自动改挂 */
    fun startCapture() {
        calibrating = true
        alignment.startCapture()
    }

    /** 校准页退出时调用 */
    fun stopCapture() {
        calibrating = false
        alignment.stopCapture()
    }

    /**
     * 自动对齐一次（两路各攒够 8 秒声音后比，30 秒找不到算没找到），主线程回调建议偏移或原因。
     * 只给建议，不改偏移：采用时调 [setAudioOffset]。
     */
    fun requestAutoAlign(onResult: (FusionAlignResult) -> Unit) = alignment.requestAutoAlign(onResult)

    /** 取消进行中的自动对齐（校准页手动调过偏移），已登记的回调不再回调 */
    fun cancelAutoAlign() = alignment.cancelAutoAlign()

    /** 校准页两条波形（最近 9 秒，约每 50 ms 取一次）；要先 [startCapture] */
    fun waveformSnapshot(): FusionWaveform = alignment.waveformSnapshot()

    /** 校准页保存时自动对齐过（autoAligned 变成 true）：这次播放也开始复测；改回 false 则停 */
    fun setRecheckEnabled(enabled: Boolean) = alignment.setRecheckEnabled(enabled)

    /** 设置里改了播放器音量：声音一路跟着改（画面一路静音不动） */
    fun applyConfiguredVolume() {
        audioState?.applyConfiguredVolume()
    }

    /** 播放页换内核重建了画面一路的播放器：改挂到新实例上，等它重新加载后声音一路重开对齐 */
    fun rebindVideo(state: VideoPlayerState) {
        if (released || state === videoState) return
        videoState.removeOnSyncEventListener(videoListener)
        releaseVideoAsr()
        videoState = state
        state.fusionMuted = !originalAudio
        state.seekLocked = true
        state.instance.asrSuppressed = !originalAudio
        state.onSyncEvent(videoListener)
        coordinator.onSuspendChanged(state.isPlaybackSuspended)
        coordinator.onVideoReplaced()
        alignment.onPlayersChanged()
    }

    /**
     * 校准页对照窗：让声音一路临时出画面。只有 Media3 能切轨道不重开，其他内核返回 false
     * （校准页只给波形）。出过画面的 Media3 实例不销毁（销毁会漏掉视频解码缓冲），会话结束时交还复用池。
     */
    fun showAudioVideo(surfaceView: SurfaceView): Boolean {
        val state = audioState ?: return false
        val player = state.instance as? Media3VideoPlayer ?: return false
        player.setAudioOnlyOutput(false)
        state.setVideoView(surfaceView)
        return true
    }

    fun showAudioVideo(textureView: TextureView): Boolean {
        val state = audioState ?: return false
        val player = state.instance as? Media3VideoPlayer ?: return false
        player.setAudioOnlyOutput(false)
        state.setVideoView(textureView)
        return true
    }

    /** 关掉对照窗：声音一路摘掉画面、关回视频轨 */
    fun hideAudioVideo() {
        val state = audioState ?: return
        val player = state.instance as? Media3VideoPlayer ?: return
        state.clearVideoView()
        player.setAudioOnlyOutput(true)
    }

    /** 换台、换线、退出播放页时调用。画面一路的静音由调用方按下一条线路决定 */
    fun release() {
        if (released) return
        released = true
        resolveJob?.cancel()
        alignment.release()
        coordinator.release()
        videoState.removeOnSyncEventListener(videoListener)
        videoState.seekLocked = false
        releaseVideoAsr()
        releaseAudioState()
        if (FusionPlaybackStatus.originalAudioFusionId == fusion.id) {
            FusionPlaybackStatus.originalAudioFusionId = null
        }
    }

    /** 画面一路不再从声音一路拿字幕：放开识别（下一次加载起按设置跑），清掉交来的字幕 */
    private fun releaseVideoAsr() {
        val player = videoState.instance
        player.asrSuppressed = false
        player.setFusionAsrText(null)
    }

    private fun dispatch(side: Side, event: SyncEvent) {
        if (released) return
        when (event) {
            SyncEvent.RESTARTED -> {
                alignment.onRestarted(side)
                coordinator.onRestarted(side)
            }
            SyncEvent.READY -> coordinator.onReady(side)
            SyncEvent.BUFFERING_START -> coordinator.onBuffering(side, true)
            SyncEvent.BUFFERING_END -> coordinator.onBuffering(side, false)
            SyncEvent.ERROR -> coordinator.onError(side)
            SyncEvent.SUSPEND_CHANGED -> if (side == Side.VIDEO) {
                coordinator.onSuspendChanged(videoState.isPlaybackSuspended)
            }
        }
    }

    /** 钉住的线路排第一；跳过画面在用的地址、禁用的线路和网页类线路 */
    private fun audioCandidates(side: ChannelFusionSource): List<ChannelLine> {
        val disabled = disabledUrlsProvider()
        val lines = side.channel.lineList.filter { line ->
            line.url != videoLineUrl && line.url !in disabled &&
                line.hybridType != ChannelLine.HybridType.WebView &&
                line.hybridType != ChannelLine.HybridType.WebViewVideo
        }
        val pinnedIdx = lines.indexOfFirst { it.url == side.lineUrl }
        return if (pinnedIdx > 0) {
            listOf(lines[pinnedIdx]) + lines.filterIndexed { index, _ -> index != pinnedIdx }
        } else lines
    }

    private fun playCandidate() {
        val line = candidates.getOrNull(candidateIdx) ?: return useOriginalAudio()
        val playback = playbackLine(line)
        val core = if (useConfiguredCore) {
            configuredCoreOf(playback.playableUrl, groupConfig)
        } else {
            Configs.VideoPlayerCore.MEDIA3
        }
        val state = ensureAudioState(core)
        audioLine = line
        log.i("声音一路起播（${candidateIdx + 1}/${candidates.size}，$core）：${line.name ?: line.url}")
        state.prepare(playback)
    }

    /**
     * 交给内核的线路：套上声音一路那一组的线路级分组参数。先拷一份清掉 proceedUrl：目录里的线路对象
     * 当画面放过时会留着上次处理过的地址（比如回看），内核优先用它。[audioLine]、候选比对仍用原始线路。
     */
    private fun playbackLine(line: ChannelLine): ChannelLine = configureLine(line.copy(proceedUrl = null), groupConfig)

    /** 这条线路播不出：Media3 失败先换线路原本的内核再试，再失败换下一条 */
    private fun switchAudioCandidate() {
        val line = audioLine
        val configuredCore = line?.let { configuredCoreOf(playbackLine(it).playableUrl, groupConfig) }
        if (!useConfiguredCore && configuredCore != null && configuredCore in AUDIO_FALLBACK_CORES) {
            useConfiguredCore = true
            log.w("声音一路 Media3 播不出，改用线路原本的内核 $configuredCore 再试")
        } else {
            useConfiguredCore = false
            candidateIdx++
        }
        playCandidate()
    }

    /** 画面一路重新起播：声音一路同一条线路重开，两路重新对齐 */
    private fun restartAudio() {
        val line = audioLine ?: return
        audioState?.prepare(playbackLine(line))
    }

    private fun ensureAudioState(core: Configs.VideoPlayerCore): VideoPlayerState {
        audioState?.takeIf { audioCore == core }?.let { return it }
        releaseAudioState()
        val state = when (core) {
            // 复用池里的已经 initialize 过，建播放器时就关了视频轨
            Configs.VideoPlayerCore.MEDIA3 -> audioPlayerPool.acquire()
            Configs.VideoPlayerCore.IJK -> VideoPlayerState(IjkVideoPlayer(context, coroutineScope), coroutineScope)
            Configs.VideoPlayerCore.FS -> VideoPlayerState(FsVideoPlayer(context, coroutineScope), coroutineScope)
            Configs.VideoPlayerCore.MPV -> VideoPlayerState(MpvVideoPlayer(context, coroutineScope), coroutineScope)
            Configs.VideoPlayerCore.VLC -> VideoPlayerState(VLCVideoPlayer(context, coroutineScope), coroutineScope)
        }
        val player = state.instance
        // 实时字幕在这一路照设置跑，识别出的字幕交给画面一路显示（画面一路自己不识别）
        player.asrTextSink = { text -> if (!released) videoState.instance.setFusionAsrText(text) }
        // IJK 的原生 PCM 回调只能起播前打开：校准页随时可能要波形、自动对齐
        player.pcmTapArmed = true
        // 起播前就告诉内核只要音频：不解视频帧、不挂 Surface
        player.audioOnly = true
        if (!state.isInitialized) state.initialize()
        state.applyConfiguredVolume()
        state.onSyncEvent(audioListener)
        audioState = state
        audioCore = core
        alignment.onPlayersChanged()
        return state
    }

    private fun releaseAudioState() {
        val state = audioState ?: return
        state.removeOnSyncEventListener(audioListener)
        state.instance.asrTextSink = null
        videoState.instance.setFusionAsrText(null)
        audioState = null
        audioCore = null
        // Media3 交还复用池（停播、摘订阅，不销毁）；退回的内核没解过视频，直接释放
        if (state.instance is Media3VideoPlayer) audioPlayerPool.recycle(state) else state.release()
        alignment.onPlayersChanged()
    }

    private fun useOriginalAudio() {
        log.w("声音一路全部线路都播不出，改用画面源原声")
        coordinator.detach()
        releaseAudioState()
        audioLine = null
        originalAudio = true
        alignment.onPlayersChanged()
        videoState.fusionMuted = false
        // 字幕回到画面一路：放开识别，内核能不重开流就现在起，否则下一次加载时按设置起
        val video = videoState.instance
        video.asrSuppressed = false
        if (Configs.videoPlayerRealTimeASR && !video.startAsrWithoutReload()) {
            log.i("画面一路这次没起实时字幕（内核不能不重开流起识别，或源里有字幕轨），下一次加载时按设置起")
        }
        FusionPlaybackStatus.originalAudioFusionId = fusion.id
        Snackbar.show(context.getString(R.string.ui_fusion_audio_fallback_original))
    }

    private inner class AlignmentHost : FusionAlignment.Host {
        override val videoPlayer: VideoPlayer get() = videoState.instance
        override val audioPlayer: VideoPlayer? get() = audioState?.instance
        override val originalAudio: Boolean get() = this@FusionAudioSession.originalAudio
        override val audioOffsetMs: Int get() = coordinator.offsetMs
        override fun currentLagMs(): Long? = coordinator.currentLagMs()
        override fun setAudioOffset(ms: Int) = this@FusionAudioSession.setAudioOffset(ms)
    }

    private inner class VideoPort : FusionPlaybackCoordinator.Port {
        override fun play() = videoState.syncPlay()

        override fun pause() = videoState.syncPause()

        override fun liveOffsetMs(): Long? = (videoState.instance as? Media3VideoPlayer)?.fusionLiveOffsetMs()

        /** 画面一路不跳：跳了要重新缓冲视频，停顿还看得见 */
        override fun skipAheadInBuffer(ms: Long): Boolean = false

        override fun seekBackInLiveWindow(ms: Long): Boolean = false

        override fun holdBudgetMs(): Long? = videoState.instance.fusionHoldBudgetMs()

        override fun reportedPositionMs(): Long? = reportedPosition(videoState)

        override val positionReportIntervalMs: Long
            get() = positionReportIntervalOf(videoState.instance)
    }

    private inner class AudioPort : FusionPlaybackCoordinator.Port {
        private val media3: Media3VideoPlayer?
            get() = audioState?.instance as? Media3VideoPlayer

        override fun play() {
            audioState?.syncPlay()
        }

        override fun pause() {
            audioState?.syncPause()
        }

        override fun liveOffsetMs(): Long? = media3?.fusionLiveOffsetMs()

        override fun skipAheadInBuffer(ms: Long): Boolean = media3?.fusionSkipAheadInBuffer(ms) == true

        override fun seekBackInLiveWindow(ms: Long): Boolean = media3?.fusionSeekBackInLiveWindow(ms) == true

        override fun holdBudgetMs(): Long? = audioState?.instance?.fusionHoldBudgetMs()

        override fun reportedPositionMs(): Long? = audioState?.let { reportedPosition(it) }

        override val positionReportIntervalMs: Long
            get() = audioState?.instance?.let { positionReportIntervalOf(it) } ?: 0L
    }

    /**
     * 位置推进检测用的真实上报位置：内核的位置回调直接写进 [VideoPlayerState.currentPosition]（IJK 位置事件、
     * FS / MPV 轮询、Media3 每 50 ms），不外推。VLC 的 TimeChanged 间隔不固定、它自己报缓冲，不做检测。
     */
    private fun reportedPosition(state: VideoPlayerState): Long? =
        if (state.instance is VLCVideoPlayer) null else state.currentPosition

    /** 各内核位置上报的间隔（毫秒）：判停门槛至少两个间隔 */
    private fun positionReportIntervalOf(player: VideoPlayer): Long = when (player) {
        is Media3VideoPlayer -> 50L
        is IjkVideoPlayer -> 200L
        // MPV 每 250 ms 轮询，但轮询在 IO 线程上抢 kernelMutex（换轨、GC 时会被拖住），按 400 算，门槛 800 ms 免得误判
        is MpvVideoPlayer -> 400L
        // FS 轮询 500 ms
        else -> 500L
    }

    private companion object {
        /**
         * 声音一路能退回的内核：起播前能告诉它只要音频、不挂 Surface 也能放的（IJK / FS `vn`、MPV `vid=no`、
         * VLC `:no-video` 且只放声音时不等视图）。网页内核放不了，退回 Media3 自己没有意义。
         */
        val AUDIO_FALLBACK_CORES = setOf(
            Configs.VideoPlayerCore.IJK,
            Configs.VideoPlayerCore.FS,
            Configs.VideoPlayerCore.MPV,
            Configs.VideoPlayerCore.VLC,
        )
    }
}
