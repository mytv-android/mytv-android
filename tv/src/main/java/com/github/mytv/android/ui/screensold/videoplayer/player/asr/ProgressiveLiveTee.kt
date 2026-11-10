package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.BundledExtractorsAdapter
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

/**
 * 渐进式直播（HTTP-TS / HTTP-FLV，含 udpxy、rtp2httpd 这类没有清单的源）的领先取音，仅 Media3 内核。
 *
 * 服务器按实时推送，没有「未来」数据：可见播放器起播前多缓冲一个提前量（AheadStartBufferGate），
 * 它下载到的字节就比它播放的位置领先这么多。这里经 [TeeDataSource] 拿到可见播放器下载的同一串字节，
 * 在后台线程用与可见播放器配置完全相同的 Media3 解复用（[BundledExtractorsAdapter] + 同样配置的
 * [ExtractorsFactory]）解出选中的音轨，再用 MediaCodec（设备没有对应解码器时用 FFmpeg 扩展）解成 PCM。
 *
 * 解复用器的生命周期与可见播放器一一对应，时间戳因此与可见播放器看到的完全相同，不需要对时：
 * 同一数据源实例（= 可见播放器同一个媒体周期、同一个解复用器）重新打开时沿用解复用器，并与
 * ProgressiveMediaPeriod 一样 init 后 seek(0, 0)；新实例（播放器重建了媒体周期，时间轴从 0 重新起算）
 * 换新的解复用器，并经 [onTimeBaseReset] 通知播放器让领先识别重新开始。
 *
 * 字节交接走 [ProgressiveTeeBuffer]：加载线程只拷贝不等待；解复用落后太多、遇到不支持的内容或解码器，
 * 旁路就整体停掉（[isClosed]），由上层回退到渲染器取音，可见播放本身不受影响。
 * 领先识别每一代经 [ProgressiveTeeAheadDecoder] 接上来取 PCM。
 */
@UnstableApi
class ProgressiveLiveTee(
    /** 可见播放器的主媒体地址：只旁路这个地址的请求 */
    val mainUri: String,
    private val extractorsFactory: ExtractorsFactory,
    scope: CoroutineScope,
    /** 解复用线程上调用：换了新的解复用器，时间轴已从头起算 */
    private val onTimeBaseReset: (ProgressiveLiveTee) -> Unit,
    capacityBytes: Int = ProgressiveTeeBuffer.defaultCapacityBytes(),
) : ProgressiveTeeSink, AutoCloseable {

    /** 取音方：PCM 回调在解复用线程上，失败回调可能在任一线程（含可见播放器的加载线程），都须立即返回 */
    interface Listener {
        fun onTeePcm(frame: AudioFrame)
        fun onTeeFailure(reason: String)
    }

    private class Generation(
        val instanceId: Long,
        val uri: Uri,
        val length: Long,
        val responseHeaders: Map<String, List<String>>,
    )

    private class TrackPreference(val trackId: String?, val language: String?)

    private val logger = Logger.create("ProgressiveLiveTee")
    private val teeBuffer = ProgressiveTeeBuffer<Generation>(capacityBytes)
    private val listener = AtomicReference<Listener?>(null)
    @Volatile private var trackPreference = TrackPreference(null, null)
    @Volatile private var failureReason: String? = null
    private val failureLock = Any()

    /** 旁路已停（失败或关闭）；之后接上来的取音方立即收到失败 */
    val isClosed: Boolean get() = failureReason != null

    init {
        scope.launch(Dispatchers.IO) { demuxLoop() }
    }

    override fun onOpen(
        instanceId: Long,
        dataSpec: DataSpec,
        length: Long,
        responseHeaders: Map<String, List<String>>,
    ): Long {
        if (isClosed || dataSpec.uri.toString() != mainUri) return TeeDataSource.NO_TEE
        rejectOpenReason(dataSpec.position, length, responseHeaders.keys)?.let { reason ->
            fail(reason)
            return TeeDataSource.NO_TEE
        }
        val generation = teeBuffer.beginGeneration(Generation(instanceId, dataSpec.uri, length, responseHeaders))
        return if (generation == ProgressiveTeeBuffer.NO_GENERATION) TeeDataSource.NO_TEE else generation
    }

    override fun onData(generation: Long, buffer: ByteArray, offset: Int, length: Int): Boolean =
        when (teeBuffer.write(generation, buffer, offset, length)) {
            ProgressiveTeeBuffer.WriteResult.ACCEPTED -> true
            ProgressiveTeeBuffer.WriteResult.OVERFLOW -> {
                fail("tee buffer overflow (demuxer fell ${teeBuffer.capacityBytes} bytes behind, or ring allocation failed)")
                false
            }
            ProgressiveTeeBuffer.WriteResult.STALE,
            ProgressiveTeeBuffer.WriteResult.UNAVAILABLE,
            -> false
        }

    /** 接上取音方（一次只有一个，后接的顶替先接的）；优先解码与可见播放器选中的同一音轨 */
    fun attach(listener: Listener, preferredTrackId: String?, preferredLanguage: String?) {
        trackPreference = TrackPreference(preferredTrackId, preferredLanguage)
        this.listener.set(listener)
        failureReason?.let(listener::onTeeFailure)
    }

    fun detach(listener: Listener) {
        this.listener.compareAndSet(listener, null)
    }

    override fun close() = fail(CLOSED_REASON)

    private fun fail(reason: String) {
        synchronized(failureLock) {
            if (failureReason != null) return
            failureReason = reason
        }
        teeBuffer.close()
        // 主动关闭时上层已在换源或回退，不再通知当前取音方；之后接上来的取音方仍由 attach 告知
        if (reason == CLOSED_REASON) return
        logger.w("渐进式直播旁路停止：$reason")
        listener.get()?.onTeeFailure(reason)
    }

    /** 解复用线程：逐代读字节、驱动解复用器；任何异常都只停掉旁路。解码器只在本线程创建与释放 */
    private fun demuxLoop() {
        var session: DemuxSession? = null
        try {
            while (!isClosed) {
                val generation = teeBuffer.awaitNextGeneration(POLL_INTERVAL_MS) ?: continue
                var current = session
                if (current == null || current.instanceId != generation.instanceId) {
                    val timeBaseReset = current?.output?.hasDecodedAudio == true
                    current?.release()
                    current = DemuxSession(generation.instanceId)
                    session = current
                    if (timeBaseReset) {
                        logger.i("渐进式直播旁路：可见播放器重建了媒体周期，换新的解复用器")
                        onTimeBaseReset(this)
                    }
                }
                demuxGeneration(current, generation)
            }
        } catch (e: Throwable) {
            // 含解码器/内存错误：旁路是附属功能，只停掉自己，不能让异常冒到播放器的协程作用域
            fail("demux failed (${e.javaClass.simpleName}: ${e.message})")
        } finally {
            session?.release()
        }
    }

    private fun demuxGeneration(session: DemuxSession, generation: Generation) {
        val reader = GenerationReader()
        try {
            // 与 ProgressiveMediaPeriod 每次打开后的调用相同：init（同一实例沿用已选的解复用器）后 seek(0, 0)
            session.adapter.init(
                reader,
                generation.uri,
                generation.responseHeaders,
                0L,
                generation.length,
                session.output,
            )
            session.adapter.seek(0L, 0L)
            if (!session.extractorLogged) {
                session.extractorLogged = true
                logger.i(
                    "渐进式直播旁路：解复用器 ${session.adapter.underlyingImplementationName}，" +
                        "交接环 ${teeBuffer.capacityBytes / 1024}KB",
                )
            }
            val positionHolder = PositionHolder()
            while (!isClosed) {
                when (session.adapter.read(positionHolder)) {
                    Extractor.RESULT_CONTINUE -> Unit
                    Extractor.RESULT_END_OF_INPUT -> return
                    else -> {
                        // 可见播放器对直播流不会按解复用器要求跳读，跟不上它的读取位置
                        fail("extractor requested a seek")
                        return
                    }
                }
            }
        } catch (e: IOException) {
            // 这一代的连接中途断了（可见播放器重连/重试）：停在半截，等下一代 seek(0, 0) 后接着解
            if (!reader.endReached) throw e
        }
    }

    /** 当前代的字节流；读到下一代起点即本代结束 */
    private inner class GenerationReader : DataReader {
        var endReached = false
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (endReached) return C.RESULT_END_OF_INPUT
            while (true) {
                when (val read = teeBuffer.read(buffer, offset, length, POLL_INTERVAL_MS)) {
                    ProgressiveTeeBuffer.END_OF_GENERATION -> {
                        endReached = true
                        return C.RESULT_END_OF_INPUT
                    }
                    ProgressiveTeeBuffer.UNAVAILABLE -> throw InterruptedIOException("progressive tee closed")
                    ProgressiveTeeBuffer.TIMED_OUT -> if (isClosed) {
                        throw InterruptedIOException("progressive tee closed")
                    }
                    else -> return read
                }
            }
        }
    }

    /** 与可见播放器的一个媒体周期对应：同一个解复用器、同一套音轨输出 */
    private inner class DemuxSession(val instanceId: Long) {
        val adapter = BundledExtractorsAdapter(extractorsFactory)
        val output = TeeExtractorOutput()
        var extractorLogged = false

        fun release() {
            adapter.release()
            output.release()
        }
    }

    /** 只收音轨，其余轨道丢弃；选中的音轨逐采样送解码器 */
    private inner class TeeExtractorOutput : ExtractorOutput {
        private val audioTracks = LinkedHashMap<Int, AudioTrackCapture>()
        private val discarding = DiscardingTrackOutput()
        private var decoder: TeePcmDecoder? = null
        private var decoderFormat: Format? = null

        /** 已解出过音频：换解复用器时据此判断时间轴是否真的重新起算 */
        var hasDecodedAudio = false
            private set

        override fun track(id: Int, type: Int): TrackOutput =
            if (type == C.TRACK_TYPE_AUDIO) {
                audioTracks.getOrPut(id) { AudioTrackCapture(this) }
            } else {
                discarding
            }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) = Unit

        fun onSample(
            track: AudioTrackCapture,
            data: ByteArray,
            offset: Int,
            size: Int,
            timeUs: Long,
            encrypted: Boolean,
        ) {
            if (isClosed || track !== selectedTrack()) return
            val format = track.format ?: return
            if (encrypted) {
                fail("encrypted audio samples")
                return
            }
            val pcmDecoder = decoderFor(format) ?: return
            pcmDecoder.decode(data, offset, size, timeUs, ::emitPcm)
        }

        /** 与可见播放器选中的同一音轨（按轨道 id，其次语言），都没有时取第一条 */
        private fun selectedTrack(): AudioTrackCapture? {
            val preference = trackPreference
            var first: AudioTrackCapture? = null
            var sameLanguage: AudioTrackCapture? = null
            for (track in audioTracks.values) {
                val format = track.format ?: continue
                if (preference.trackId != null && format.id == preference.trackId) return track
                if (sameLanguage == null && preference.language != null && format.language == preference.language) {
                    sameLanguage = track
                }
                if (first == null) first = track
            }
            return sameLanguage ?: first
        }

        private fun decoderFor(format: Format): TeePcmDecoder? {
            val current = decoder
            val currentFormat = decoderFormat
            if (current != null && currentFormat != null && isSameAudioConfig(currentFormat, format)) return current
            current?.close()
            decoder = null
            decoderFormat = null
            val created = MediaCodecPcmDecoder.create(format) ?: FfmpegPcmDecoder.create(format)
            if (created == null) {
                fail("no decoder for ${format.sampleMimeType}")
                return null
            }
            decoder = created
            decoderFormat = format
            logger.i(
                "渐进式直播旁路：音轨 id=${format.id} ${format.sampleMimeType} " +
                    "${format.sampleRate}Hz/${format.channelCount}ch，解码器 ${created.name}",
            )
            return created
        }

        private fun emitPcm(pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
            if (sampleRate <= 0 || channelCount <= 0) return
            val mono = SidecarPcmCaptureProcessor.downmixToMono16k(pcm, sampleRate, channelCount)
            if (mono.isEmpty()) return
            hasDecodedAudio = true
            listener.get()?.onTeePcm(
                AudioFrame(
                    data = mono,
                    sampleRate = SidecarPcmCaptureProcessor.ASR_SAMPLE_RATE,
                    channelCount = 1,
                    ptsUs = ptsUs,
                ),
            )
        }

        fun release() {
            decoder?.close()
            decoder = null
            decoderFormat = null
        }
    }

    /** 攒齐一个采样的字节，交给 [TeeExtractorOutput.onSample]（采样元数据到达时，数据已全部写入） */
    private inner class AudioTrackCapture(private val owner: TeeExtractorOutput) : TrackOutput {
        var format: Format? = null
            private set
        private var pending = ByteArray(INITIAL_SAMPLE_BUFFER_BYTES)
        private var pendingSize = 0

        override fun format(format: Format) {
            this.format = format
        }

        override fun sampleData(
            input: DataReader,
            length: Int,
            allowEndOfInput: Boolean,
            sampleDataPart: Int,
        ): Int {
            // 允许少读：解复用器会按返回值循环补齐，一次最多收 READ_CHUNK_BYTES
            val chunk = min(length, READ_CHUNK_BYTES)
            ensureCapacity(pendingSize + chunk)
            val read = input.read(pending, pendingSize, chunk)
            if (read == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return C.RESULT_END_OF_INPUT
                throw EOFException()
            }
            pendingSize += read
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            ensureCapacity(pendingSize + length)
            data.readBytes(pending, pendingSize, length)
            pendingSize += length
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) {
            // 采样占 [末尾 - offset - size, 末尾 - offset)，其后 offset 字节属于后续采样
            val start = pendingSize - offset - size
            if (size > 0 && start >= 0) owner.onSample(this, pending, start, size, timeUs, cryptoData != null)
            val keep = offset.coerceIn(0, pendingSize)
            System.arraycopy(pending, pendingSize - keep, pending, 0, keep)
            pendingSize = keep
        }

        private fun ensureCapacity(required: Int) {
            if (required <= pending.size) return
            check(required <= MAX_SAMPLE_BUFFER_BYTES) { "audio sample too large: $required bytes" }
            pending = pending.copyOf(max(required, pending.size * 2).coerceAtMost(MAX_SAMPLE_BUFFER_BYTES))
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 200L
        private const val CLOSED_REASON = "closed"
        private const val ICY_METAINT_HEADER = "icy-metaint"
        private const val INITIAL_SAMPLE_BUFFER_BYTES = 8 * 1024
        private const val MAX_SAMPLE_BUFFER_BYTES = 1024 * 1024
        private const val READ_CHUNK_BYTES = 64 * 1024

        /**
         * 主地址这次打开能否旁路：只能从第一个字节起镜像；声明了长度的不是直播（可见播放器按点播处理）；
         * 带 ICY 元数据的流可见播放器会剥掉元数据再解复用，原始字节对不上。能旁路返回 null，否则返回原因。
         */
        internal fun rejectOpenReason(
            position: Long,
            length: Long,
            responseHeaderNames: Collection<String>,
        ): String? = when {
            position != 0L -> "main request opened at byte $position"
            length != C.LENGTH_UNSET.toLong() -> "content length known ($length bytes), not a live stream"
            responseHeaderNames.any { it.equals(ICY_METAINT_HEADER, ignoreCase = true) } -> "ICY metadata stream"
            else -> null
        }

        internal fun isSameAudioConfig(first: Format, second: Format): Boolean =
            first.sampleMimeType == second.sampleMimeType &&
                first.sampleRate == second.sampleRate &&
                first.channelCount == second.channelCount &&
                first.initializationDataEquals(second)
    }
}

/**
 * 领先识别一代在渐进式直播旁路上的取音方。解复用器一直跟着可见播放器的字节流走，每一代（换音轨、seek、
 * 重连）只是重新接上来取 PCM，不另开连接。PTS 就是可见播放器的媒体时间：渐进式源没有直播窗口偏移，
 * ASR 位置即周期位置（见 Media3AsrPlaybackPosition），不需要对时；首帧做一次时钟检查，对不上就报不可用回退。
 */
@UnstableApi
class ProgressiveTeeAheadDecoder(
    private val tee: ProgressiveLiveTee,
    private val scope: CoroutineScope,
    private val playbackPositionUsProvider: () -> Long,
    private val leadTimeUsProvider: () -> Long,
    private val preferredTrackId: String?,
    private val preferredLanguage: String?,
) : MediaAheadDecoder, ProgressiveLiveTee.Listener {

    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set

    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
    override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()

    @Volatile private var closed = false
    @Volatile private var dispatcher: SidecarFrameDispatcher? = null

    /** 首帧时钟检查已通过（只在解复用线程读写） */
    private var clockChecked = false

    override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
        if (closed || dispatcher != null) return
        // 出口与旁路共用：解复用线程只入队不等待，识别管线在 IO 协程里挂起背压；落后可见位置 1 s 以上的帧丢弃
        dispatcher = SidecarFrameDispatcher(
            scope = scope,
            visiblePositionUsProvider = playbackPositionUsProvider,
        ) { frame ->
            decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
            if (frameSink != null) frameSink(frame) else _frames.tryEmit(frame)
        }
        lastIterationSummary = "attached to progressive tee"
        tee.attach(this, preferredTrackId, preferredLanguage)
    }

    override fun onTeePcm(frame: AudioFrame) {
        if (closed || unsupportedReason != null) return
        if (!clockChecked) {
            val visibleUs = playbackPositionUsProvider()
            if (!isClockConsistent(frame.ptsUs, visibleUs, leadTimeUsProvider())) {
                onTeeFailure("clock inconsistent firstPts=${frame.ptsUs}us visible=${visibleUs}us")
                return
            }
            clockChecked = true
            lastIterationSummary = "progressive tee active firstPts=${frame.ptsUs}us visible=${visibleUs}us"
            _events.tryEmit(AheadDecoderEvent.Active)
        }
        dispatcher?.offer(frame)
    }

    override fun onTeeFailure(reason: String) {
        if (closed || unsupportedReason != null) return
        unsupportedReason = reason
        lastIterationSummary = reason
        _events.tryEmit(AheadDecoderEvent.Failure(UnsupportedMediaFailure(reason)))
    }

    /** 字节流跟着可见播放器走（它 seek 时会重新打开主地址），这里不另行定位 */
    override fun seekTo(positionUs: Long) {
        decodedUntilUs = positionUs
    }

    override fun close() {
        closed = true
        tee.detach(this)
        dispatcher?.close()
        dispatcher = null
    }

    companion object {
        /** 首帧最多落后可见位置 1 s */
        internal const val CLOCK_TOLERANCE_BEHIND_US = 1_000_000L

        /** 首帧最多领先可见位置「提前量 + 30 s」 */
        internal const val CLOCK_TOLERANCE_AHEAD_US = 30_000_000L

        /** 首帧时钟检查：首个 PCM 的 PTS 减可见 ASR 位置须落在 [−1 s, 提前量 + 30 s]，否则两边时钟不一致 */
        internal fun isClockConsistent(firstPtsUs: Long, visiblePositionUs: Long, leadTimeUs: Long): Boolean {
            val aheadUs = try {
                Math.subtractExact(firstPtsUs, visiblePositionUs)
            } catch (_: ArithmeticException) {
                return false
            }
            return aheadUs >= -CLOCK_TOLERANCE_BEHIND_US &&
                aheadUs <= leadTimeUs.coerceAtLeast(0L) + CLOCK_TOLERANCE_AHEAD_US
        }
    }
}

/** 旁路音频解码器：送入一个压缩采样，解出的 16 位交错 PCM 经 emit(pcm, 采样率, 声道数, PTS) 送出（可能晚一两个采样） */
private interface TeePcmDecoder : AutoCloseable {
    val name: String

    fun decode(
        data: ByteArray,
        offset: Int,
        size: Int,
        timeUs: Long,
        emit: (ByteArray, Int, Int, Long) -> Unit,
    )

    override fun close()
}

/** 设备 MediaCodec 解码（与可见播放器默认的渲染器一致，优先） */
@UnstableApi
private class MediaCodecPcmDecoder private constructor(
    private val codec: MediaCodec,
    override val name: String,
    private var sampleRate: Int,
    private var channelCount: Int,
) : TeePcmDecoder {
    private val info = MediaCodec.BufferInfo()
    private var floatOutput = false

    override fun decode(
        data: ByteArray,
        offset: Int,
        size: Int,
        timeUs: Long,
        emit: (ByteArray, Int, Int, Long) -> Unit,
    ) {
        var waits = 0
        while (true) {
            drain(emit)
            val index = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (index >= 0) {
                val input = checkNotNull(codec.getInputBuffer(index))
                input.clear()
                check(input.capacity() >= size) { "codec input buffer too small: ${input.capacity()} < $size" }
                input.put(data, offset, size)
                codec.queueInputBuffer(index, 0, size, timeUs, 0)
                break
            }
            check(++waits <= MAX_INPUT_WAITS) { "codec input stalled" }
        }
        drain(emit)
    }

    private fun drain(emit: (ByteArray, Int, Int, Long) -> Unit) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, 0L)
            when {
                index >= 0 -> {
                    val ptsUs = info.presentationTimeUs
                    val pcm = if (info.size > 0) {
                        val output = checkNotNull(codec.getOutputBuffer(index))
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        if (floatOutput) {
                            SidecarPcmCaptureProcessor.convertFloatPcmTo16Bit(output.order(ByteOrder.nativeOrder()))
                        } else {
                            ByteArray(info.size).also { output.get(it) }
                        }
                    } else {
                        null
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (pcm != null) emit(pcm, sampleRate, channelCount, ptsUs)
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = codec.outputFormat
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    floatOutput = format.containsKey(PCM_ENCODING_KEY) &&
                        format.getInteger(PCM_ENCODING_KEY) == AudioFormat.ENCODING_PCM_FLOAT
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                // INFO_OUTPUT_BUFFERS_CHANGED：按下标 getOutputBuffer 取缓冲，不用处理
            }
        }
    }

    override fun close() {
        try {
            codec.stop()
        } catch (_: Exception) {
            // 已出错的解码器 stop 可能抛，照样 release
        }
        codec.release()
    }

    companion object {
        /** 设备上能解这条音轨的解码器（含 Media3 认可的替代 MIME，如 E-AC3-JOC → E-AC3）；没有返回 null */
        fun create(format: Format): MediaCodecPcmDecoder? {
            val sampleMimeType = format.sampleMimeType ?: return null
            val sampleRate = format.sampleRate.takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE
            val channelCount = format.channelCount.takeIf { it > 0 } ?: DEFAULT_CHANNEL_COUNT
            val codecList = try {
                MediaCodecList(MediaCodecList.REGULAR_CODECS)
            } catch (_: Exception) {
                return null
            }
            for (mimeType in listOf(sampleMimeType) + MediaCodecUtil.getAlternativeCodecMimeTypes(format)) {
                val name = try {
                    codecList.findDecoderForFormat(MediaFormat.createAudioFormat(mimeType, sampleRate, channelCount))
                } catch (_: Exception) {
                    null
                } ?: continue
                var codec: MediaCodec? = null
                try {
                    codec = MediaCodec.createByCodecName(name)
                    val mediaFormat = MediaFormatUtil.createMediaFormatFromFormat(format).apply {
                        setString(MediaFormat.KEY_MIME, mimeType)
                        if (!containsKey(MediaFormat.KEY_SAMPLE_RATE)) setInteger(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        if (!containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            setInteger(MediaFormat.KEY_CHANNEL_COUNT, channelCount)
                        }
                        if (!containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, DEFAULT_MAX_INPUT_BYTES)
                        }
                    }
                    codec.configure(mediaFormat, null, null, 0)
                    codec.start()
                    return MediaCodecPcmDecoder(codec, name, sampleRate, channelCount)
                } catch (_: Exception) {
                    codec?.release()
                }
            }
            return null
        }
    }
}

/** 设备没有 MediaCodec 解码器时（如部分盒子的 MPEG-L2、AV3A）用应用自带的 FFmpeg 音频扩展 */
@UnstableApi
private class FfmpegPcmDecoder private constructor(
    private val decoder: FfmpegAudioDecoder,
) : TeePcmDecoder {

    override val name: String get() = decoder.name

    override fun decode(
        data: ByteArray,
        offset: Int,
        size: Int,
        timeUs: Long,
        emit: (ByteArray, Int, Int, Long) -> Unit,
    ) {
        var input = decoder.dequeueInputBuffer()
        var waits = 0
        while (input == null) {
            drain(emit)
            check(++waits <= MAX_INPUT_WAITS) { "ffmpeg decoder input stalled" }
            Thread.sleep(FFMPEG_WAIT_MS)
            input = decoder.dequeueInputBuffer()
        }
        input.ensureSpaceForWrite(size)
        checkNotNull(input.data).put(data, offset, size)
        input.timeUs = timeUs
        input.flip()
        decoder.queueInputBuffer(input)
        drain(emit)
    }

    private fun drain(emit: (ByteArray, Int, Int, Long) -> Unit) {
        while (true) {
            val output = decoder.dequeueOutputBuffer() ?: return
            try {
                val pcm = output.data
                if (!output.isEndOfStream && !output.shouldBeSkipped && pcm != null && pcm.hasRemaining()) {
                    val bytes = ByteArray(pcm.remaining())
                    pcm.duplicate().get(bytes)
                    emit(bytes, decoder.sampleRate, decoder.channelCount, output.timeUs)
                }
            } finally {
                output.release()
            }
        }
    }

    override fun close() {
        decoder.release()
    }

    companion object {
        fun create(format: Format): FfmpegPcmDecoder? {
            if (!FfmpegLibrary.supportsFormat(format)) return null
            return try {
                FfmpegPcmDecoder(
                    FfmpegAudioDecoder(
                        format,
                        FFMPEG_BUFFER_COUNT,
                        FFMPEG_BUFFER_COUNT,
                        if (format.maxInputSize != Format.NO_VALUE) format.maxInputSize else FFMPEG_INPUT_BUFFER_BYTES,
                        /* outputFloat= */ false,
                    ),
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

private const val CODEC_TIMEOUT_US = 10_000L
private const val MAX_INPUT_WAITS = 200
private const val FFMPEG_WAIT_MS = 5L
private const val FFMPEG_BUFFER_COUNT = 16
private const val FFMPEG_INPUT_BUFFER_BYTES = 960 * 6
private const val DEFAULT_MAX_INPUT_BYTES = 64 * 1024
private const val DEFAULT_SAMPLE_RATE = 48_000
private const val DEFAULT_CHANNEL_COUNT = 2

/** MediaFormat.KEY_PCM_ENCODING（API 24 才有常量），用字面值避免低版本内联警告 */
private const val PCM_ENCODING_KEY = "pcm-encoding"
