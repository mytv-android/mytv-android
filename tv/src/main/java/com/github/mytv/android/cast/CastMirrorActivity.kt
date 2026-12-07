package com.github.mytv.android.cast

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import com.github.mytv.core.data.utils.Logger
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 投屏镜像渲染页（AirPlay / Miracast 共用）：SurfaceView + MediaCodec 解码镜像流
 * （AirPlay 按协商编码选 "video/avc" / "video/hevc"，Miracast 只做 AVC），
 * 音频按会话类型解码进 AudioTrack——AirPlay 为 ALAC/AAC-ELD/AAC-LC/PCM，
 * Miracast 为 ADTS AAC；找不到解码器则对应流静音/黑屏，不失败。
 *
 * 数据来源 [CastMirrorBus]（AirPlay 由 CastReceiverService 持有的 [AirPlayNative.Listener]
 * 转发 native 线程回调；Miracast 由 [MiracastSink] 的 TS 解包线程直投），
 * Activity 未就绪期间 Bus 缓存帧（含首个 IDR 所在帧），就绪后补放，
 * 避免错过起始 IDR 导致黑屏直到下一个关键帧。
 *
 * 编解码全部走每流一条 actor 线程（命令队列串行化：配置/喂数据/flush/release 不并发，
 * MediaCodec 非线程安全）。
 *
 * AirPlay 镜像的每包 data 是一帧的**片段**（一片 slice 或若干 NAL），不是完整 access unit：
 * 按 slice 头判断新图起点，把同一帧的多个包拼成一个 AU 再喂 MediaCodec
 * （MediaCodec 约定一个输入 buffer 一个 access unit；静态画面一帧一包不出问题，
 * 动态画面一帧多包时逐包喂会被当成多个不完整帧解出花屏）。
 *
 * A/V 对齐：音频以 AudioTrack.write 堵写为自然节奏（隐式主时钟），视频帧携带 libplay
 * 的 NTP 本地时间戳作 PTS（叠加 AudioTrack 缓冲时延补偿），经解码器透传后在
 * releaseOutputBuffer(index, ptsNs) 按 vsync 定时呈现，不再随到达时刻自由跑。
 */
class CastMirrorActivity : Activity(), SurfaceHolder.Callback {

    /** 渲染管线回调接口（[CastMirrorBus] 锁内调用，实现必须非阻塞：全部入命令队列） */
    interface Sink {
        /** [trimPadding]：发送端把屏幕连同黑边编进固定画布（乐播），渲染时学习并裁掉黑边 */
        fun onVideoStart(
            width: Int,
            height: Int,
            sps: ByteArray,
            pps: ByteArray,
            isH265: Boolean,
            trimPadding: Boolean,
        )
        fun onVideoData(data: ByteArray, ptsUs: Long)
        fun onVideoFlush()
        fun onVideoStop()
        fun onAudioStart(fmtp: String)

        /** 通用 AAC 会话（Miracast：asc 由 ADTS 头推导，采样率/声道来自码流） */
        fun onAudioAacStart(sampleRate: Int, channels: Int, asc: ByteArray)

        fun onAudioData(data: ByteArray, seq: Int)
        fun onAudioFlush()
        fun onAudioSetVolume(volumeDb: Float)
        fun onAudioStop()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pipeline: Pipeline? = null

    /** 视频层容器与 SurfaceView：按画面比例居中留黑边（不拉伸铺满），容器尺寸变化即重排 */
    private var videoContainer: FrameLayout? = null
    private var videoSurfaceView: SurfaceView? = null

    // ---- 画面几何（主线程读写） ----

    /** 画面像素尺寸：解码器实际输出（含裁剪），拿到之前用码流参数集的解析值 */
    private var frameWidth = 0
    private var frameHeight = 0

    /** 本会话是否学习并裁掉发送端编进码流的黑边 */
    private var trimSession = false

    /** 发送端屏幕在画面中的区域（比例：左、上、右、下）；null = 整幅显示 */
    private var contentBounds: FloatArray? = null
    private var paddingDetector: MirrorPaddingDetector? = null
    private var sampleBitmap: Bitmap? = null
    private var samplePixels: IntArray? = null
    private var sampleInFlight = false
    private val sampleRunnable = Runnable { samplePadding() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val surfaceView = SurfaceView(this)
        surfaceView.holder.addCallback(this)
        container.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER,
            ),
        )
        setContentView(container)
        // configChanges 接管旋转/分屏（Activity 不重建）：容器尺寸一变就按新尺寸重排画面
        container.addOnLayoutChangeListener { view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                view.post { layoutVideo() }
            }
        }
        videoContainer = container
        videoSurfaceView = surfaceView
        alive = true
        val p = Pipeline()
        pipeline = p
        CastMirrorBus.attach(p)
    }

    override fun onDestroy() {
        alive = false
        mainHandler.removeCallbacks(sampleRunnable)
        paddingDetector = null
        // 退出镜像页即结束米联会话，避免手机继续推流、后台一直收包
        MilinkRenderer.stopActiveSession()
        CastMirrorBus.detach(pipeline)
        pipeline?.release()
        pipeline = null
        super.onDestroy()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        pipeline?.setSurface(holder.surface)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        pipeline?.setSurface(null)
    }

    /**
     * 视频线程 → 主线程：画面尺寸更新。[newSession]（新参数集）按会话设置决定是否学黑边；
     * 尺寸与先前不同说明画布变了，黑边重新学习。
     */
    private fun postVideoGeometry(width: Int, height: Int, newSession: Boolean, trimPadding: Boolean) {
        if (width <= 0 || height <= 0) return
        mainHandler.post {
            if (isDestroyed) return@post
            val resized = width != frameWidth || height != frameHeight
            frameWidth = width
            frameHeight = height
            if (newSession) trimSession = trimPadding
            if (newSession || resized) restartPaddingDetection()
            layoutVideo()
        }
    }

    private fun restartPaddingDetection() {
        contentBounds = null
        mainHandler.removeCallbacks(sampleRunnable)
        paddingDetector = if (trimSession && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            MirrorPaddingDetector(frameWidth, frameHeight, PADDING_SAMPLE_SIZE)
        } else {
            null
        }
        if (paddingDetector != null) mainHandler.postDelayed(sampleRunnable, PADDING_LEARN_INTERVAL_MS)
    }

    /**
     * 按画面比例居中等比缩放（不拉伸）。学到黑边后改按发送端屏幕区域缩放居中：
     * SurfaceView 可能大于容器，超出部分与剩下的黑边都落在黑底上，等效裁掉。
     */
    private fun layoutVideo() {
        val surfaceView = videoSurfaceView ?: return
        val container = videoContainer ?: return
        if (frameWidth <= 0 || frameHeight <= 0) return
        val viewW = container.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val viewH = container.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val bounds = contentBounds ?: FULL_BOUNDS
        val contentW = frameWidth * (bounds[2] - bounds[0])
        val contentH = frameHeight * (bounds[3] - bounds[1])
        if (contentW <= 0f || contentH <= 0f) return
        val scale = minOf(viewW / contentW, viewH / contentH)
        val w = (frameWidth * scale).roundToInt().coerceAtLeast(1)
        val h = (frameHeight * scale).roundToInt().coerceAtLeast(1)
        val left = (viewW / 2f - (bounds[0] + bounds[2]) / 2f * w).roundToInt()
        val top = (viewH / 2f - (bounds[1] + bounds[3]) / 2f * h).roundToInt()
        val current = surfaceView.layoutParams as? FrameLayout.LayoutParams
        if (current != null && current.width == w && current.height == h && current.gravity == VIDEO_GRAVITY &&
            current.leftMargin == left && current.topMargin == top
        ) {
            return
        }
        surfaceView.layoutParams = FrameLayout.LayoutParams(w, h, VIDEO_GRAVITY).apply {
            leftMargin = left
            topMargin = top
        }
    }

    private fun samplePadding() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) requestPaddingSample()
    }

    /** PixelCopy 抽方形缩略图喂黑边学习器；同一时刻至多一次拷贝在途，复用同一张位图 */
    @RequiresApi(Build.VERSION_CODES.N)
    private fun requestPaddingSample() {
        val detector = paddingDetector ?: return
        if (sampleInFlight || isDestroyed) return
        val surfaceView = videoSurfaceView ?: return
        val bitmap = sampleBitmap
            ?: Bitmap.createBitmap(PADDING_SAMPLE_SIZE, PADDING_SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
                .also { sampleBitmap = it }
        sampleInFlight = true
        // Surface 尚未就绪时 request 抛 IllegalArgumentException，下一轮再取
        val started = runCatching {
            PixelCopy.request(surfaceView, bitmap, { result -> onPaddingSample(detector, bitmap, result) }, mainHandler)
        }.isSuccess
        if (!started) {
            sampleInFlight = false
            scheduleNextSample()
        }
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private fun onPaddingSample(detector: MirrorPaddingDetector, bitmap: Bitmap, result: Int) {
        sampleInFlight = false
        if (isDestroyed) return
        // 拷贝在途时会话/画布已切换：这张图属于旧画面，丢弃
        if (result == PixelCopy.SUCCESS && detector === paddingDetector) {
            val pixels = samplePixels
                ?: IntArray(PADDING_SAMPLE_SIZE * PADDING_SAMPLE_SIZE).also { samplePixels = it }
            bitmap.getPixels(pixels, 0, PADDING_SAMPLE_SIZE, 0, 0, PADDING_SAMPLE_SIZE, PADDING_SAMPLE_SIZE)
            if (detector.feed(pixels)) {
                contentBounds = detector.bounds()
                geometryLog.i(
                    "镜像内容区域 ${contentBounds?.joinToString { "%.3f".format(it) }}" +
                        "（画面 ${frameWidth}x$frameHeight）",
                )
                layoutVideo()
            }
        }
        scheduleNextSample()
    }

    private fun scheduleNextSample() {
        val detector = paddingDetector ?: return
        mainHandler.removeCallbacks(sampleRunnable)
        mainHandler.postDelayed(
            sampleRunnable,
            if (detector.calibrated) PADDING_WATCH_INTERVAL_MS else PADDING_LEARN_INTERVAL_MS,
        )
    }

    // ------------------------------------------------------------------
    // 渲染管线
    // ------------------------------------------------------------------

    private sealed class Cmd {
        class VideoConfig(
            val width: Int,
            val height: Int,
            val sps: ByteArray,
            val pps: ByteArray,
            val isH265: Boolean,
            val trimPadding: Boolean,
        ) : Cmd()
        class VideoData(val data: ByteArray, val ptsUs: Long) : Cmd()
        class VideoSurface(val surface: Surface?) : Cmd()
        object VideoFlush : Cmd()
        object VideoStop : Cmd()
        class AudioConfig(val fmtp: String) : Cmd()
        class AudioAacConfig(val sampleRate: Int, val channels: Int, val asc: ByteArray) : Cmd()
        class AudioData(val data: ByteArray, val seq: Int) : Cmd()
        class AudioVolume(val volumeDb: Float) : Cmd()
        object AudioFlush : Cmd()
        object AudioStop : Cmd()
        object Shutdown : Cmd()
    }

    /**
     * 视频：AVC/HEVC 解码器（h264 csd-0/csd-1 = SPS/PPS，h265 csd-0 = VPS/SPS/PPS，
     * 均含起始码）输出到 Surface，按 PTS 定时呈现。
     * 音频：按 ct 解码（ALAC cookie / AAC ASC 为 AirPlay 固定参数，见 uxplay
     * audio_renderer.c 的 caps 常量），PCM 写 AudioTrack；ct=1 PCM 直写。
     */
    private inner class Pipeline : Sink {

        // ---- 视频 ----
        private var surface: Surface? = null
        private var videoConfig: Cmd.VideoConfig? = null
        private var videoCodec: MediaCodec? = null
        private var videoDisabled = false
        private val videoQueue = LinkedBlockingDeque<Cmd>(VIDEO_QUEUE_CAP)

        /** 解码器就绪前到达的包（镜像页冷启动期间，起始 IDR 就在其中）；就绪后按序补放 */
        private val pendingVideo = ArrayDeque<Cmd.VideoData>()

        /** 本次会话是否已渲染出首帧（诊断用，一次会话只打一条） */
        private var firstFrameRendered = false

        /** 当前解码器报出的可见输出尺寸（未报前为 0；解码器释放即清零） */
        private var outputWidth = 0
        private var outputHeight = 0

        /**
         * 当前 access unit 的拼接缓冲：AirPlay 一帧可能拆成多个包（多片/大 IDR），
         * 攒到下一个"新图起点"再整帧喂解码器；auHasVcl 用于把纯参数集/SEI 包并入下一帧。
         */
        private val auBuffer = ByteArrayOutputStream(64 * 1024)
        private var auHasData = false
        private var auHasVcl = false
        private var auPtsUs = 0L

        // ---- 音视频对齐（NTP 时基） ----
        // 音频走 AudioTrack.write 自然节奏（隐式主时钟，恒定滞后 AudioTrack 缓冲时长），
        // 视频 PTS = libplay NTP 本地时钟（CLOCK_REALTIME µs）换算单调时钟后叠加此时延，
        // 两条流共享同一时基，视频渲染不再随到达时刻自由跑。
        // realtimeToMonoNs：CLOCK_REALTIME → System.nanoTime()（单调，releaseOutputBuffer
        // 定时渲染的时基）的换算偏移，会话开始与 flush 时刷新（两时钟长期漂移可忽略）。
        private var realtimeToMonoNs = 0L

        /** AudioTrack 缓冲时延（音频写入节奏相对采集时刻的恒定滞后），视频 PTS 据此补偿 */
        @Volatile
        private var audioLatencyNs = 0L

        // ---- 音频 ----
        private var audioCodec: MediaCodec? = null
        private var audioTrack: AudioTrack? = null
        private var audioPassthrough = false
        private var audioDisabled = false
        private val audioQueue = LinkedBlockingDeque<Cmd>(AUDIO_QUEUE_CAP)

        // 各流独占的 BufferInfo（线程不共享；且须在下面的线程启动前初始化完毕）
        private val videoBufferInfo = MediaCodec.BufferInfo()
        private val audioBufferInfo = MediaCodec.BufferInfo()

        // 状态字段就绪后再启动消费线程
        private val videoThread = Thread(this::videoLoop, "castmirror-video").apply { start() }
        private val audioThread = Thread(this::audioLoop, "castmirror-audio").apply { start() }

        /** 队列有界：满时丢最旧命令重试（正常情况几乎全是数据帧，即丢旧帧保新帧） */
        private fun enqueue(queue: LinkedBlockingDeque<Cmd>, cmd: Cmd) {
            while (!queue.offerLast(cmd)) {
                queue.pollFirst()
            }
        }

        // ---- Sink 实现（Bus 锁内被调，全部转投命令队列，非阻塞） ----

        override fun onVideoStart(
            width: Int,
            height: Int,
            sps: ByteArray,
            pps: ByteArray,
            isH265: Boolean,
            trimPadding: Boolean,
        ) {
            enqueue(videoQueue, Cmd.VideoConfig(width, height, sps, pps, isH265, trimPadding))
        }

        override fun onVideoData(data: ByteArray, ptsUs: Long) {
            if (!videoDisabled) enqueue(videoQueue, Cmd.VideoData(data, ptsUs))
        }

        override fun onVideoFlush() {
            enqueue(videoQueue, Cmd.VideoFlush)
        }

        override fun onVideoStop() {
            enqueue(videoQueue, Cmd.VideoStop)
        }

        override fun onAudioStart(fmtp: String) {
            enqueue(audioQueue, Cmd.AudioConfig(fmtp))
        }

        override fun onAudioAacStart(sampleRate: Int, channels: Int, asc: ByteArray) {
            enqueue(audioQueue, Cmd.AudioAacConfig(sampleRate, channels, asc))
        }

        override fun onAudioData(data: ByteArray, seq: Int) {
            if (!audioDisabled) enqueue(audioQueue, Cmd.AudioData(data, seq))
        }

        override fun onAudioFlush() {
            enqueue(audioQueue, Cmd.AudioFlush)
        }

        override fun onAudioSetVolume(volumeDb: Float) {
            enqueue(audioQueue, Cmd.AudioVolume(volumeDb))
        }

        override fun onAudioStop() {
            enqueue(audioQueue, Cmd.AudioStop)
        }

        fun setSurface(surface: Surface?) {
            enqueue(videoQueue, Cmd.VideoSurface(surface))
        }

        fun release() {
            // 先清掉积压数据帧（否则音频线程可能要排空数秒的 AudioTrack 写入才轮到 Shutdown）
            clearData(videoQueue)
            clearData(audioQueue)
            enqueue(videoQueue, Cmd.Shutdown)
            enqueue(audioQueue, Cmd.Shutdown)
            videoThread.join(1000)
            audioThread.join(1000)
        }

        // ---- 视频线程 ----

        private fun videoLoop() {
            var running = true
            while (running) {
                val cmd = videoQueue.pollFirst(200, TimeUnit.MILLISECONDS)
                if (cmd == null) {
                    // 客户端停在静帧时不再有输入：缓存中的最后一帧与已解码待呈现的帧仍要交出去
                    flushVideoAu()
                    drainVideoOutput()
                    continue
                }
                when (cmd) {
                    is Cmd.VideoConfig -> {
                        val previous = videoConfig
                        videoConfig = cmd
                        videoDisabled = false // 新会话重试（上一会话解码器创建失败未必代表本次也失败）
                        refreshTimeAnchor()
                        // 分辨率/编码变化（客户端旋转等）需重建解码器，否则沿用旧 csd 会解不出画面
                        if (previous != null &&
                            (previous.isH265 != cmd.isH265 || !previous.sps.contentEquals(cmd.sps))
                        ) {
                            releaseVideoCodec()
                            pendingVideo.clear()
                        }
                        firstFrameRendered = false
                        dropVideoAu()
                        configureVideoIfNeeded()
                        // 沿用的解码器已报过真实输出尺寸就以它为准（参数集解析可能失败或不准）
                        if (outputWidth > 0 && outputHeight > 0) {
                            postVideoGeometry(outputWidth, outputHeight, true, cmd.trimPadding)
                        } else {
                            postVideoGeometry(cmd.width, cmd.height, true, cmd.trimPadding)
                        }
                        flushPendingVideo()
                    }
                    is Cmd.VideoData -> {
                        if (videoCodec == null) {
                            configureVideoIfNeeded()
                            if (videoCodec == null) {
                                // surface/解码器未就绪（镜像页冷启动）：缓存等就绪后补放。
                                // 直接丢弃会把会话起始的 IDR 一起丢掉，后续 P 帧永远解不出画面（黑屏）
                                if (!videoDisabled) bufferPendingVideo(cmd)
                                continue
                            }
                            flushPendingVideo()
                        }
                        queueVideoPacket(cmd.data, cmd.ptsUs)
                        drainVideoOutput()
                    }
                    is Cmd.VideoSurface -> {
                        surface = cmd.surface
                        if (cmd.surface == null) {
                            releaseVideoCodec()
                            pendingVideo.clear()
                            dropVideoAu()
                        } else {
                            configureVideoIfNeeded()
                            flushPendingVideo()
                        }
                    }
                    Cmd.VideoFlush -> {
                        refreshTimeAnchor()
                        pendingVideo.clear()
                        dropVideoAu()
                        firstFrameRendered = false
                        runCatching { videoCodec?.flush() }
                            .onFailure { Log.w(TAG, "video flush failed: ${it.message}") }
                    }
                    Cmd.VideoStop -> {
                        clearData(videoQueue)
                        pendingVideo.clear()
                        dropVideoAu()
                        releaseVideoCodec()
                        videoConfig = null
                        mainHandler.post { finish() }
                    }
                    Cmd.Shutdown -> {
                        pendingVideo.clear()
                        dropVideoAu()
                        releaseVideoCodec()
                        running = false
                    }
                    else -> Unit
                }
            }
        }

        /** 缓存未就绪期间的帧；始终以最近的 IDR 为锚（只留当前 GOP），容量再兜底 */
        private fun bufferPendingVideo(cmd: Cmd.VideoData) {
            val isH265 = videoConfig?.isH265 == true
            if (containsIdr(cmd.data, isH265)) pendingVideo.clear()
            pendingVideo.addLast(cmd)
            while (pendingVideo.size > PENDING_VIDEO_FRAMES) {
                pendingVideo.removeFirst()
            }
        }

        /** 解码器就绪后按序补放缓存包（含起始 IDR），让画面立刻出来 */
        private fun flushPendingVideo() {
            if (videoCodec == null || pendingVideo.isEmpty()) return
            Log.i(TAG, "replaying ${pendingVideo.size} buffered video packets")
            while (pendingVideo.isNotEmpty()) {
                val packet = pendingVideo.removeFirst()
                queueVideoPacket(packet.data, packet.ptsUs)
                drainVideoOutput()
            }
        }

        /**
         * 收一包视频数据并归组到当前 AU：AirPlay 一帧常拆成多包（多片 slice / 大 IDR），
         * 逐包喂 MediaCodec 会把半帧当成一帧解，动态画面必然花屏（静态画面一帧一包才碰巧正常）。
         * 以 slice 头"新图起点"为界收口；纯参数集/SEI 包并入下一帧。
         */
        private fun queueVideoPacket(data: ByteArray, ptsUs: Long) {
            val info = scanVideoPacket(data, videoConfig?.isH265 == true)
            if (info.startsPicture && auHasData && auHasVcl) flushVideoAu()
            if (!auHasData) {
                auPtsUs = ptsUs
                auHasData = true
            }
            auHasVcl = auHasVcl || info.hasVcl
            auBuffer.write(data)
        }

        /** 把攒好的一整帧交给解码器（PTS 取该帧首包的采集时刻） */
        private fun flushVideoAu() {
            if (!auHasData) return
            val au = auBuffer.toByteArray()
            val ptsUs = auPtsUs
            val hasVcl = auHasVcl
            dropVideoAu()
            if (hasVcl && !videoDisabled) feedVideo(au, ptsUs)
        }

        private fun dropVideoAu() {
            auHasData = false
            auHasVcl = false
            auBuffer.reset()
        }

        private fun configureVideoIfNeeded() {
            if (videoCodec != null || videoDisabled) return
            val config = videoConfig ?: return
            val surface = this.surface ?: return
            val mime = if (config.isH265) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
            videoCodec = try {
                val codec = MediaCodec.createDecoderByType(mime)
                val format = MediaFormat.createVideoFormat(
                    mime,
                    config.width.coerceAtLeast(1),
                    config.height.coerceAtLeast(1),
                )
                // libplay 交付 Annex-B；MediaCodec 的 csd 约定同样带起始码。
                // h264：csd-0 = SPS、csd-1 = PPS；h265：csd-0 = VPS+SPS+PPS 整块（pps 恒空）
                format.setByteBuffer("csd-0", ByteBuffer.wrap(config.sps))
                if (!config.isH265) {
                    format.setByteBuffer("csd-1", ByteBuffer.wrap(config.pps))
                }
                codec.configure(format, surface, null, 0)
                codec.start()
                Log.i(TAG, "${if (config.isH265) "HEVC" else "AVC"} decoder configured ${config.width}x${config.height}")
                codec
            } catch (e: Exception) {
                Log.e(TAG, "$mime decoder unavailable, mirror video off: ${e.message}", e)
                videoDisabled = true
                null
            }
        }

        /** CLOCK_REALTIME → 单调时钟（System.nanoTime 基准）换算偏移；会话开始/flush 时刷新 */
        private fun refreshTimeAnchor() {
            realtimeToMonoNs = System.nanoTime() - System.currentTimeMillis() * 1_000_000L
        }

        private fun feedVideo(data: ByteArray, ptsUs: Long) {
            val codec = videoCodec ?: run {
                configureVideoIfNeeded()
                videoCodec ?: return
            }
            try {
                val index = codec.dequeueInputBuffer(10_000)
                if (index < 0) return
                val buffer = codec.getInputBuffer(index) ?: return
                buffer.clear()
                if (buffer.remaining() < data.size) {
                    Log.w(TAG, "video frame ${data.size}B exceeds input buffer ${buffer.remaining()}B, dropped")
                    codec.queueInputBuffer(index, 0, 0, 0, 0)
                    return
                }
                buffer.put(data)
                // NTP 本地时钟（CLOCK_REALTIME µs）→ 单调时钟 µs，再叠加 AudioTrack 缓冲时延；
                // ptsUs<=0（NTP 未同步）退化为到达时刻（旧行为）
                val nowUs = System.nanoTime() / 1000
                val convertedUs = if (ptsUs > 0) {
                    ptsUs + (realtimeToMonoNs + audioLatencyNs) / 1000
                } else {
                    nowUs
                }
                // NTP 时基换算异常时 PTS 可能远在未来，定时呈现会永远不兑现（声画都正常但画面黑），
                // 超出合理前瞻就退化为到达时刻立即呈现
                val ptsUsMono = if (convertedUs in 1..(nowUs + MAX_PTS_LEAD_US)) convertedUs else nowUs
                codec.queueInputBuffer(index, 0, data.size, ptsUsMono, 0)
            } catch (e: Exception) {
                Log.w(TAG, "feedVideo failed: ${e.message}")
                releaseVideoCodec() // 解码器坏死后重建，等下一个 IDR 恢复
            }
        }

        private fun drainVideoOutput() {
            val codec = videoCodec ?: return
            try {
                while (true) {
                    val index = codec.dequeueOutputBuffer(videoBufferInfo, 0)
                    when {
                        // 定时渲染：PTS 传给 surface 按 vsync 对齐呈现（输入 PTS 经解码器透传）。
                        // 过去的时间戳立即渲染（视频落后时的自然降级），未来的进入 surface 排队，
                        // 排满后 dequeueOutput 返回 TRY_AGAIN 形成自然背压。
                        index >= 0 -> {
                            if (!firstFrameRendered) {
                                firstFrameRendered = true
                                Log.i(TAG, "first frame rendered (${videoBufferInfo.size}B)")
                            }
                            codec.releaseOutputBuffer(index, videoBufferInfo.presentationTimeUs * 1000)
                        }
                        index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onVideoOutputFormat(codec.outputFormat)
                        else -> Unit // INFO_OUTPUT_BUFFERS_CHANGED 等，继续排
                    }
                }
            } catch (_: Exception) {
            }
        }

        /**
         * 解码器报出的可见尺寸（优先 crop 矩形，宽高可能是对齐后的缓冲尺寸）才是画面真实比例；
         * 与码流参数集解析值不同（解析失败退回 1920x1080、或解析不准）时以它重排画面
         */
        private fun onVideoOutputFormat(format: MediaFormat) {
            fun intOf(key: String): Int = if (format.containsKey(key)) format.getInteger(key) else -1
            val width = intOf(MediaFormat.KEY_WIDTH)
            val height = intOf(MediaFormat.KEY_HEIGHT)
            val cropLeft = intOf("crop-left")
            val cropRight = intOf("crop-right")
            val cropTop = intOf("crop-top")
            val cropBottom = intOf("crop-bottom")
            val visibleWidth = if (cropLeft >= 0 && cropRight >= cropLeft) cropRight - cropLeft + 1 else width
            val visibleHeight = if (cropTop >= 0 && cropBottom >= cropTop) cropBottom - cropTop + 1 else height
            if (visibleWidth <= 0 || visibleHeight <= 0) return
            if (visibleWidth == outputWidth && visibleHeight == outputHeight) return
            outputWidth = visibleWidth
            outputHeight = visibleHeight
            val config = videoConfig
            geometryLog.i(
                "镜像解码输出 ${visibleWidth}x$visibleHeight" +
                    "（参数集解析 ${config?.width}x${config?.height}）",
            )
            postVideoGeometry(visibleWidth, visibleHeight, false, config?.trimPadding == true)
        }

        private fun releaseVideoCodec() {
            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
            videoCodec = null
            outputWidth = 0
            outputHeight = 0
        }

        // ---- 音频线程 ----

        private fun audioLoop() {
            var running = true
            while (running) {
                val cmd = audioQueue.pollFirst(200, TimeUnit.MILLISECONDS) ?: continue
                when (cmd) {
                    is Cmd.AudioConfig -> configureAudio(cmd.fmtp)
                    is Cmd.AudioAacConfig -> configureAudioAac(cmd)
                    is Cmd.AudioData -> feedAudio(cmd.data)
                    is Cmd.AudioVolume -> audioTrack?.setVolume(linearVolume(cmd.volumeDb))
                    Cmd.AudioFlush -> {
                        runCatching { audioCodec?.flush() }
                        val track = audioTrack
                        if (track != null) {
                            runCatching {
                                track.pause()
                                track.flush()
                                track.play()
                            }
                        }
                    }
                    Cmd.AudioStop -> {
                        clearData(audioQueue)
                        releaseAudio()
                    }
                    Cmd.Shutdown -> {
                        releaseAudio()
                        running = false
                    }
                    else -> Unit
                }
            }
        }

        private fun configureAudio(fmtp: String) {
            releaseAudio()
            audioDisabled = false // 新会话重试（不同 ct 对应不同解码器）
            val ct = fmtp.substringAfter("ct=", "").substringBefore(';').toIntOrNull() ?: -1
            val format = when (ct) {
                2 -> MediaFormat.createAudioFormat(MIME_ALAC, SAMPLE_RATE, CHANNELS).apply {
                    // ALAC magic cookie（uxplay audio_renderer.c alac_caps，44100/16/2 spf=352）
                    setByteBuffer("csd-0", ByteBuffer.wrap(ALAC_COOKIE))
                }
                8 -> MediaFormat.createAudioFormat(MIME_AAC, SAMPLE_RATE, CHANNELS).apply {
                    // AAC-ELD AudioSpecificConfig（uxplay aac_eld_caps：f8e85000，44100/2 spf=480）
                    setByteBuffer("csd-0", ByteBuffer.wrap(AAC_ELD_ASC))
                }
                4 -> MediaFormat.createAudioFormat(MIME_AAC, SAMPLE_RATE, CHANNELS).apply {
                    // AAC-LC AudioSpecificConfig（uxplay aac_lc_caps：1210）
                    setByteBuffer("csd-0", ByteBuffer.wrap(AAC_LC_ASC))
                }
                1 -> null.also { audioPassthrough = true } // PCM 44100/16/2 直写
                else -> {
                    Log.w(TAG, "unsupported audio ct=$ct, audio off")
                    audioDisabled = true
                    null
                }
            }
            if (audioDisabled) return

            val track = buildAudioTrack(SAMPLE_RATE, CHANNELS)
            audioTrack = track
            audioLatencyNs = audioBufferLatencyNs(track, SAMPLE_RATE)
            track.play()

            if (format != null) {
                audioCodec = try {
                    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                    codec.configure(format, null, null, 0)
                    codec.start()
                    Log.i(TAG, "audio decoder configured for ct=$ct")
                    codec
                } catch (e: Exception) {
                    Log.w(TAG, "audio decoder for ct=$ct unavailable, audio off: ${e.message}")
                    audioDisabled = true
                    null
                }
            }
        }

        private fun buildAudioTrack(sampleRate: Int, channels: Int): AudioTrack {
            // 调用方保证 channels∈{1,2}：>2 声道在 configureAudioAac 已拒绝（无降混路径）
            val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT,
            )
            return AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(mask)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes((minBuf * 4).coerceAtLeast(64 * 1024))
                .build()
        }

        /** Miracast AAC：csd-0 为按 ADTS 头推导的 AudioSpecificConfig，解码后 PCM 写 AudioTrack */
        private fun configureAudioAac(cmd: Cmd.AudioAacConfig) {
            releaseAudio()
            // M6 能力通告仅 AAC 立体声（见 MiracastSink AUDIO_CODECS）；>2 声道无降混路径，
            // 硬塞立体声轨会播出乱码，宁可静音（视频不受影响）
            if (cmd.channels !in 1..2) {
                audioDisabled = true
                Log.w(TAG, "AAC ${cmd.channels}ch unsupported (stereo advertised), audio off")
                return
            }
            audioDisabled = false
            val track = buildAudioTrack(cmd.sampleRate, cmd.channels)
            audioTrack = track
            audioLatencyNs = audioBufferLatencyNs(track, cmd.sampleRate)
            track.play()
            audioCodec = try {
                val format = MediaFormat.createAudioFormat(MIME_AAC, cmd.sampleRate, cmd.channels).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(cmd.asc))
                }
                val codec = MediaCodec.createDecoderByType(MIME_AAC)
                codec.configure(format, null, null, 0)
                codec.start()
                Log.i(TAG, "audio decoder configured for AAC rate=" + cmd.sampleRate + " ch=" + cmd.channels)
                codec
            } catch (e: Exception) {
                Log.w(TAG, "AAC decoder unavailable, audio off: " + e.message)
                audioDisabled = true
                null
            }
        }

        private fun feedAudio(data: ByteArray) {
            val track = audioTrack ?: return
            try {
                if (audioPassthrough) {
                    track.write(data, 0, data.size)
                    return
                }
                val codec = audioCodec ?: return
                val index = codec.dequeueInputBuffer(10_000)
                if (index < 0) return
                val buffer = codec.getInputBuffer(index) ?: return
                buffer.clear()
                if (buffer.remaining() < data.size) return
                buffer.put(data)
                codec.queueInputBuffer(index, 0, data.size, 0, 0)
                drainAudioOutput(codec, track)
            } catch (e: Exception) {
                Log.w(TAG, "feedAudio failed: ${e.message}")
                releaseAudio()
            }
        }

        private fun drainAudioOutput(codec: MediaCodec, track: AudioTrack) {
            while (true) {
                val index = codec.dequeueOutputBuffer(audioBufferInfo, 0)
                if (index < 0) return
                val buffer = codec.getOutputBuffer(index)
                if (buffer != null && audioBufferInfo.size > 0) {
                    buffer.position(audioBufferInfo.offset)
                    buffer.limit(audioBufferInfo.offset + audioBufferInfo.size)
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    track.write(bytes, 0, bytes.size)
                }
                codec.releaseOutputBuffer(index, false)
            }
        }

        private fun releaseAudio() {
            runCatching { audioCodec?.stop() }
            runCatching { audioCodec?.release() }
            audioCodec = null
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.release() }
            audioTrack = null
            audioPassthrough = false
            audioLatencyNs = 0L
        }

        /** AudioTrack 缓冲时延（ns）：write 堵写稳态下缓冲恒满，播放滞后写入该时长 */
        private fun audioBufferLatencyNs(track: AudioTrack, sampleRate: Int): Long {
            val frames = track.bufferSizeInFrames
            if (frames <= 0 || sampleRate <= 0) return 0L
            return frames.toLong() * 1_000_000_000L / sampleRate
        }

        private fun clearData(queue: LinkedBlockingDeque<Cmd>) {
            val it = queue.iterator()
            while (it.hasNext()) {
                val c = it.next()
                if (c is Cmd.VideoData || c is Cmd.AudioData) it.remove()
            }
        }
    }

    companion object {
        private const val TAG = "CastMirror"
        private const val MIME_ALAC = "audio/alac"
        private const val MIME_AAC = "audio/mp4a-latm"

        /** 画面尺寸/黑边等几何诊断进运行日志（设置 → 帮助与诊断 → 运行日志） */
        private val geometryLog = Logger.create("CastMirror")

        /** SurfaceView 用左上角 + 外边距定位（学到黑边后可大于容器、外边距为负） */
        private const val VIDEO_GRAVITY = Gravity.TOP or Gravity.LEFT
        private val FULL_BOUNDS = floatArrayOf(0f, 0f, 1f, 1f)

        /** 黑边学习的缩略采样边长与节奏：学习期密、学到后低频盯旋转 */
        private const val PADDING_SAMPLE_SIZE = 160
        private const val PADDING_LEARN_INTERVAL_MS = 250L
        private const val PADDING_WATCH_INTERVAL_MS = 1_000L

        /** 视频/音频命令队列容量（≈3s 帧 / ~7s 音频帧，超限丢旧） */
        private const val VIDEO_QUEUE_CAP = 90
        private const val AUDIO_QUEUE_CAP = 600

        /** 解码器就绪前最多缓存的帧数（≈4s@30fps / 2s@60fps），超出丢最旧 */
        private const val PENDING_VIDEO_FRAMES = 150

        /** PTS 领先当前时刻的合理上限（µs）；超出视为 NTP 时基换算异常，退化为到达时刻 */
        private const val MAX_PTS_LEAD_US = 2_000_000L

        /** AirPlay 音频固定 44100/16/2（raop_handlers.h：所有已支持格式均 44.1kHz） */
        private const val SAMPLE_RATE = 44100
        private const val CHANNELS = 2

        /** uxplay audio_renderer.c 的固定 codec_data 常量（AirPlay 音频参数恒定） */
        private val ALAC_COOKIE = hexToBytes(
            "00000024" + "616c6163" + "00000000" + "00000160" +
                "0010280a" + "0e0200ff" + "00000000" + "00000000" + "0000ac44",
        )
        private val AAC_ELD_ASC = hexToBytes("f8e85000")
        private val AAC_LC_ASC = hexToBytes("1210")

        /** Activity 存活标记（launchIfNeeded 判重） */
        @Volatile private var alive = false

        /** 服务上下文启动镜像页（NEW_TASK；已在前台则不重复拉起） */
        fun launchIfNeeded(context: Context) {
            if (alive) return
            runCatching {
                context.startActivity(
                    Intent(context, CastMirrorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { Log.e(TAG, "launch CastMirrorActivity failed: ${it.message}") }
        }

        /** AirPlay dB 音量（[-144,0]，-144=静音）线性映射到 AudioTrack.setVolume */
        fun linearVolume(volumeDb: Float): Float = when {
            volumeDb <= -30f -> 0f
            volumeDb >= 0f -> 1f
            else -> (volumeDb + 30f) / 30f
        }

        private fun hexToBytes(hex: String): ByteArray =
            ByteArray(hex.length / 2) { i ->
                ((Character.digit(hex[i * 2], 16) shl 4) + Character.digit(hex[i * 2 + 1], 16)).toByte()
            }
    }
}

/**
 * 事件源 → 渲染管线的总线：Activity 未 attach 前缓存会话参数与帧（含起始 IDR），
 * attach 后补放；stop 类事件清缓存（下个会话重新积累）。
 * 事件源两个：AirPlay（libplay native 线程回调）与 Miracast（[MiracastSink] 会话线程），
 * Bus 锁内不阻塞，缓存超限丢旧。
 */
internal object CastMirrorBus {

    private const val TAG = "CastMirrorBus"
    private const val MAX_BUFFERED_VIDEO_FRAMES = 300
    private const val MAX_BUFFERED_AUDIO_FRAMES = 600

    private val lock = Any()

    @Volatile private var sink: CastMirrorActivity.Sink? = null

    private data class VideoCfg(
        val width: Int,
        val height: Int,
        val sps: ByteArray,
        val pps: ByteArray,
        val isH265: Boolean,
        val trimPadding: Boolean,
    )

    /** 缓冲帧连同其 PTS（Miracast 无 NTP 时间戳，ptsUs 恒 0 → 渲染侧退化处理） */
    private data class VideoFrame(val data: ByteArray, val ptsUs: Long)

    /** 音频会话配置：AirPlay 走 fmtp(ct=..)，Miracast 走 ADTS 推导的 AAC 参数 */
    private sealed class AudioCfg {
        data class Fmtp(val fmtp: String) : AudioCfg()
        data class Aac(val sampleRate: Int, val channels: Int, val asc: ByteArray) : AudioCfg()
    }

    private var videoCfg: VideoCfg? = null
    private var audioCfg: AudioCfg? = null
    private val videoFrames = ArrayDeque<VideoFrame>()
    private val audioFrames = ArrayDeque<Pair<ByteArray, Int>>()

    fun attach(newSink: CastMirrorActivity.Sink) {
        synchronized(lock) {
            sink = newSink
            val cfg = videoCfg
            val ac = audioCfg
            val vf = ArrayList(videoFrames)
            val af = ArrayList(audioFrames)
            videoFrames.clear()
            audioFrames.clear()
            Log.i(TAG, "sink attached: replay cfg=${cfg != null} video=${vf.size} audio=${af.size}")
            // Sink 实现非阻塞（入命令队列），锁内补放保证与后续直投的顺序
            if (cfg != null) {
                newSink.onVideoStart(cfg.width, cfg.height, cfg.sps, cfg.pps, cfg.isH265, cfg.trimPadding)
            }
            when (ac) {
                is AudioCfg.Fmtp -> newSink.onAudioStart(ac.fmtp)
                is AudioCfg.Aac -> newSink.onAudioAacStart(ac.sampleRate, ac.channels, ac.asc)
                null -> Unit
            }
            vf.forEach { newSink.onVideoData(it.data, it.ptsUs) }
            af.forEach { newSink.onAudioData(it.first, it.second) }
        }
    }

    fun detach(oldSink: CastMirrorActivity.Sink?) {
        synchronized(lock) {
            if (sink === oldSink) sink = null
        }
    }

    /** [trimPadding]：发送端把屏幕连同黑边编进固定画布（乐播），渲染端学习并裁掉黑边 */
    fun onVideoStart(
        width: Int,
        height: Int,
        sps: ByteArray,
        pps: ByteArray,
        isH265: Boolean,
        trimPadding: Boolean = false,
    ) {
        synchronized(lock) {
            videoCfg = VideoCfg(width, height, sps, pps, isH265, trimPadding)
            videoFrames.clear()
            sink?.onVideoStart(width, height, sps, pps, isH265, trimPadding)
        }
    }

    fun onVideoData(data: ByteArray, ptsUs: Long) {
        synchronized(lock) {
            val s = sink
            if (s == null) {
                // 只保留最近一个 GOP：镜像页冷启动期间帧数可能超过缓冲上限，
                // 若无脑丢最旧，会话起始的 IDR 会被挤掉，补放时就没有关键帧可解（黑屏）
                if (containsIdr(data, videoCfg?.isH265 == true)) videoFrames.clear()
                videoFrames.addLast(VideoFrame(data, ptsUs))
                while (videoFrames.size > MAX_BUFFERED_VIDEO_FRAMES) videoFrames.removeFirst()
            } else {
                s.onVideoData(data, ptsUs)
            }
        }
    }

    fun onVideoFlush() {
        synchronized(lock) { sink?.onVideoFlush() }
    }

    fun onVideoStop() {
        synchronized(lock) {
            videoCfg = null
            videoFrames.clear()
            sink?.onVideoStop()
        }
    }

    fun onAudioStart(fmtp: String) {
        synchronized(lock) {
            audioCfg = AudioCfg.Fmtp(fmtp)
            audioFrames.clear()
            sink?.onAudioStart(fmtp)
        }
    }

    fun onAudioAacStart(sampleRate: Int, channels: Int, asc: ByteArray) {
        synchronized(lock) {
            audioCfg = AudioCfg.Aac(sampleRate, channels, asc)
            audioFrames.clear()
            sink?.onAudioAacStart(sampleRate, channels, asc)
        }
    }

    fun onAudioData(data: ByteArray, seq: Int) {
        synchronized(lock) {
            val s = sink
            if (s == null) {
                audioFrames.addLast(data to seq)
                while (audioFrames.size > MAX_BUFFERED_AUDIO_FRAMES) audioFrames.removeFirst()
            } else {
                s.onAudioData(data, seq)
            }
        }
    }

    fun onAudioFlush() {
        synchronized(lock) { sink?.onAudioFlush() }
    }

    fun onAudioSetVolume(volumeDb: Float) {
        synchronized(lock) { sink?.onAudioSetVolume(volumeDb) }
    }

    fun onAudioStop() {
        synchronized(lock) {
            audioCfg = null
            audioFrames.clear()
            sink?.onAudioStop()
        }
    }
}

/**
 * 帧内是否含 IDR 关键帧 NAL（AVC type 5 / HEVC 19、20）。
 * 镜像流按 GOP 组织，缓冲时以最近一个 IDR 为锚点才不会在冷启动窗口里丢掉关键帧。
 * 起始码兼容 3/4 字节（libplay 输出 4 字节，Miracast ES 两者皆有）。
 */
private fun containsIdr(data: ByteArray, isH265: Boolean): Boolean {
    var i = 0
    while (i + 3 < data.size) {
        val startLen = when {
            data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte() -> 3
            data[i] == 0.toByte() && data[i + 1] == 0.toByte() &&
                data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte() -> 4
            else -> 0
        }
        if (startLen == 0) {
            i++
            continue
        }
        val headerIndex = i + startLen
        if (headerIndex >= data.size) return false
        val header = data[headerIndex].toInt() and 0xFF
        val type = if (isH265) (header shr 1) and 0x3F else header and 0x1F
        if (if (isH265) type == 19 || type == 20 else type == 5) return true
        i = headerIndex
    }
    return false
}

/** 一包 Annex-B 数据的概况：是否含 VCL 片、是否含"新图起点"片 */
private class PacketInfo(val startsPicture: Boolean, val hasVcl: Boolean)

/**
 * 扫描一包 NAL，判断是否是新一帧的起点：AVC 看首个 ue(v) first_mb_in_slice == 0，
 * HEVC 看 first_slice_segment_in_pic_flag == 1。镜像流一帧可拆多包，靠它拼 access unit。
 */
private fun scanVideoPacket(data: ByteArray, isH265: Boolean): PacketInfo {
    var startsPicture = false
    var hasVcl = false
    var i = 0
    while (i + 3 < data.size) {
        val startLen = when {
            data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte() -> 3
            data[i] == 0.toByte() && data[i + 1] == 0.toByte() &&
                data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte() -> 4
            else -> 0
        }
        if (startLen == 0) {
            i++
            continue
        }
        val headerIndex = i + startLen
        if (headerIndex >= data.size) break
        if (isH265) {
            if (headerIndex + 1 < data.size) {
                val type = ((data[headerIndex].toInt() and 0xFF) shr 1) and 0x3F
                if (type <= 31) { // VCL
                    hasVcl = true
                    // 2 字节 NAL 头之后第 1 位即 first_slice_segment_in_pic_flag
                    if (headerIndex + 2 < data.size &&
                        (data[headerIndex + 2].toInt() and 0x80) != 0
                    ) {
                        startsPicture = true
                    }
                }
            }
        } else {
            val type = data[headerIndex].toInt() and 0x1F
            if (type == 1 || type == 2 || type == 5) {
                hasVcl = true
                if (readFirstMbInSlice(data, headerIndex + 1) == 0) startsPicture = true
            }
        }
        i = headerIndex
    }
    return PacketInfo(startsPicture, hasVcl)
}

/** AVC 片头第一个 ue(v)（first_mb_in_slice）；越界返回 -1 */
private fun readFirstMbInSlice(data: ByteArray, start: Int): Int {
    var bitPos = start * 8
    fun bit(): Int {
        if (bitPos ushr 3 >= data.size) throw IndexOutOfBoundsException()
        val v = (data[bitPos ushr 3].toInt() shr (7 - (bitPos and 7))) and 1
        bitPos++
        return v
    }
    return try {
        var zeros = 0
        while (bit() == 0) {
            zeros++
            if (zeros > 31) return -1
        }
        var value = 0
        var k = 0
        while (k < zeros) {
            value = (value shl 1) or bit()
            k++
        }
        (1 shl zeros) - 1 + value
    } catch (_: IndexOutOfBoundsException) {
        -1
    }
}
