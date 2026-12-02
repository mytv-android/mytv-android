package com.github.mytv.android.ui.screensold.videoplayer.fusion

import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackCoordinator.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FusionPlaybackCoordinatorTest {

    /** 虚拟时钟：advance 时按时间顺序执行到点的任务 */
    private class FakeScheduler : FusionPlaybackCoordinator.Scheduler {
        var now = 0L
            private set

        private class Task(val at: Long, val seq: Long, val action: () -> Unit) {
            var cancelled = false
        }

        private val tasks = mutableListOf<Task>()
        private var seq = 0L

        override fun nowMs(): Long = now

        override fun schedule(delayMs: Long, action: () -> Unit): FusionPlaybackCoordinator.Cancellable {
            val task = Task(now + delayMs, seq++, action)
            tasks += task
            return FusionPlaybackCoordinator.Cancellable { task.cancelled = true }
        }

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val next = tasks
                    .filter { !it.cancelled && it.at <= end }
                    .minWithOrNull(compareBy<Task>({ it.at }, { it.seq }))
                    ?: break
                tasks.remove(next)
                now = next.at
                next.action()
            }
            now = end
            tasks.removeAll { it.cancelled }
        }
    }

    /** 假播放器：直播偏移 = 基准 + 没在走的累计时长（停着时直播边缘照样往前走） */
    private class FakePort(private val scheduler: FakeScheduler) : FusionPlaybackCoordinator.Port {
        var playing = false
            private set
        val commands = mutableListOf<String>()
        var liveBase: Long? = null
        var canSkip = false
        var canSeekBack = false
        val skips = mutableListOf<Long>()
        val seekBacks = mutableListOf<Long>()
        private var notPlayingMs = 0L
        private var pausedAt = 0L

        /** 上报真实位置（在走时按 1 倍速推进），不开时不做位置推进检测 */
        var trackPosition = false

        /** 位置上报间隔 */
        var reportIntervalMs = 0L

        /** 内核没报的卡顿：下令播放了位置也不走 */
        var frozen = false
            set(value) {
                syncPosition()
                field = value
            }

        /** 停住时还能缓冲多久 */
        var budget: Long? = null
        private var position = 0L
        private var positionAt = 0L

        private fun syncPosition() {
            if (playing && !frozen) position += scheduler.now - positionAt
            positionAt = scheduler.now
        }

        override fun play() {
            syncPosition()
            if (!playing) notPlayingMs += scheduler.now - pausedAt
            playing = true
            commands += "play"
        }

        override fun pause() {
            syncPosition()
            if (playing) pausedAt = scheduler.now
            playing = false
            commands += "pause"
        }

        override fun holdBudgetMs(): Long? = budget

        override fun reportedPositionMs(): Long? {
            if (!trackPosition) return null
            syncPosition()
            return position
        }

        override val positionReportIntervalMs: Long
            get() = reportIntervalMs

        /** 模拟外部（播放器状态自己）放开了内核，不经过协调器 */
        fun playExternally() = play()

        override fun liveOffsetMs(): Long? = liveBase?.let { base ->
            base + notPlayingMs + if (playing) 0L else scheduler.now - pausedAt
        }

        override fun skipAheadInBuffer(ms: Long): Boolean {
            if (!canSkip) return false
            skips += ms
            liveBase = liveBase?.minus(ms)
            return true
        }

        override fun seekBackInLiveWindow(ms: Long): Boolean {
            if (!canSeekBack) return false
            seekBacks += ms
            liveBase = liveBase?.plus(ms)
            return true
        }
    }

    private class FakeListener : FusionPlaybackCoordinator.Listener {
        val restarts = mutableListOf<Boolean>()
        val holdsBeyondBuffer = mutableListOf<Triple<Side, Long, Long>>()
        override fun onAudioRestartNeeded(failed: Boolean) {
            restarts += failed
        }

        override fun onHoldExceedsBuffer(side: Side, holdMs: Long, budgetMs: Long) {
            holdsBeyondBuffer += Triple(side, holdMs, budgetMs)
        }
    }

    private val scheduler = FakeScheduler()
    private val video = FakePort(scheduler)
    private val audio = FakePort(scheduler)
    private val listener = FakeListener()

    private fun coordinator(offsetMs: Int = 0, timeoutMs: Long = 10_000L) =
        FusionPlaybackCoordinator(video, audio, scheduler, offsetMs, timeoutMs, listener)

    /** 两路同时开始加载，画面 500 ms、声音 800 ms 就绪 */
    private fun FusionPlaybackCoordinator.startBoth() {
        start()
        onRestarted(Side.VIDEO)
        onRestarted(Side.AUDIO)
        scheduler.advance(500)
        onReady(Side.VIDEO)
        scheduler.advance(300)
        onReady(Side.AUDIO)
    }

    private fun assertPlaying(videoPlaying: Boolean, audioPlaying: Boolean) {
        assertEquals("画面一路", videoPlaying, video.playing)
        assertEquals("声音一路", audioPlaying, audio.playing)
    }

    @Test
    fun firstReadySideWaitsThenBothPlayTogether() {
        val c = coordinator()
        c.start()
        c.onRestarted(Side.VIDEO)
        c.onRestarted(Side.AUDIO)
        scheduler.advance(500)
        c.onReady(Side.VIDEO)
        assertPlaying(videoPlaying = false, audioPlaying = false)

        scheduler.advance(300)
        c.onReady(Side.AUDIO)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertFalse(c.liveMeasured)
        assertEquals(0L, c.currentLagMs())
    }

    @Test
    fun positiveOffsetHoldsAudioForTheOffset() {
        val c = coordinator(offsetMs = 800)
        c.startBoth()
        assertPlaying(videoPlaying = true, audioPlaying = false)

        scheduler.advance(799)
        assertPlaying(videoPlaying = true, audioPlaying = false)
        scheduler.advance(1)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(800L, c.currentLagMs())
    }

    @Test
    fun largePositiveOffsetSeeksAudioBackInsteadOfWaiting() {
        audio.canSeekBack = true
        val c = coordinator(offsetMs = 3_000)
        c.startBoth()
        assertEquals(listOf(3_000L), audio.seekBacks)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(3_000L, c.currentLagMs())
    }

    @Test
    fun negativeOffsetSkipsAudioAheadInBuffer() {
        audio.canSkip = true
        val c = coordinator(offsetMs = -600)
        c.startBoth()
        assertEquals(listOf(600L), audio.skips)
        assertPlaying(videoPlaying = true, audioPlaying = true)
    }

    @Test
    fun negativeOffsetWithoutBufferHoldsVideo() {
        val c = coordinator(offsetMs = -600)
        c.startBoth()
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(600)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(-600L, c.currentLagMs())
    }

    @Test
    fun audioBufferingPausesVideoWithoutDrift() {
        val c = coordinator()
        c.startBoth()
        scheduler.advance(1_000)
        c.onBuffering(Side.AUDIO, true)
        assertPlaying(videoPlaying = false, audioPlaying = false)

        scheduler.advance(2_000)
        c.onBuffering(Side.AUDIO, false)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(0L, c.currentLagMs())

        // 复查也不该再停
        val videoCommands = video.commands.size
        scheduler.advance(FusionPlaybackCoordinator.DRIFT_CHECK_INTERVAL_MS * 2)
        assertEquals(videoCommands, video.commands.size)
        assertPlaying(videoPlaying = true, audioPlaying = true)
    }

    @Test
    fun videoBufferingPausesAudio() {
        val c = coordinator()
        c.startBoth()
        c.onBuffering(Side.VIDEO, true)
        assertPlaying(videoPlaying = false, audioPlaying = false)
        c.onReady(Side.VIDEO)
        assertPlaying(videoPlaying = true, audioPlaying = true)
    }

    @Test
    fun holdOnlyElapsesWhileTheOtherSidePlays() {
        val c = coordinator(offsetMs = 800)
        c.startBoth()
        scheduler.advance(200)
        c.onBuffering(Side.VIDEO, true)
        scheduler.advance(1_000)
        c.onBuffering(Side.VIDEO, false)
        assertPlaying(videoPlaying = true, audioPlaying = false)

        scheduler.advance(599)
        assertPlaying(videoPlaying = true, audioPlaying = false)
        scheduler.advance(1)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(800L, c.currentLagMs())
    }

    @Test
    fun audioStartTimeoutCountsAsAudioFailure() {
        val c = coordinator(timeoutMs = 10_000L)
        c.start()
        c.onRestarted(Side.VIDEO)
        c.onRestarted(Side.AUDIO)
        scheduler.advance(500)
        c.onReady(Side.VIDEO)
        scheduler.advance(9_499)
        assertTrue(listener.restarts.isEmpty())
        scheduler.advance(1)
        assertEquals(listOf(true), listener.restarts)
        assertPlaying(videoPlaying = false, audioPlaying = false)
    }

    @Test
    fun audioErrorAsksForNextLineAndVideoWaits() {
        val c = coordinator()
        c.startBoth()
        c.onError(Side.AUDIO)
        assertEquals(listOf(true), listener.restarts)
        assertPlaying(videoPlaying = false, audioPlaying = false)
    }

    @Test
    fun restartedAudioIsDelayedToMatchStaleVideo() {
        val c = coordinator()
        c.startBoth()
        // 画面从 800 走到 3000，声音一路出错换线，3000 开始加载、3500 就绪
        scheduler.advance(2_200)
        c.onError(Side.AUDIO)
        c.onRestarted(Side.AUDIO)
        scheduler.advance(500)
        c.onReady(Side.AUDIO)
        // 画面落后 3500 - 2200 = 1300，新的声音只落后 500：声音早了 800，停顿 800
        assertPlaying(videoPlaying = true, audioPlaying = false)
        scheduler.advance(800)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(0L, c.currentLagMs())
    }

    @Test
    fun setOffsetTakesEffectWithoutRestart() {
        val c = coordinator()
        c.startBoth()
        c.setOffset(500)
        assertPlaying(videoPlaying = true, audioPlaying = false)
        scheduler.advance(500)
        assertPlaying(videoPlaying = true, audioPlaying = true)

        c.setOffset(200)
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(300)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(200L, c.currentLagMs())
        assertTrue(listener.restarts.isEmpty())
    }

    @Test
    fun liveOffsetsAreUsedWhenBothSidesHaveThem() {
        video.liveBase = 1_000L
        audio.liveBase = 1_300L
        val c = coordinator()
        c.startBoth()
        assertTrue(c.liveMeasured)
        // 声音比画面晚 300：缓存里跳不了，画面停 300
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(300)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(0L, c.currentLagMs())
    }

    @Test
    fun driftCheckCorrectsOnlyBeyondThreshold() {
        video.liveBase = 1_000L
        audio.liveBase = 1_000L
        val c = coordinator()
        c.startBoth()
        assertPlaying(videoPlaying = true, audioPlaying = true)

        // 声音一路悄悄卡了 100 ms（内核没报缓冲）：没超过 150，不管
        audio.liveBase = 1_100L
        scheduler.advance(FusionPlaybackCoordinator.DRIFT_CHECK_INTERVAL_MS)
        assertPlaying(videoPlaying = true, audioPlaying = true)

        // 再卡 200：差 300，下一次复查让领先的画面停 300
        audio.liveBase = 1_300L
        scheduler.advance(FusionPlaybackCoordinator.DRIFT_CHECK_INTERVAL_MS)
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(300)
        assertPlaying(videoPlaying = true, audioPlaying = true)
    }

    @Test
    fun videoRestartWhileRunningRestartsAudioAndIgnoresStaleReady() {
        val c = coordinator()
        c.startBoth()
        scheduler.advance(1_000)
        c.onRestarted(Side.VIDEO)
        assertEquals(listOf(false), listener.restarts)
        assertPlaying(videoPlaying = false, audioPlaying = false)

        // 旧线路补发的就绪不算
        c.onReady(Side.AUDIO)
        scheduler.advance(300)
        c.onReady(Side.VIDEO)
        assertPlaying(videoPlaying = false, audioPlaying = false)

        c.onRestarted(Side.AUDIO)
        scheduler.advance(300)
        c.onReady(Side.AUDIO)
        // 画面早开始加载 300 ms：声音早了 300，停顿 300
        assertPlaying(videoPlaying = true, audioPlaying = false)
        scheduler.advance(300)
        assertPlaying(videoPlaying = true, audioPlaying = true)
    }

    @Test
    fun suspendPausesBothAndCommandsAreReappliedAfterExternalPlay() {
        val c = coordinator()
        c.startBoth()
        c.onSuspendChanged(true)
        assertPlaying(videoPlaying = false, audioPlaying = false)
        c.onSuspendChanged(false)
        assertPlaying(videoPlaying = true, audioPlaying = true)

        // 声音一路缓冲时画面被协调器停着，播放器状态自己放开了画面：重新停住
        c.onBuffering(Side.AUDIO, true)
        video.playExternally()
        c.onSuspendChanged(false)
        assertPlaying(videoPlaying = false, audioPlaying = false)
    }

    @Test
    fun noAudioTimeoutWhileSuspended() {
        val c = coordinator(timeoutMs = 1_000L)
        c.onSuspendChanged(true)
        c.start()
        c.onRestarted(Side.VIDEO)
        c.onRestarted(Side.AUDIO)
        scheduler.advance(5_000)
        assertTrue(listener.restarts.isEmpty())
    }

    @Test
    fun detachLetsVideoPlayOnceReady() {
        val c = coordinator()
        c.start()
        c.onRestarted(Side.VIDEO)
        c.onRestarted(Side.AUDIO)
        c.onError(Side.AUDIO)
        c.detach()
        assertFalse(c.isActive)
        assertFalse(video.playing)

        c.onReady(Side.VIDEO)
        assertTrue(video.playing)
        // 退出后不再管声音一路
        val audioCommands = audio.commands.size
        c.onReady(Side.AUDIO)
        scheduler.advance(20_000)
        assertEquals(audioCommands, audio.commands.size)
    }

    @Test
    fun unreportedStallPausesTheOtherSideAndRealignsWhenPositionMovesAgain() {
        video.trackPosition = true
        audio.trackPosition = true
        val c = coordinator()
        c.startBoth()
        scheduler.advance(1_000)
        assertPlaying(videoPlaying = true, audioPlaying = true)

        // 1800 起声音一路卡住、内核没报缓冲：满 500 ms（2300）当它在缓冲，画面一路停下等，声音一路接着放
        audio.frozen = true
        scheduler.advance(FusionPlaybackCoordinator.STALL_THRESHOLD_MS - 1)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        scheduler.advance(1)
        assertPlaying(videoPlaying = false, audioPlaying = true)

        // 4000 恢复，4050 采到位置在走：画面判停前多走的 500 减去声音已走的 50，画面再停 450
        scheduler.advance(1_700)
        audio.frozen = false
        scheduler.advance(50)
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(449)
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(1)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(0L, c.currentLagMs())
        assertEquals(video.reportedPositionMs(), audio.reportedPositionMs())

        // 对齐后复查不再停
        val videoCommands = video.commands.size
        scheduler.advance(FusionPlaybackCoordinator.DRIFT_CHECK_INTERVAL_MS)
        assertEquals(videoCommands, video.commands.size)
        assertPlaying(videoPlaying = true, audioPlaying = true)
    }

    @Test
    fun kernelBufferingTakesOverAStalledSideWithoutCountingTwice() {
        video.trackPosition = true
        audio.trackPosition = true
        val c = coordinator()
        c.startBoth()
        scheduler.advance(1_000)
        audio.frozen = true
        scheduler.advance(FusionPlaybackCoordinator.STALL_THRESHOLD_MS)
        assertPlaying(videoPlaying = false, audioPlaying = true)

        // 判停后内核自己报了缓冲：照缓冲处理两路都停，判停时扣回的那段不再重复记
        scheduler.advance(200)
        c.onBuffering(Side.AUDIO, true)
        assertPlaying(videoPlaying = false, audioPlaying = false)
        scheduler.advance(1_500)
        audio.frozen = false
        c.onBuffering(Side.AUDIO, false)
        // 画面比声音多走了判停前那 500 ms
        assertPlaying(videoPlaying = false, audioPlaying = true)
        scheduler.advance(500)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(0L, c.currentLagMs())
        assertEquals(video.reportedPositionMs(), audio.reportedPositionMs())
    }

    @Test
    fun slowReportingKernelGetsAWiderStallThreshold() {
        video.trackPosition = true
        video.reportIntervalMs = 500L
        audio.trackPosition = true
        val c = coordinator()
        c.startBoth()
        scheduler.advance(1_000)

        // 画面一路 500 ms 才报一次位置：两个间隔（1 秒）不走才判，判了停声音一路
        video.frozen = true
        scheduler.advance(999)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        scheduler.advance(1)
        assertPlaying(videoPlaying = true, audioPlaying = false)
    }

    @Test
    fun sideHeldByTheCoordinatorIsNotJudgedStalled() {
        video.trackPosition = true
        audio.trackPosition = true
        val c = coordinator(offsetMs = 800)
        c.startBoth()
        assertPlaying(videoPlaying = true, audioPlaying = false)
        scheduler.advance(800)
        assertPlaying(videoPlaying = true, audioPlaying = true)

        val videoCommands = video.commands.size
        val audioCommands = audio.commands.size
        scheduler.advance(FusionPlaybackCoordinator.DRIFT_CHECK_INTERVAL_MS)
        assertEquals(videoCommands, video.commands.size)
        assertEquals(audioCommands, audio.commands.size)
        assertEquals(800L, c.currentLagMs())
    }

    @Test
    fun holdBeyondTheHeldSidesBufferIsReportedOncePerCorrection() {
        video.budget = 1_000L
        val c = coordinator(offsetMs = -3_000)
        c.startBoth()
        assertPlaying(videoPlaying = false, audioPlaying = true)
        assertEquals(listOf(Triple(Side.VIDEO, 3_000L, 1_000L)), listener.holdsBeyondBuffer)

        // 同一轮纠正里因缓冲重新算停顿，不重复报
        scheduler.advance(1_000)
        c.onBuffering(Side.AUDIO, true)
        c.onBuffering(Side.AUDIO, false)
        assertPlaying(videoPlaying = false, audioPlaying = true)
        assertEquals(1, listener.holdsBeyondBuffer.size)
        scheduler.advance(2_000)
        assertPlaying(videoPlaying = true, audioPlaying = true)
        assertEquals(-3_000L, c.currentLagMs())

        // 改偏移是新一轮纠正，再判一次
        c.setOffset(-6_000)
        assertPlaying(videoPlaying = false, audioPlaying = true)
        assertEquals(2, listener.holdsBeyondBuffer.size)
        assertEquals(Triple(Side.VIDEO, 3_000L, 1_000L), listener.holdsBeyondBuffer.last())
    }

    @Test
    fun holdWithinToleranceOrWithoutBudgetIsNotReported() {
        video.budget = 1_000L
        val c = coordinator(offsetMs = -1_400)
        c.startBoth()
        // 多出的 400 ms 在容差内
        assertPlaying(videoPlaying = false, audioPlaying = true)
        assertTrue(listener.holdsBeyondBuffer.isEmpty())
        scheduler.advance(1_400)
        assertPlaying(videoPlaying = true, audioPlaying = true)

        // 改成让声音一路停：它报不出缓冲能力就不判，报得出才判
        c.setOffset(1_000)
        assertPlaying(videoPlaying = true, audioPlaying = false)
        assertTrue(listener.holdsBeyondBuffer.isEmpty())
        audio.budget = 500L
        c.setOffset(1_100)
        assertEquals(listOf(Triple(Side.AUDIO, 2_500L, 500L)), listener.holdsBeyondBuffer)
    }

    @Test
    fun holdBudgetToleratesHalfASecond() {
        assertFalse(FusionPlaybackCoordinator.exceedsHoldBudget(holdMs = 1_500L, budgetMs = 1_000L))
        assertTrue(FusionPlaybackCoordinator.exceedsHoldBudget(holdMs = 1_501L, budgetMs = 1_000L))
        assertFalse(FusionPlaybackCoordinator.exceedsHoldBudget(holdMs = 400L, budgetMs = 0L))
    }
}
