package com.github.mytv.android.ui.screensold.videoplayer.fusion

import kotlin.math.abs
import kotlin.math.sign

/**
 * 融合频道两路播放的协调器：决定画面一路、声音一路什么时候走、什么时候停。纯逻辑，不依赖 Android，
 * 播放器操作走 [Port]，时间与定时走 [Scheduler]，所有入口都在同一线程（主线程）调用。
 *
 * 两路的相对位置用「声音比画面晚多少」（lag，毫秒）描述，目标是 lag == [offsetMs]（正 = 声音延后）：
 * - 两路都量得到直播偏移（Media3 + 流里带真实时间）时直接量：lag = 声音直播偏移 − 画面直播偏移
 *   （各自已减掉目标直播偏移，见 [Port.liveOffsetMs]）。卡顿、重连都量得出来，重开也能复现；
 * - 否则按「同时起播」估：一路从开始加载算起，没在走的时间（加载、缓冲、被停住）就是它落后的量，
 *   lag = 声音落后量 − 画面落后量 + 声音往回取的 − 声音往前跳的。两路即使先后开始加载也按同时算，
 *   但内核不报的卡顿（IJK 关了 packet-buffering）估不到，无真实时间的 HLS 起播点按分片对齐，
 *   每次重开可能差到一个分片。
 *
 * 纠正时机：两路首次（或任一路重新加载后）都就绪、改偏移、每 5 秒复查偏离超过 150 ms、判停的一路恢复。
 * 声音早了：差 ≥ 2 秒且能在直播窗口里往回取就往回取，否则让声音一路停顿差值；
 * 声音晚了：能在缓存里往前跳就跳，否则让画面一路停顿差值。
 * 被停的一路要把停顿这段的数据缓存下来，超出它的缓冲能力（[Port.holdBudgetMs]）报给 [Listener]（偏移过大）。
 * 任一路没就绪（加载、缓冲、出错）另一路一起停；声音一路等太久按播不出处理，交给 [Listener] 换线路。
 * 内核没上报的卡顿靠位置推进检测补上：下令播放了、真实上报的位置约 500 ms 不前进，就当它在缓冲（见 [checkProgress]）。
 */
class FusionPlaybackCoordinator(
    private val video: Port,
    private val audio: Port,
    private val scheduler: Scheduler,
    offsetMs: Int,
    /** 声音一路等多久还没就绪就算播不出：起播、缓冲、重连共用（沿用起播超时） */
    private val audioTimeoutMs: Long,
    private val listener: Listener,
) {
    enum class Side { VIDEO, AUDIO }

    /** 一路播放器 */
    interface Port {
        fun play()
        fun pause()

        /** 当前直播偏移减去目标直播偏移（毫秒）；拿不到（非 Media3、流里没有真实时间）为 null */
        fun liveOffsetMs(): Long?

        /** 在已缓冲的范围里往前跳 [ms]；缓冲不够或不支持返回 false */
        fun skipAheadInBuffer(ms: Long): Boolean

        /** 在直播回看窗口里往回退 [ms]；没有窗口、不够退或不支持返回 false */
        fun seekBackInLiveWindow(ms: Long): Boolean

        /**
         * 从现在起被停住，这一路自己的缓冲还能再装多久（毫秒）；超出的只能压在网络连接里，可能断流重新起播。
         * 内核没有可用的缓冲上限口径为 null，不判断
         */
        fun holdBudgetMs(): Long? = null

        /**
         * 内核真实上报的播放位置（毫秒，不外推）；不做位置推进检测为 null。
         * 用来发现内核没上报的卡顿（IJK 关了 packet-buffering，不报缓冲起止）
         */
        fun reportedPositionMs(): Long? = null

        /** [reportedPositionMs] 多久上报一次（毫秒）：判停的门槛至少是它的两倍 */
        val positionReportIntervalMs: Long get() = 0L
    }

    interface Scheduler {
        fun nowMs(): Long
        fun schedule(delayMs: Long, action: () -> Unit): Cancellable
    }

    fun interface Cancellable {
        fun cancel()
    }

    interface Listener {
        /**
         * 声音一路要重新加载：[failed] 为 true 表示这条线路播不出（超时或出错），换下一条或退回原声；
         * false 表示画面一路重新起播了，声音一路用同一条线路重开，两路重新对齐。
         * 宿主重开后不用另行通知，声音一路的 [onRestarted] 会进来。
         */
        fun onAudioRestartNeeded(failed: Boolean)

        /**
         * 纠正要让 [side] 停 [holdMs]，超出它的缓冲能力 [budgetMs]（见 [Port.holdBudgetMs]）：偏移过大，
         * 可能会重新起播。每轮纠正最多报一次
         */
        fun onHoldExceedsBuffer(side: Side, holdMs: Long, budgetMs: Long) = Unit
    }

    private enum class Phase { IDLE, STARTING, RUNNING, DETACHED, RELEASED }

    private class SideState(val port: Port) {
        /** 等这一路的下一次 [onRestarted]：之前收到的就绪 / 缓冲事件是旧线路补发的，不认 */
        var awaitingRestart = true
        var ready = false
        var buffering = false

        /** 下令播放了、内核也没报缓冲，位置却一直不走：当它在缓冲（见 [checkProgress]） */
        var stalled = false

        /** 上次采到的真实上报位置与采样时刻；null = 刚下令播放 / 刚就绪 / 停着，下次采样只记基准 */
        var sampledPositionMs: Long? = null
        var sampledAtMs = 0L

        /** 估计的位置最后还在走的时刻 */
        var movedAtMs = 0L

        /** 上次下发的指令；null = 没下发过（重新加载后内核会自己起播，要重新下发） */
        var commandedPlay: Boolean? = null
        var loadStartMs = 0L
        var playedMs = 0L
        var seekBackMs = 0L
        var skippedMs = 0L

        val available: Boolean get() = !awaitingRestart && ready && !buffering && !stalled

        /** 判成卡住、其余都正常：接着下令播放，数据一到位置就会走，靠它判断恢复 */
        val stalledButLoaded: Boolean get() = stalled && !awaitingRestart && ready && !buffering

        /** 内核报了就绪 / 缓冲状态：不再算卡住，位置推进检测从下次采样重新起算 */
        fun clearStall() {
            stalled = false
            sampledPositionMs = null
        }

        fun reset(now: Long) {
            awaitingRestart = false
            ready = false
            buffering = false
            clearStall()
            commandedPlay = null
            loadStartMs = now
            playedMs = 0L
            seekBackMs = 0L
            skippedMs = 0L
        }

        /** 从开始加载起没在走的时间 */
        fun staleMs(now: Long): Long = now - loadStartMs - playedMs
    }

    private val videoSide = SideState(video)
    private val audioSide = SideState(audio)
    private var phase = Phase.IDLE
    private var suspended = false
    private var lastAccountMs = 0L

    /** 纠正中：误差收进 [ALIGN_TOLERANCE_MS] 或越过零点才结束 */
    private var correcting = false

    /** 本轮纠正试过跳转了（只试一次，之后只靠停顿） */
    private var seekTried = false

    /** 本轮纠正开始时误差的方向；越过零点就算对齐，避免两路来回停 */
    private var correctionSign = 0

    /** 本轮纠正已报过「停顿超出缓冲能力」 */
    private var holdBudgetReported = false

    /** 原声：声音一路退出时画面一路还没就绪，就绪后放开 */
    private var pendingVideoResume = false

    private var holdTimer: Cancellable? = null
    private var driftTimer: Cancellable? = null
    private var audioWaitTimer: Cancellable? = null
    private var progressTimer: Cancellable? = null

    /** 声音偏移（毫秒），正 = 声音延后 */
    var offsetMs: Int = offsetMs
        private set

    /** 本轮对齐按直播偏移量（true）还是按同时起播估（false） */
    var liveMeasured: Boolean = false
        private set

    /** 两路都在协调中（没退回原声、没释放） */
    val isActive: Boolean get() = phase == Phase.STARTING || phase == Phase.RUNNING

    /** 进入起播：两路都等各自的 [onRestarted]，先就绪的停在首帧等另一路 */
    fun start() {
        if (phase != Phase.IDLE) return
        lastAccountMs = scheduler.nowMs()
        phase = Phase.STARTING
        evaluate()
    }

    /** 改偏移：立即按新偏移纠正，不用重开 */
    fun setOffset(ms: Int) {
        if (ms == offsetMs) return
        account()
        offsetMs = ms
        if (phase == Phase.RUNNING) {
            startCorrection()
            evaluate()
        }
    }

    /** 当前声音比画面晚多少（毫秒）；不在协调中或量不到时为 null。给 2b 的复测、3 的校准页看 */
    fun currentLagMs(): Long? {
        if (!isActive) return null
        account()
        return lagMs()
    }

    fun onRestarted(side: Side) {
        if (!isActive) return
        account()
        sideOf(side).reset(scheduler.nowMs())
        // 画面一路重新起播（同线路重试、追直播边缘、换内核）后位置跳到了直播边缘，声音一路也重开才对得上
        val resync = side == Side.VIDEO && phase == Phase.RUNNING
        if (phase == Phase.RUNNING) enterStarting()
        if (resync) markAudioAwaitingRestart()
        evaluate(force = side)
        if (resync) listener.onAudioRestartNeeded(failed = false)
    }

    fun onReady(side: Side) {
        if (phase == Phase.DETACHED) {
            if (side == Side.VIDEO) resumeVideoIfPending()
            return
        }
        if (!isActive) return
        val state = sideOf(side)
        if (state.awaitingRestart) return
        account()
        // IJK 不报缓冲结束（cd8a54d2）：就绪就当缓冲完了
        state.ready = true
        state.buffering = false
        state.clearStall()
        // 内核刚就绪可能自己起播了（IJK 准备中丢弃 pause），按需要重新下发
        evaluate(force = side)
    }

    fun onBuffering(side: Side, buffering: Boolean) {
        if (phase == Phase.DETACHED) {
            if (side == Side.VIDEO && !buffering) resumeVideoIfPending()
            return
        }
        if (!isActive) return
        val state = sideOf(side)
        if (state.awaitingRestart || state.buffering == buffering) return
        account()
        state.buffering = buffering
        // 内核自己报了缓冲：判停让给它（判停时已扣回的时长不再补）
        state.clearStall()
        evaluate()
    }

    fun onError(side: Side) {
        // 在等重开的那一路（声音一路已按播不出处理过）：旧线路补发的错误不再算，免得连跳两条线路
        if (!isActive || sideOf(side).awaitingRestart) return
        account()
        if (side == Side.VIDEO) {
            // 画面一路出错走现有的错误页、重试和换线路，这里只让声音一路停下等
            videoSide.ready = false
            evaluate()
        } else {
            failAudio()
        }
    }

    /** 画面一路被用户暂停或生命周期停住 / 放开 */
    fun onSuspendChanged(suspended: Boolean) {
        if (!isActive) {
            this.suspended = suspended
            return
        }
        account()
        this.suspended = suspended
        // 播放器状态自己的 play() 可能已经让画面一路走起来了，按需要重新下发
        evaluate(force = Side.VIDEO)
    }

    /** 画面一路换了播放器实例（换内核）：等新实例加载 */
    fun onVideoReplaced() {
        if (!isActive) return
        account()
        videoSide.awaitingRestart = true
        videoSide.ready = false
        videoSide.commandedPlay = null
        evaluate()
    }

    /**
     * 声音一路退出（全部线路播不出，改用画面源原声）：不再管两路，画面一路放开。
     * 画面一路此时还没就绪的，就绪后再放开。
     */
    fun detach() {
        if (!isActive) return
        cancelTimers()
        phase = Phase.DETACHED
        if (videoSide.commandedPlay != true) {
            if (videoSide.available) {
                if (!suspended) video.play()
            } else {
                pendingVideoResume = true
            }
        }
    }

    fun release() {
        cancelTimers()
        phase = Phase.RELEASED
    }

    private fun sideOf(side: Side): SideState = if (side == Side.VIDEO) videoSide else audioSide

    private fun resumeVideoIfPending() {
        if (!pendingVideoResume) return
        pendingVideoResume = false
        if (!suspended) video.play()
    }

    private fun failAudio() {
        markAudioAwaitingRestart()
        evaluate()
        listener.onAudioRestartNeeded(failed = true)
    }

    private fun markAudioAwaitingRestart() {
        audioSide.awaitingRestart = true
        audioSide.ready = false
        audioSide.buffering = false
        audioSide.commandedPlay = null
    }

    /** 把上次记账以来真正在走的时间记到各路头上；任何状态变化前都要先记 */
    private fun account() {
        val now = scheduler.nowMs()
        val elapsed = now - lastAccountMs
        lastAccountMs = now
        if (elapsed <= 0 || phase != Phase.RUNNING || suspended) return
        if (isPlaying(videoSide)) videoSide.playedMs += elapsed
        if (isPlaying(audioSide)) audioSide.playedMs += elapsed
    }

    private fun isPlaying(state: SideState): Boolean = state.available && state.commandedPlay == true

    private fun lagMs(): Long? {
        if (liveMeasured) {
            val videoOffset = video.liveOffsetMs() ?: return null
            val audioOffset = audio.liveOffsetMs() ?: return null
            return audioOffset - videoOffset
        }
        val now = scheduler.nowMs()
        return audioSide.staleMs(now) - videoSide.staleMs(now) + audioSide.seekBackMs - audioSide.skippedMs
    }

    private fun enterStarting() {
        phase = Phase.STARTING
        correcting = false
        driftTimer?.cancel()
        driftTimer = null
        progressTimer?.cancel()
        progressTimer = null
        videoSide.clearStall()
        audioSide.clearStall()
    }

    private fun startCorrection() {
        correcting = true
        seekTried = false
        correctionSign = 0
        holdBudgetReported = false
    }

    /** 按当前状态算两路该走还是该停，并下发；[force] 那一路不管上次下发过什么都重新下发 */
    private fun evaluate(force: Side? = null) {
        if (!isActive) return
        holdTimer?.cancel()
        holdTimer = null
        var playVideo = false
        var playAudio = false
        if (!suspended && videoSide.available && audioSide.available) {
            if (phase == Phase.STARTING) beginAlignment()
            when (decideHold()) {
                null -> {
                    playVideo = true
                    playAudio = true
                }
                Side.AUDIO -> playVideo = true
                Side.VIDEO -> playAudio = true
            }
        }
        if (!suspended) {
            // 判成卡住的那一路接着放：数据一到位置就走，靠它判断恢复；另一路上面已经停住等它
            if (videoSide.stalledButLoaded) playVideo = true
            if (audioSide.stalledButLoaded) playAudio = true
        }
        updateAudioWaitTimer()
        command(videoSide, playVideo, force == Side.VIDEO)
        command(audioSide, playAudio, force == Side.AUDIO)
    }

    private fun beginAlignment() {
        phase = Phase.RUNNING
        liveMeasured = video.liveOffsetMs() != null && audio.liveOffsetMs() != null
        startCorrection()
        scheduleDriftCheck()
        scheduleProgressCheck()
    }

    /** 纠正中按误差决定停哪一路；null = 两路都走 */
    private fun decideHold(): Side? {
        if (!correcting) return null
        // 跳转成功后再算一次：跳转只试一次，第二轮一定落到停顿或对齐
        repeat(2) {
            val err = (lagMs() ?: return stopCorrection()) - offsetMs
            val sign = err.sign
            if (abs(err) <= ALIGN_TOLERANCE_MS || (correctionSign != 0 && sign != correctionSign)) {
                return stopCorrection()
            }
            if (correctionSign == 0) correctionSign = sign
            if (err < 0) {
                // 声音早了：往回取（画面不用等）或者声音停顿
                val ms = -err
                if (!seekTried && ms >= SEEK_BACK_MIN_MS) {
                    seekTried = true
                    if (audio.seekBackInLiveWindow(ms)) {
                        audioSide.seekBackMs += ms
                        return@repeat
                    }
                }
                scheduleHold(ms)
                checkHoldBudget(Side.AUDIO, ms)
                return Side.AUDIO
            }
            // 声音晚了：缓存里往前跳，跳不了画面停顿
            if (!seekTried) {
                seekTried = true
                if (audio.skipAheadInBuffer(err)) {
                    audioSide.skippedMs += err
                    return@repeat
                }
            }
            scheduleHold(err)
            checkHoldBudget(Side.VIDEO, err)
            return Side.VIDEO
        }
        return stopCorrection()
    }

    private fun stopCorrection(): Side? {
        correcting = false
        return null
    }

    /** 被停的一路要把这 [holdMs] 的数据缓存下来：超出它的缓冲能力就报偏移过大，每轮纠正一次 */
    private fun checkHoldBudget(side: Side, holdMs: Long) {
        if (holdBudgetReported) return
        val budgetMs = sideOf(side).port.holdBudgetMs() ?: return
        if (!exceedsHoldBudget(holdMs, budgetMs)) return
        holdBudgetReported = true
        listener.onHoldExceedsBuffer(side, holdMs, budgetMs)
    }

    private fun scheduleHold(ms: Long) {
        holdTimer = scheduler.schedule(ms) {
            holdTimer = null
            account()
            evaluate()
        }
    }

    private fun scheduleDriftCheck() {
        driftTimer?.cancel()
        driftTimer = scheduler.schedule(DRIFT_CHECK_INTERVAL_MS) {
            driftTimer = null
            if (phase != Phase.RUNNING) return@schedule
            account()
            checkDrift()
            if (phase == Phase.RUNNING && driftTimer == null) scheduleDriftCheck()
        }
    }

    private fun scheduleProgressCheck() {
        progressTimer?.cancel()
        progressTimer = scheduler.schedule(PROGRESS_CHECK_INTERVAL_MS) {
            progressTimer = null
            if (phase != Phase.RUNNING) return@schedule
            checkProgress()
            if (phase == Phase.RUNNING && progressTimer == null) scheduleProgressCheck()
        }
    }

    /**
     * 位置推进检测（运行中每 [PROGRESS_CHECK_INTERVAL_MS] 一次）：下令播放了、内核报着就绪的一路，
     * 真实上报的位置 [STALL_THRESHOLD_MS]（至少两个上报间隔）不前进，就当它在缓冲——另一路一起停，
     * 从位置停下起这段按没在走记账（估算模式计进它的落后量）；位置重新前进就当缓冲结束，重新纠正一次
     * （判停有延迟，那段里另一路多走了）。
     */
    private fun checkProgress() {
        val now = scheduler.nowMs()
        val videoChanged = sampleProgress(videoSide, now)
        val audioChanged = sampleProgress(audioSide, now)
        if (videoChanged || audioChanged) evaluate()
    }

    /** 采一次这一路的位置；判成卡住或恢复时返回 true */
    private fun sampleProgress(state: SideState, now: Long): Boolean {
        val position = state.port.reportedPositionMs()
        val commanded = !suspended && state.commandedPlay == true &&
            !state.awaitingRestart && state.ready && !state.buffering
        if (position == null || !commanded) {
            // 停着、挂起、没就绪或在缓冲：不判，重新下令播放后从头采
            state.sampledPositionMs = null
            return false
        }
        val previous = state.sampledPositionMs
        val previousAt = state.sampledAtMs
        state.sampledPositionMs = position
        state.sampledAtMs = now
        if (previous == null) {
            state.movedAtMs = now
            return false
        }
        val moved = position != previous
        // 两次采样之间真走了多少（按 1 倍速，不超过流逝的时间）；直播窗口滑动时位置会往回跳，也算在走
        val advancedMs = (position - previous).coerceIn(0L, now - previousAt)
        if (state.stalled) {
            if (!moved) return false
            account()
            // 恢复前已经走了的那一截补回来
            state.playedMs += advancedMs
            state.stalled = false
            state.movedAtMs = now
            if (phase == Phase.RUNNING) startCorrection()
            return true
        }
        if (moved) {
            // 只走了一部分说明中途停了：按走到的那一刻算
            state.movedAtMs = if (position > previous) previousAt + advancedMs else now
            return false
        }
        val thresholdMs = maxOf(STALL_THRESHOLD_MS, state.port.positionReportIntervalMs * 2)
        if (now - state.movedAtMs < thresholdMs) return false
        account()
        // 从位置停下起就没在走，那段却按在播记了账：扣回来
        state.playedMs -= (now - state.movedAtMs).coerceIn(0L, state.playedMs)
        state.stalled = true
        // 判停前另一路多走了一段：两路再都能播时（位置恢复、内核报就绪或缓冲结束）先纠正
        startCorrection()
        return true
    }

    private fun checkDrift() {
        if (correcting || suspended || !videoSide.available || !audioSide.available) return
        val lag = lagMs() ?: return
        if (abs(lag - offsetMs) <= DRIFT_THRESHOLD_MS) return
        startCorrection()
        evaluate()
    }

    /** 声音一路没就绪（加载、缓冲、等重开）时计时，超时按播不出；画面一路被停住时不计 */
    private fun updateAudioWaitTimer() {
        val waiting = isActive && !suspended && !audioSide.available
        if (!waiting) {
            audioWaitTimer?.cancel()
            audioWaitTimer = null
            return
        }
        if (audioWaitTimer != null) return
        audioWaitTimer = scheduler.schedule(audioTimeoutMs) {
            audioWaitTimer = null
            if (!isActive || audioSide.available) return@schedule
            account()
            failAudio()
        }
    }

    private fun command(state: SideState, play: Boolean, force: Boolean) {
        if (!force && state.commandedPlay == play) return
        // 刚下令播放：内核要一会儿才起步，位置推进检测从下次采样重新起算
        if (play && state.commandedPlay != true) state.sampledPositionMs = null
        state.commandedPlay = play
        if (play) state.port.play() else state.port.pause()
    }

    private fun cancelTimers() {
        holdTimer?.cancel()
        holdTimer = null
        driftTimer?.cancel()
        driftTimer = null
        audioWaitTimer?.cancel()
        audioWaitTimer = null
        progressTimer?.cancel()
        progressTimer = null
    }

    companion object {
        /** 起播 / 改偏移纠正到这个误差以内就算对齐 */
        const val ALIGN_TOLERANCE_MS = 40L

        /** 运行中偏离超过这个值才纠正 */
        const val DRIFT_THRESHOLD_MS = 150L

        const val DRIFT_CHECK_INTERVAL_MS = 5_000L

        /** 声音早了这么多才往回取：往回取要重新缓冲，画面会停一下，差得少时不如让声音停顿 */
        const val SEEK_BACK_MIN_MS = 2_000L

        /** 位置推进检测的间隔 */
        const val PROGRESS_CHECK_INTERVAL_MS = 250L

        /** 下令播放了、位置这么久不前进就当它在缓冲（上报间隔长的内核按两个间隔放宽） */
        const val STALL_THRESHOLD_MS = 500L

        /** 缓冲能力是估的，停顿多出这么多以内不报（TCP 接收缓冲也能先兜一会儿） */
        const val HOLD_BUDGET_TOLERANCE_MS = 500L

        /** 停 [holdMs] 会不会超出缓冲能力 [budgetMs]（见 [Port.holdBudgetMs]） */
        fun exceedsHoldBudget(holdMs: Long, budgetMs: Long): Boolean =
            holdMs > budgetMs + HOLD_BUDGET_TOLERANCE_MS
    }
}
