package com.github.mytv.android.ui.screensold.videoplayer.player

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.text.Cue
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.lifecycle.viewModelScope
import java.util.Locale
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.network.Ku9Json
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.repositories.iptv.StalkerPlayback
import com.github.mytv.core.data.utils.JSEngine
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.android.ui.screensold.videoplayer.player.tvbus.TVBUS_ERROR_CODE
import com.github.mytv.android.ui.screensold.videoplayer.player.tvbus.TvbusAddress
import com.github.mytv.android.ui.screensold.videoplayer.player.tvbus.TvbusCore
import com.github.mytv.android.ui.screensold.videoplayer.player.tvbus.TvbusEngine
import com.github.mytv.core.util.utils.humanizeAudioChannels
import com.github.mytv.core.util.utils.humanizeBitrate
import com.github.mytv.core.util.utils.humanizeLanguage
import com.github.mytv.core.util.utils.filterBlankValues
import com.github.mytv.core.util.utils.nullIfBlank
import com.github.mytv.core.util.utils.toHeaders
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.TranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.TencentTranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.BaiduTranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.MTranServerTranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.YoudaoTranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.GoogleTranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.MicrosoftTranslationEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.LLMTranslationEngine
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrResult
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrToken
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PtsSubtitleStore
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SentenceBuffer
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.TranslationSentenceStore
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs
import kotlin.math.roundToInt
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadLogSanitizer
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadStateSnapshot
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHeaderPolicy
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpRequestConfig
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SourceGeneration
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.utlis.HttpServer

abstract class VideoPlayer(
    private val coroutineScope: CoroutineScope,
) {
    protected var metadata = Metadata()
    protected var line: ChannelLine? = null
    private val logger = Logger.create("VideoPlayer")
    private var displayModeRequester: DisplayModeRequester? = null
    
    // 动态m3u8相关（JS代码和数据存储在HttpServer，请求时实时生成）
    protected var dynamicM3u8Job: Job? = null // 保留用于其他定时任务

    protected val onCuesListeners = mutableListOf<(ImmutableList<Cue>) -> Unit>()
    private val onASRResultListeners = mutableListOf<(String) -> Unit>()
    private val onAheadStateListeners = mutableListOf<(AheadStateSnapshot) -> Unit>()

    protected var lastCues: ImmutableList<Cue> = ImmutableList.of()
    protected var lastASRText: CharSequence? = null
    protected val ptsStore = PtsSubtitleStore()
    protected val translationStore = TranslationSentenceStore()

    protected var sentenceBuffer: SentenceBuffer? = null
    private var sentenceCollectJob: Job? = null
    /** 词级卡拉OK高亮刷新：门控模式下 token 字幕需随播放位置前进重建 span。
     *  仅当前门控查询命中的 entry 带 tokens 时才触发 triggerCues 重建。 */
    private var karaokeTickJob: Job? = null

    /**
     * 当上游使用真正带 PTS 的 AudioTap（如 Media3 SourceTap、IJK 原生 PCM hook）时打开。
     * 打开后，ASR 文本不再在识别完成时立即显示，而是按播放位置查 ptsStore 显示。
     */
    protected var asrUseGatedDisplay: Boolean = false

    /**
     * 内核自己把文本字幕渲染进视频画面（FSPlayer 等）。此时 SubtitleView 只承载译文与
     * ASR 文本，原文不再重复推给 SubtitleView。
     */
    protected open val rendersTextSubtitlesNatively: Boolean = false
    protected var asrUseVad: Boolean = false
    /** 流式 ASR：true 时一次 feed 即整句结果，SentenceBuffer 走段模式拆分 */
    protected var asrUseStreaming: Boolean = false

    /**
     * 当前播放源已经暴露可用字幕轨后，优先使用原生字幕，ASR 自动字幕不再生效。
     * 按当前播放源锁存，避免轨道列表刷新时短暂重新启用 ASR。
     */
    @Volatile
    private var subtitleTrackAvailable = false

    /**
     * 不跑实时字幕：融合频道的画面一路、声音来自声音一路时（会话在画面一路 prepare 前设上，退回原声、
     * 离开融合频道时放开）。字幕改由声音一路识别，交过来的见 [setFusionAsrText]，跟着听到的声音走。
     */
    internal var asrSuppressed = false

    protected val asrEnabledForCurrentSource: Boolean
        get() = Configs.videoPlayerRealTimeASR && !subtitleTrackAvailable && !asrSuppressed

    /** 融合频道画面一路：声音一路交来的识别字幕，[asrSuppressed] 时代替自己的识别字幕显示 */
    private var fusionAsrText: CharSequence? = null

    /**
     * 融合频道声音一路：每次刷新字幕都把识别字幕（已合好译文；没有为 null）交出去，会话转给画面一路显示。
     * cue 按这一路自己的播放位置出，和听到的声音同步，不用再换算。在 [coroutineScope] 上回调。
     */
    internal var asrTextSink: ((CharSequence?) -> Unit)? = null

    /** 融合频道画面一路：换上声音一路交来的识别字幕（null 清掉），刷新字幕 */
    internal fun setFusionAsrText(text: CharSequence?) {
        if (fusionAsrText == text) return
        fusionAsrText = text
        triggerCues(lastCues)
    }

    /**
     * 不重开流把实时字幕起起来：融合频道退回原声后，画面一路（加载时识别被压着）接着跑识别。
     * 只起不领先的兜底识别（领先要随加载建旁路）；内核做不到返回 false，下一次加载时按设置起。
     */
    internal open fun startAsrWithoutReload(): Boolean = false

    /** 最近一次实测视频码率（bps），换源清零；估缓冲能装多久用 */
    @Volatile
    private var lastRealtimeBitrateBps = 0

    /** 当前源的码率估计（bps）：实测视频码率（没有用声明的）+ 声明的音频码率；都不知道为 null */
    protected val streamBitrateEstimateBps: Long?
        get() {
            val video = lastRealtimeBitrateBps.takeIf { it > 0 }
                ?: metadata.video?.bitrate?.takeIf { it > 0 }
                ?: 0
            val audio = metadata.audio?.bitrate?.takeIf { it > 0 } ?: 0
            return (video.toLong() + audio).takeIf { it > 0 }
        }

    /**
     * 融合频道：这一路从现在起被协调器停住，自己的缓冲还能再装多久（毫秒）。超出的只能压在网络连接里，
     * 可能断流重新起播（「偏移过大」）。按内核的缓冲上限折算，没有可用口径为 null（不判断）。
     * 主线程调用，不碰内核。
     */
    internal open fun fusionHoldBudgetMs(): Long? = null

    /**
     * 融合频道的声音一路：起播前就把 PCM 准备好。IJK 的原生 PCM 回调只能在 prepare 前打开，
     * 之后 [setPcmTap] 才收得到；画面一路看线路的 fusionId，不用另设。其余内核随时订阅都行。
     */
    internal var pcmTapArmed = false

    /**
     * 只放声音：融合频道的声音一路。起播前就告诉内核不要视频（IJK / FS `vn`，MPV `vid=no`，VLC `:no-video`），
     * 一帧视频都不解，也不用挂 Surface。建好实例后、prepare 之前设置。
     * Media3 选轨不读它：构造参数 fusionAudio 在建播放器时就关了视频轨。
     * 没有画面：自带字幕轨不显示、不翻译，也不压实时字幕（识别字幕交给画面一路显示，见 [asrTextSink]）。
     */
    internal var audioOnly = false

    /** 本次加载要不要预先打开原生 PCM 回调（IJK 用） */
    protected val pcmTapArmedForCurrentSource: Boolean
        get() = pcmTapArmed || line?.fusionId != null

    /** 能不能 [setPcmTap]：Media3 / IJK / FS 为真；VLC、MPV、网页内核取不到解码后的 PCM */
    open val pcmTapSupported: Boolean get() = false

    /**
     * 订阅解码后的 PCM（null 退订），和实时字幕互不影响；只有一个订阅者。换线路、重新加载后继续有效，
     * [release] 后作废。没人订阅时不做额外的事。
     */
    open fun setPcmTap(tap: PcmTap?) = Unit

    /**
     * [PcmTap] 时间轴上此刻正在播出的位置（微秒）；还没起播或取不到为 null。主线程调用，
     * 不做可能卡住的原生调用。
     */
    open fun pcmTapPositionUs(): Long? = null

    protected open fun onSubtitleTrackAvailable() = Unit

    @OptIn(UnstableApi::class)
    protected fun triggerCues(cues: ImmutableList<Cue>) {
        // 只放声音：自带字幕轨不显示也不翻译，只出识别字幕
        val subtitleCues = if (audioOnly) ImmutableList.of<Cue>() else cues
        lastCues = subtitleCues
        val translatedSubtitleText = translateSubtitleCues(subtitleCues)
        val asrText: CharSequence? = when {
            subtitleTrackAvailable -> null
            // 融合频道画面一路：自己不识别，显示声音一路交来的
            asrSuppressed -> fusionAsrText
            asrUseGatedDisplay -> queryGatedAsrText(currentAsrPosition)
            else -> lastASRText
        }
        val combinedBuilder = ImmutableList.builder<Cue>()
        // 关闭原文：有译文时只留译文，丢掉原文文本 cue；位图 cue 没有译文可替代，仍然保留
        val hideOriginalText = translatedSubtitleText != null &&
            Configs.videoPlayerASRTranslationHideOriginal
        val translationCue = translatedSubtitleText?.let {
            val builder = Cue.Builder()
                .setText(translationCueText(it))
                .setCollisionAvoidance(Cue.COLLISION_AVOIDANCE_UP)
            if (rendersTextSubtitlesNatively) {
                // 原文由内核画在画面底部，译文上移一行避免叠字。
                builder.setLine(NATIVE_SUBTITLE_TRANSLATION_LINE, Cue.LINE_TYPE_FRACTION)
            }
            builder.build()
        }
        // 译文与原文都贴底，靠向上避让堆叠：先加入的在下方、后加入的被推到它上方。
        // 因此「译文在原文上方」先加原文、后加译文；「译文在原文下方」顺序相反。
        val translationAbove = isTranslationAboveOriginal()
        if (translationCue != null && !translationAbove) combinedBuilder.add(translationCue)
        subtitleCues.forEach {
            if (rendersTextSubtitlesNatively && it.bitmap == null) return@forEach
            if (hideOriginalText && it.bitmap == null) return@forEach
            combinedBuilder.add(it.avoidingCollisionUpward())
        }
        if (translationCue != null && translationAbove) combinedBuilder.add(translationCue)
        asrText?.let {
            combinedBuilder.add(Cue.Builder().setText(it).build())
        }
        val combined = combinedBuilder.build()
        coroutineScope.launch {
            onCuesListeners.forEach { it(combined) }
            asrTextSink?.invoke(asrText)
        }
    }

    /**
     * 文本 cue 打开向上避让：SubtitleView 只对声明了 collisionAvoidance 的 cue 做堆叠，
     * 字幕轨原文默认 NONE，会和后追加的译文落在同一底部位置完全重叠。原文与译文统一标记后，
     * 列表靠后的译文被推到原文之上。位图 cue 按自身 line 定位，不参与避让。
     */
    @OptIn(UnstableApi::class)
    private fun Cue.avoidingCollisionUpward(): Cue =
        if (bitmap == null && collisionAvoidance != Cue.COLLISION_AVOIDANCE_UP) {
            buildUpon().setCollisionAvoidance(Cue.COLLISION_AVOIDANCE_UP).build()
        } else {
            this
        }

    /**
     * 译文样式：RelativeSizeSpan 相对原文缩放，跟随系统/固定字幕字号一起生效；
     * 译文颜色为 0（透明）时不设 span，跟随字幕前景色。
     */
    private fun translationCueText(text: String): CharSequence {
        val scale = Configs.videoPlayerASRTranslationFontScale
        val color = Configs.videoPlayerASRTranslationColor
        if (color == 0 && (scale <= 0f || scale == 1f)) return text
        return SpannableStringBuilder(text).apply {
            if (scale > 0f && scale != 1f) {
                setSpan(RelativeSizeSpan(scale), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (color != 0) {
                setSpan(ForegroundColorSpan(color), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** 「译文在原文上方」：默认译文在原文下方 */
    private fun isTranslationAboveOriginal(): Boolean =
        Configs.videoPlayerASRTranslationPosition == "above"

    /**
     * ASR 原文与译文合成一条 cue 文本，按「译文位置」决定上下顺序，译文段按「译文大小/颜色」渲染。
     * 开启「关闭原文」时只留译文；调用方仅在译文非空时进入，无译文自然回退显示原文。
     */
    private fun withTranslation(original: CharSequence, translation: String): CharSequence {
        val translated = translationCueText(translation)
        if (Configs.videoPlayerASRTranslationHideOriginal) return translated
        return SpannableStringBuilder().apply {
            if (isTranslationAboveOriginal()) {
                append(translated).append("\n").append(original)
            } else {
                append(original).append("\n").append(translated)
            }
        }
    }

    /**
     * Native subtitle tracks from Media3/IJK arrive here as text [Cue]s. Reuse the
     * ASR translation configuration, but keep the source cue untouched and append
     * the translated text as a separate cue after the asynchronous request returns.
     */
    private fun translateSubtitleCues(cues: ImmutableList<Cue>): String? {
        val sourceText = cues.asSequence()
            .mapNotNull { cue ->
                cue.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
            }
            .joinToString("\n")
        if (sourceText.isBlank()) {
            currentSubtitleTranslationKey = null
            return null
        }

        val engineType = Configs.videoPlayerASRTranslationEngine
        val targetLang = Configs.videoPlayerASRTranslationTargetLang
        if (engineType.isBlank() || targetLang.isBlank()) {
            currentSubtitleTranslationKey = null
            return null
        }

        val cacheKey = "$engineType\u0000$targetLang\u0000$sourceText"
        currentSubtitleTranslationKey = cacheKey
        synchronized(subtitleTranslationCache) {
            subtitleTranslationCache[cacheKey]
        }?.let { return it }

        var shouldQueue = false
        synchronized(subtitleTranslationCache) {
            if (subtitleTranslationRequested.add(cacheKey)) {
                shouldQueue = true
            }
        }
        if (shouldQueue) {
            if (getTranslationEngine() != null) {
                ensureTranslationWorker()
                translationChannel.trySend(
                    TranslationTask.Subtitle(
                        text = sourceText,
                        cacheKey = cacheKey,
                        generation = subtitleTranslationGeneration,
                        targetLang = targetLang,
                    ),
                )
            } else {
                synchronized(subtitleTranslationCache) {
                    subtitleTranslationRequested.remove(cacheKey)
                }
            }
        }
        return null
    }

    private fun resetSubtitleTranslationState() {
        subtitleTranslationGeneration += 1L
        currentSubtitleTranslationKey = null
        synchronized(subtitleTranslationCache) {
            subtitleTranslationCache.clear()
            subtitleTranslationRequested.clear()
        }
        lastCues = ImmutableList.of()
    }

    private fun queryGatedAsrEntry(positionMs: Long): Pair<Long, PtsSubtitleStore.Entry>? {
        val playbackPtsUs = positionMs * 1000L
        // 提前 GATED_PREROLL_US 出字幕：按句首 PTS 卡点显示时，字幕总比开口慢半拍
        val lookupPtsUs = playbackPtsUs + GATED_PREROLL_US
        val entry = ptsStore.queryEntry(lookupPtsUs) ?: return null
        val entryPtsUs = entry.first
        if (entryPtsUs > lookupPtsUs) return null
        val entryEndPtsUs = entry.second.endPtsUs.takeIf { it >= entryPtsUs }
        // 云端流式 ASR（百炼/Gemini/Soniox）的整句文本是一次性成批到达的：endPts 只是
        // “文本轮询时刻”，不是语音结束。只按它收起会让每条字幕停留约半秒就消失。
        // 整句字幕至少保留到下一句到来；上限兜底长时间静音，避免旧字幕一直挂着。
        val displayEndPtsUs = maxOf(
            entryEndPtsUs?.plus(GATED_DISPLAY_TAIL_US)
                ?: (entryPtsUs + GATED_FALLBACK_DURATION_US),
            entryPtsUs + GATED_HOLD_UNTIL_NEXT_US,
        )
        if (playbackPtsUs > displayEndPtsUs) return null
        return entry
    }

    private fun queryGatedAsrText(positionMs: Long): CharSequence? {
        val playbackPtsUs = positionMs * 1000L
        val entry = queryGatedAsrEntry(positionMs) ?: return null
        val effectiveEntry = entry.second
        val orig = if (effectiveEntry.tokens.isNotEmpty()) {
            buildKaraokeSpannable(effectiveEntry, playbackPtsUs)
        } else effectiveEntry.text
        val translation = translationStore.queryExact(entry.first)
        return if (translation != null) {
            withTranslation(orig, translation)
        } else orig
    }

    /**
     * 把带 token 时间戳的字幕构造成逐 token 卡拉OK高亮的 Spannable。
     *
     * 已播放(positionUs >= token.ptsUs)的 token 不设 span(继承 SubtitleView 前景色)，
     * 未播放的 token 设半透明灰。token.text 顺序拼接应等于 [entry] 的 text；
     * 若任一 token 在 text 中定位失败(BPE 清洗漂移 / ITN 改写)，整体退回纯色 text 不做错位高亮。
     */
    private fun buildKaraokeSpannable(
        entry: PtsSubtitleStore.Entry,
        positionUs: Long,
    ): CharSequence {
        val text = entry.text
        val sb = SpannableStringBuilder(text)
        var searchFrom = 0
        for (token in entry.tokens) {
            if (token.text.isEmpty()) continue
            val idx = text.indexOf(token.text, searchFrom)
            if (idx < 0) return text // 定位失败：退回纯色整句
            if (positionUs < token.ptsUs) {
                sb.setSpan(
                    ForegroundColorSpan(KARAOKE_UNPLAYED_COLOR),
                    idx, idx + token.text.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            searchFrom = idx + token.text.length
        }
        return sb
    }

    fun queryPtsSubtitle(positionUs: Long): String? {
        return ptsStore.query(positionUs)
    }

    public open fun onCues(listener: (ImmutableList<Cue>) -> Unit) {
        onCuesListeners.add(listener)
    }

    protected fun triggerASRResult(result: AsrResult) {
        if (subtitleTrackAvailable) return
        ensureSentenceBuffer().feed(
            result.text, result.ptsUs, result.endPtsUs, result.isFinal, result.tokens, result.translation,
        )
    }

    protected fun resetASRSentenceState() {
        sentenceCollectJob?.cancel()
        sentenceCollectJob = null
        karaokeTickJob?.cancel()
        karaokeTickJob = null
        sentenceBuffer?.clear()
        sentenceBuffer = null
    }

    private fun ensureSentenceBuffer(): SentenceBuffer {
        sentenceBuffer?.let { return it }
        val buffer = SentenceBuffer(segmentMode = asrUseVad || asrUseStreaming)
        sentenceCollectJob = coroutineScope.launch {
            buffer.sentenceFlow.collect { result ->
                onSentenceComplete(
                    result.sentence,
                    result.ptsUs,
                    result.endPtsUs,
                    result.isFinal,
                    result.tokens,
                    result.translation,
                )
            }
        }
        // 词级卡拉OK高亮刷新：门控模式下随播放位置前进重建 span。
        // 仅在当前门控查询命中的 entry 带 tokens 时才触发，避免无 token 字幕空转。
        if (asrUseGatedDisplay && karaokeTickJob == null) {
            karaokeTickJob = coroutineScope.launch {
                while (true) {
                    delay(KARAOKE_TICK_MS)
                    val hit = queryGatedAsrEntry(currentAsrPosition)?.second?.tokens?.isNotEmpty() == true
                    if (hit) triggerCues(lastCues)
                }
            }
        }
        sentenceBuffer = buffer
        return buffer
    }

    private fun onSentenceComplete(
        sentence: String,
        startPtsUs: Long,
        endPtsUs: Long,
        isFinal: Boolean,
        tokens: List<AsrToken>,
        translation: String?,
    ) {
        if (subtitleTrackAvailable) return
        val gatedAtCompletion = asrUseGatedDisplay
        if (gatedAtCompletion && startPtsUs >= 0) {
            ptsStore.put(startPtsUs, sentence, endPtsUs, tokens)
            if (translation != null) translationStore.put(startPtsUs, translation)
        } else if (!gatedAtCompletion) {
            lastASRText = if (translation != null) withTranslation(sentence, translation) else sentence
        }
        coroutineScope.launch {
            onASRResultListeners.forEach { it(sentence) }
            if (!gatedAtCompletion) triggerCues(lastCues)
        }
        // 翻译只对终态结果做：流式 partial 句子还会继续变化，没必要烧 API
        // 引擎自带译文（Gemini live-translate）时不再调用外部翻译引擎
        if (isFinal && translation == null) {
            translateCompleteSentence(sentence, startPtsUs, gatedAtCompletion)
        }
    }

    private var translationEngine: TranslationEngine? = null

    private sealed interface TranslationTask {
        val text: String

        data class Asr(
            val sentence: String,
            val startPtsUs: Long,
            val gatedDisplay: Boolean,
        ) : TranslationTask {
            override val text: String
                get() = sentence
        }

        data class Subtitle(
            override val text: String,
            val cacheKey: String,
            val generation: Long,
            val targetLang: String,
        ) : TranslationTask
    }

    private val translationChannel = kotlinx.coroutines.channels.Channel<TranslationTask>(
        capacity = kotlinx.coroutines.channels.Channel.UNLIMITED,
    )
    private var translationWorkerJob: Job? = null
    private val subtitleTranslationCache = mutableMapOf<String, String>()
    private val subtitleTranslationRequested = mutableSetOf<String>()
    @Volatile private var currentSubtitleTranslationKey: String? = null
    @Volatile private var subtitleTranslationGeneration = 0L

    private fun ensureTranslationWorker() {
        if (translationWorkerJob != null) return
        translationWorkerJob = coroutineScope.launch(Dispatchers.IO) {
            for (task in translationChannel) {
                val engine = getTranslationEngine() ?: continue
                val targetLang = when (task) {
                    is TranslationTask.Asr -> Configs.videoPlayerASRTranslationTargetLang
                    is TranslationTask.Subtitle -> task.targetLang
                }
                if (targetLang.isBlank()) continue
                val translated = engine.translate(task.text, "auto", targetLang) ?: continue
                when (task) {
                    is TranslationTask.Asr -> {
                        if (subtitleTrackAvailable) continue
                        if (task.gatedDisplay && task.startPtsUs >= 0) {
                            translationStore.put(task.startPtsUs, translated)
                        } else {
                            lastASRText = withTranslation(task.sentence, translated)
                            withContext(Dispatchers.Main) {
                                onASRResultListeners.forEach { it(lastASRText.toString()) }
                                triggerCues(lastCues)
                            }
                        }
                    }
                    is TranslationTask.Subtitle -> {
                        if (task.generation != subtitleTranslationGeneration) continue
                        synchronized(subtitleTranslationCache) {
                            subtitleTranslationCache[task.cacheKey] = translated
                        }
                        withContext(Dispatchers.Main) {
                            if (task.generation == subtitleTranslationGeneration &&
                                task.cacheKey == currentSubtitleTranslationKey
                            ) {
                                triggerCues(lastCues)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun getTranslationEngine(): TranslationEngine? {
        translationEngine?.let { return it }
        val engineType = Configs.videoPlayerASRTranslationEngine
        if (engineType.isBlank()) return null
        val engine = when (engineType) {
            "tencent" -> {
                val secretId = Configs.videoPlayerASRTranslationTencentSecretId
                val secretKey = Configs.videoPlayerASRTranslationTencentSecretKey
                if (secretId.isBlank() || secretKey.isBlank()) null
                else TencentTranslationEngine(secretId, secretKey)
            }
            "baidu" -> {
                val appId = Configs.videoPlayerASRTranslationBaiduAppId
                val secretKey = Configs.videoPlayerASRTranslationBaiduSecretKey
                if (appId.isBlank() || secretKey.isBlank()) null
                else BaiduTranslationEngine(appId, secretKey)
            }
            "mtranserver" -> {
                val url = Configs.videoPlayerASRTranslationMTranServerUrl
                val token = Configs.videoPlayerASRTranslationMTranServerToken
                if (url.isBlank()) null
                else MTranServerTranslationEngine(url, token)
            }
            "youdao" -> {
                val appKey = Configs.videoPlayerASRTranslationYoudaoAppKey
                val appSecret = Configs.videoPlayerASRTranslationYoudaoAppSecret
                if (appKey.isBlank() || appSecret.isBlank()) null
                else YoudaoTranslationEngine(appKey, appSecret)
            }
            "google" -> GoogleTranslationEngine()
            "microsoft" -> {
                val key = Configs.videoPlayerASRTranslationMicrosoftKey
                val region = Configs.videoPlayerASRTranslationMicrosoftRegion
                if (key.isBlank()) null
                else MicrosoftTranslationEngine(key, region)
            }
            "llm" -> {
                val model = Configs.videoPlayerASRTranslationLlmModel
                if (model.isBlank()) null
                else LLMTranslationEngine(
                    endpoint = Configs.videoPlayerASRTranslationLlmEndpoint,
                    protocol = Configs.videoPlayerASRTranslationLlmProtocol,
                    apiKey = Configs.videoPlayerASRTranslationLlmApiKey,
                    model = model,
                    userAgent = Configs.videoPlayerASRTranslationLlmUa,
                    thinking = Configs.videoPlayerASRTranslationLlmThinking,
                )
            }
            else -> null
        }
        translationEngine = engine
        return engine
    }

    private fun translateCompleteSentence(sentence: String, startPtsUs: Long, gatedDisplay: Boolean) {
        if (subtitleTrackAvailable) return
        if (Configs.videoPlayerASRTranslationEngine.isBlank()) return
        if (Configs.videoPlayerASRTranslationTargetLang.isBlank()) return
        ensureTranslationWorker()
        translationChannel.trySend(TranslationTask.Asr(sentence, startPtsUs, gatedDisplay))
    }

    fun onASRResult(listener: (String) -> Unit) {
        onASRResultListeners.add(listener)
    }

    internal fun onAheadState(listener: (AheadStateSnapshot) -> Unit) {
        onAheadStateListeners.add(listener)
    }

    protected fun triggerAheadState(snapshot: AheadStateSnapshot) {
        coroutineScope.launch {
            onAheadStateListeners.forEach { it(snapshot) }
        }
    }

    open fun initialize() {
        clearAllListeners()
    }

    open fun release() {
        playbackActive = false
        playbackBuffering = false
        retryInProgress = false
        retrySameLineJob?.cancel()
        retrySameLineAttempt = 0
        loadTimeoutJob?.cancel()
        cancelInterruptWatchdog()
        displayModeRequester?.restoreDefault()
        clearAllListeners()
        resetASRSentenceState()
        translationStore.clear()
        resetSubtitleTranslationState()
        subtitleTrackAvailable = false
        asrTextSink = null
        translationChannel.close()
        translationWorkerJob?.cancel()
        translationWorkerJob = null
    }

    fun setDisplayModeRequester(requester: DisplayModeRequester?) {
        displayModeRequester = requester
    }
    
    internal var playbackAllowed: () -> Boolean = { true }

    suspend fun getPlayableData(): ExtractedPlayData? {
        currentCoroutineContext().ensureActive()
        if (!playbackAllowed()) throw CancellationException("Playback is not visible")
        line?.let { line ->
            var uri = line.playableUrl
            var headers = buildMap {
                putAll(Configs.videoPlayerHeaders.toHeaders())
                line.httpReferrer.nullIfBlank()?.let { put("Referer", it) }
                line.httpOrigin.nullIfBlank()?.let { put("Origin", it) }
                line.httpCookie.nullIfBlank()?.let { put("Cookie", it) }
                (line.httpUserAgent.nullIfBlank() ?: Configs.videoPlayerUserAgent.nullIfBlank())
                    ?.let { put("User-Agent", it) }
            }.filterBlankValues()

            // ku9-json:// 地址：取 JSON 中的可播放地址与请求头，不执行任何脚本
            if (Ku9Json.isKu9Json(uri)) {
                val ku9JsonData = withContext(Dispatchers.IO) {
                    try {
                        Ku9Json.resolve(uri)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                if (ku9JsonData != null && ku9JsonData.url.isNotBlank()) {
                    logger.i("ku9-json 解析成功: ${ku9JsonData.url}")
                    return ExtractedPlayData(
                        url = ku9JsonData.url,
                        headers = (headers + ku9JsonData.headers).filterBlankValues(),
                    )
                }
                logger.w("ku9-json 解析失败，回退原始地址: $uri")
            }

            // tvbus:// / sop://：P2P 引擎起播后给一个本地 HLS 地址，五个内核都能直接吃。
            // 切回普通源时把引擎当前频道收掉，别让 P2P 在后台白拉。
            if (TvbusAddress.matches(uri)) {
                val config = TvbusCore.parse(line.tvbusCore)
                if (line.tvbusCore != null && config == null) {
                    // 订阅带了 #core# 但解析不出来：多半是 JSON 被截断，明说比闷头用公开引擎好
                    triggerError(PlaybackException("TVBus 配置解析失败", TVBUS_ERROR_CODE))
                    return null
                }
                if (!TvbusEngine.ensureReady(config)) {
                    triggerError(PlaybackException("TVBus 引擎未就绪", TVBUS_ERROR_CODE))
                    return null
                }
                return try {
                    val playbackUrl = TvbusEngine.play(uri, config)
                    logger.i("tvbus 起播成功: $playbackUrl")
                    ExtractedPlayData(url = playbackUrl, headers = headers)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    triggerError(PlaybackException("TVBus 起播失败: ${e.message}", TVBUS_ERROR_CODE))
                    logger.e("TVBus 起播失败: ${e.message}", e)
                    null
                }
            } else if (TvbusEngine.isChannelActive) {
                TvbusEngine.stopChannel()
            }

            if (line.hybridType == ChannelLine.HybridType.StalkerPortal) {
                val streamCmd = uri
                val portalEndpoint = line.httpReferrer ?: ""
                val mac = line.httpCookie ?: ""
                var token = line.httpOrigin ?: ""
                // 旧缓存把命令 id 存在 licenseKey 里，兼容回退
                val streamId = line.stalkerStreamId ?: line.licenseKey?.toString() ?: ""

                // 门户明确标记无需临时链接时直接播放静态 cmd
                val staticUrl = if (line.stalkerNeedsCreateLink == false) {
                    StalkerPlayback.playableStaticUrl(streamCmd)
                } else {
                    null
                }

                if (staticUrl != null) {
                    uri = staticUrl
                } else if (portalEndpoint.isNotEmpty() && mac.isNotEmpty()) {
                    try {
                        val result = StalkerPlayback.resolveLink(
                            endpoint = portalEndpoint,
                            mac = mac,
                            token = token,
                            cmd = streamCmd,
                            streamId = streamId,
                            proxyUri = resolveEffectiveProxy(portalEndpoint),
                        )
                        uri = result.url
                        token = result.token
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        currentCoroutineContext().ensureActive()
                        triggerError(PlaybackException("Stalker Portal create_link failed: ${e.message}", 10096))
                        logger.e("Stalker Portal create_link failed: ${e.message}", e)
                        return null
                    }
                }

                // 解析后的流地址才代表真实主机：门户凭据只发给同主机，
                // 跨主机（或 https→http 降级）不携带 MAC/token
                headers = headers - "Origin" - "Cookie" - "Referer" - "Authorization"
                if (StalkerPlayback.isSamePortalHost(portalEndpoint, uri)) {
                    headers = headers + StalkerPlayback.streamHeaders(
                        endpoint = portalEndpoint,
                        mac = mac,
                        token = token,
                        userAgent = line.httpUserAgent,
                    )
                }
            }
            else if (line.hybridType == ChannelLine.HybridType.WebViewVideo) {
                // WebViewVideo: 从网页中提取视频链接
                // 分隔符 (\?|&) 命中后由 .* 吃掉整个查询串；不能写成 (\?|&.*)，否则 ? 分支只匹配问号本身，查询参数会被截断
                val videoRegex = Regex(
                    """http((?!http).){20,}\.(m3u8|mp4|avi|wmv|rm|rmvb|mkv|f4v|fiv)((\?|&).*|$)""",
                    RegexOption.IGNORE_CASE
                )

                // 第一步：尝试直接 fetch HTML 提取（适用于静态页面）
                try {
                    val htmlContent = withContext(Dispatchers.IO) {
                        uri.request(Globals.context, { builder ->
                            headers.forEach { (key, value) ->
                                builder.addHeader(key, value)
                            }
                            builder
                        }) { body ->
                            body.string()
                        }
                    } ?: ""

                    if (htmlContent.isNotBlank()) {
                        val match = videoRegex.find(htmlContent)
                        if (match != null) {
                            val videoUrl = match.value
                            logger.i("WebViewVideo: 从静态HTML中提取到视频链接: $videoUrl")
                            return ExtractedPlayData(url = videoUrl, headers = headers.filterBlankValues())
                        }
                        logger.i("WebViewVideo: 静态HTML中未找到视频链接，尝试WebView加载提取")
                    } else {
                        logger.i("WebViewVideo: 网页内容为空，尝试WebView加载提取")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    logger.i("WebViewVideo: 直接获取网页内容失败: ${e.message}，尝试WebView加载提取")
                }

                // 第二步：使用 WebView 加载页面并拦截网络请求提取视频链接
                try {
                    val webViewVideoUrl = extractVideoUrlWithWebView(uri, headers, videoRegex)
                    if (webViewVideoUrl != null) {
                        logger.i("WebViewVideo: 通过WebView加载提取到视频链接: $webViewVideoUrl")
                        return ExtractedPlayData(url = webViewVideoUrl, headers = headers.filterBlankValues())
                    } else {
                        logger.i("WebViewVideo: WebView加载后仍未提取到视频链接，回退到WebView模式")
                        triggerFallbackToWebView(uri)
                        return null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    logger.i("WebViewVideo: WebView加载提取失败: ${e.message}，回退到WebView模式")
                    triggerFallbackToWebView(uri)
                    return null
                }
            }
            else if (line.hybridType == ChannelLine.HybridType.JavaScript) {
                var sdata = ""
                uri.split("?").let { parts ->
                    if (parts.size > 1) {
                        uri = parts[0]
                        sdata = parts[1]
                    }
                }
                // 解析JavaScript链接
                val jsCode = try {
                    withContext(Dispatchers.IO) {
                        uri.request(Globals.context, { builder ->
                            headers.forEach { (key, value) ->
                                builder.addHeader(key, value)
                            }
                            builder
                        }) { body ->
                            body.string()
                        }
                    } ?: ""
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    triggerError(PlaybackException("Failed to fetch JavaScript code: ${e.message}", 10086))
                    logger.e("Failed to fetch JavaScript code: ${e.message}", e)
                    return null
                }
                if (jsCode.isBlank()) {
                    triggerError(PlaybackException("JavaScript code is empty", 10087))
                    logger.e("JavaScript code is empty")
                    return null
                }
                try {
                    val playData = withContext(Dispatchers.IO) {
                        val jsonStr = JSEngine().executeJSString(jsCode, sdata).trim()
                        currentCoroutineContext().ensureActive()
                        val json = Globals.json.parseToJsonElement(jsonStr).jsonObject
                        // error/m3u8 为 JSON null 时 content 会得到字符串 "null"，
                        // 一个被当成异常消息抛出、一个被当成有效播放列表；contentOrNull 对 JsonNull 返回 null
                        val error = json.get("error")?.jsonPrimitive?.contentOrNull
                        if (error != null) {
                            throw Exception("$error")
                        }
                        
                        // 判断返回的是URL还是m3u8文本
                        val m3u8Content = json["m3u8"]?.jsonPrimitive?.contentOrNull
                        if (!m3u8Content.isNullOrBlank()) {
                            // 返回的是m3u8文本，存储JS代码和数据到HttpServer（请求时实时生成）
                            logger.i("JS返回m3u8文本内容，长度: ${m3u8Content.length}")
                            logger.i("m3u8内容前200字符: ${m3u8Content.take(200)}")
                            HttpServer.setDynamicM3u8JsInfo(jsCode, sdata)
                            
                            val m3u8Url = HttpServer.getDynamicM3u8Url()
                            logger.i("动态m3u8播放URL: $m3u8Url")

                            // 播放列表走本机HttpServer，但分片是CDN绝对地址，
                            // 需把JS返回的请求头一并透传给播放器，否则分片请求缺少Referer/UA
                            val headersMap = parseReturnedHeaders(json["headers"])
                            ExtractedPlayData(
                                url = m3u8Url,
                                headers = (headers + headersMap).filterBlankValues(),
                                m3u8Content = m3u8Content,
                                jsCode = jsCode,
                                jsData = sdata,
                                isDynamicM3u8 = true
                            )
                        } else {
                            // 返回的是URL
                            // url 为 JSON null 时 content 会得到字符串 "null"，被当成有效地址；
                            // contentOrNull 对 JsonNull 返回 null
                            val url = json["url"]?.jsonPrimitive?.contentOrNull
                            if (url.isNullOrBlank()) {
                                throw Exception("JS返回结果缺少url或m3u8字段")
                            }
                            val headersMap = parseReturnedHeaders(json["headers"])
                            ExtractedPlayData(
                                url = url,
                                headers = (headers + headersMap).filterBlankValues(),
                                isDynamicM3u8 = false
                            )
                        }
                    }
                    return playData
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    triggerError(PlaybackException("JavaScript execution failed: ${e.message}", 10088))
                    logger.e("JavaScript execution failed: ${e.message}", e)
                    return null
                }
            }
            // 只有 http(s) 能把 userInfo 拆成 Authorization 请求头；rtsp 等内核原生协议的
            // 认证（libavformat ff_rtsp_auth_create / libvlc / Media3 RtspMessageUtil）都是
            // 自己从地址里的 user:pass@ 解析，请求头对它们无效，凭据必须留在地址上
            val scheme = uri.substringBefore("://").lowercase()
            val authority = uri.substringAfter("://").substringBefore("/")
            if (scheme == "http" || scheme == "https") {
                if (authority.contains("@")) {
                    val userInfo = authority.substringBefore("@")
                    if (userInfo.contains(":")) {
                        val (user, pass) = userInfo.split(":", limit = 2)
                        val auth = android.util.Base64.encodeToString(
                            "$user:$pass".toByteArray(),
                            android.util.Base64.NO_WRAP
                        )
                        headers = headers + mapOf("Authorization" to "Basic $auth")
                    }
                    uri = uri.replace("$userInfo@", "")
                }
            }
            if(Configs.videoPlayerExtractHeaderFromLink){
                val regex = Regex("""([^=]+)=(?:"([^"]*)"|([^|]*))""")
                val groups = uri.split("|")
                var flag_firstvaildgroup = false
                if (groups.size > 1 && regex.find(groups[1]) != null) {
                    uri = groups[0]
                    headers = (headers + groups.drop(1).mapNotNull {
                        val match = regex.find(it)
                        if (match != null) {
                            val key = match.groupValues[1]
                            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
                            key to value
                        } else {
                            null
                        }
                    }.toMap()).filterBlankValues()
                }
            }

            // YouTube URL 自动提取可播放流地址
            if (YoutubeExtractor.isYoutubeUrl(uri)) {
                try {
                    val playableUrl = YoutubeExtractor.extract(uri)
                    if (playableUrl.isNotBlank()) {
                        return ExtractedPlayData(url = playableUrl, headers = emptyMap())
                    } else {
                        triggerError(PlaybackException("YouTube: 未找到可播放的流", 10097))
                        return null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    triggerError(PlaybackException("YouTube 提取失败: ${e.message}", 10098))
                    logger.e("YouTube 提取失败: ${e.message}", e)
                    return null
                }
            }

            return ExtractedPlayData(url = uri, headers = headers.filterBlankValues())
        }
        return null
    }

    /**
     * 是否是 SOCKS 代理（socks / socks4 / socks5 / socks5h）。
     *
     * FFmpeg（IJK 与 FSPlayer 同源）的 http_proxy 只接受 `http://` 前缀：
     * `http_open_cnx_internal` 与 `tls_open` 都用 `av_strstart(proxy_path, "http://")` 判定，
     * 且 libavformat 里根本没有 SOCKS 协议，填 socks:// 会被静默忽略、直连目标。
     */
    protected fun isSocksProxy(proxy: String): Boolean =
        proxy.startsWith("socks", ignoreCase = true)

    /**
     * 解析有效的代理地址
     * 优先级: 代理规则列表匹配 > 线路级代理 > 订阅源的全局代理 > 设置的全局代理
     */
    protected fun resolveEffectiveProxy(url: String): String? {
        // 1. 尝试正则匹配代理规则列表
        for (rule in Configs.videoPlayerProxyRuleList.list) {
            try {
                if (Regex(rule.pattern).containsMatchIn(url)) {
                    return rule.proxy.ifBlank { null }
                }
            } catch (_: Exception) {
                // 忽略无效的正则
            }
        }

        // 2. 线路级代理（聚合配置的线路继承来源子源的代理）
        line?.httpProxy?.takeIf { it.isNotBlank() }?.let { return it }

        // 3. 订阅源的全局代理
        val iptvSourceProxy = Configs.iptvSourceCurrent.httpProxy
        if (!iptvSourceProxy.isNullOrBlank()) {
            return iptvSourceProxy
        }

        // 4. 回退全局代理
        return Configs.videoPlayerProxy.ifBlank { null }
    }

    /**
     * Build a [PlayerHttpRequestConfig] from [playData] so that Media3 playback and
     * ahead consumers share the same HTTP stack (DNS, proxy, cookie jar, timeouts,
     * inherited headers, hosts rules).
     *
     * Uses [AheadLogSanitizer] for any URI logging to ensure query strings
     * (which may contain tokens or session IDs) are never logged.
     */
    protected fun buildPlayerHttpRequestConfig(playData: ExtractedPlayData): PlayerHttpRequestConfig {
        val proxyUri = resolveEffectiveProxy(playData.url)
        val sourceUri = java.net.URI(playData.url)
        logger.i("buildPlayerHttpRequestConfig: ${AheadLogSanitizer.describe(SourceGeneration(0L), sourceUri)}")
        return PlayerHttpRequestConfig(
            sourceUri = playData.url,
            inheritedHeaders = playData.headers,
            sensitiveHeaderNames = PlayerHeaderPolicy.sensitiveHeaderNames(playData.headers),
            hosts = line?.hosts ?: emptyMap(),
            proxyUri = proxyUri,
            connectTimeoutMs = Configs.videoPlayerLoadTimeout,
            readTimeoutMs = Configs.videoPlayerLoadTimeout,
        )
    }

    open fun prepare(line: ChannelLine){
        this.line = line
        playbackActive = false
        playbackBuffering = false
        retryInProgress = false
        retrySameLineJob?.cancel()
        // 注意：不在此重置 retrySameLineAttempt。同线路重试复用本方法重新起播，
        // 若在此清零，重试计数永远到不了上限（日志恒为「1/N」），失败线路无限循环重试。
        // 新播放目标建立时由 VideoPlayerState.prepare 调用 resetSameLineRetryCount() 重置。
        cancelInterruptWatchdog()
        subtitleTrackAvailable = false
        lastRealtimeBitrateBps = 0
        // 停止之前的动态m3u8刷新任务（不清除HttpServer数据，避免竞态条件下新数据尚未设置就被清除）
        cancelDynamicM3u8Refresh()
        // 换台清空兜底文本，避免上一频道字幕残留后被门控降级误显示
        lastASRText = null
        resetSubtitleTranslationState()
        onLoadStartedListeners.forEach { it() }
    }

    abstract fun play()

    abstract fun pause()

    /**
     * 追回直播边缘：网络直播被生命周期暂停过久（见 VideoPlayerState.resumeAfterLifecycle）
     * 后恢复时调用，把播放位置拉回源的当前实时点，而不是从暂停时的旧缓冲继续追赶。
     * 默认实现重新 prepare 当前线路（IJK/VLC 起播即实时）；自带直播边缘概念的内核
     * （Media3 自适应直播窗口）override 为 seek 直播边缘以免重连。
     * 实现须保证调用后播放处于进行状态。
     */
    open fun resumeLive() {
        line?.let {
            logger.i("生命周期暂停过久，重连追回直播边缘: ${it.name}")
            prepare(it)
        }
    }

    abstract fun seekTo(position: Long)

    abstract fun setVolume(volume: Float)

    abstract fun getVolume(): Float

    abstract fun setSpeed(speed: Float)

    abstract fun getSpeed(): Float

    open fun stop() {
        playbackActive = false
        playbackBuffering = false
        retryInProgress = false
        retrySameLineJob?.cancel()
        retrySameLineAttempt = 0
        loadTimeoutJob?.cancel()
        cancelInterruptWatchdog()
        currentPosition = 0L
        currentAsrPosition = 0L
        // 停止动态m3u8刷新任务
        stopDynamicM3u8Refresh()
        // 清理句子缓冲，下一路（可能切换 segmentMode 的模型）重新创建
        resetASRSentenceState()
    }

    abstract fun selectVideoTrack(track: Metadata.Video?)

    abstract fun selectAudioTrack(track: Metadata.Audio?)

    abstract fun selectSubtitleTrack(track: Metadata.Subtitle?)

    abstract fun setVideoSurfaceView(surfaceView: SurfaceView)

    abstract fun setVideoTextureView(textureView: TextureView)

    /** Set a raw video surface used by the shared GLES enhancement output. */
    open fun setVideoSurface(surface: Surface?) {}

    /** Update the raw video surface size used by native vout implementations. */
    open fun setVideoSurfaceSize(width: Int, height: Int) {}

    abstract fun setSubtitleSurfaceView(surfaceView: SurfaceView)

    abstract fun setSubtitleTextureView(textureView: TextureView)

    abstract fun setSurfaceFrameRate(frameRate: Float)

    /** Re-bind the cached SurfaceView/TextureView to the underlying player engine.
     *  Called when the Surface is recreated after the app returns from background. */
    abstract fun reattachSurface()

    private var loadTimeoutJob: Job? = null
    private var interruptJob: Job? = null
    private var currentPosition = 0L
    private var currentAsrPosition = 0L
    @Volatile private var playbackActive = false
    @Volatile private var playbackBuffering = false
    @Volatile private var retryInProgress = false
    @Volatile private var interruptGeneration = 0L

    /** 本次播放已渲染的视频帧数，由上报渲染帧的内核（Media3 帧元数据回调）逐帧累加。
     *
     *  画面冻结但音频继续播时播放位置仍在走，只看位置的停滞看门狗永远等不到重试；
     *  此时解码器或渲染链路已经停摆，只有帧计数能看出异常。取 0 表示内核不上报渲染帧
     *  （纯音频频道、隧道解码、IJK/VLC 内核），退回只看位置的老逻辑。 */
    @Volatile
    protected var videoFramesRendered: Long = 0L

    /** 上一次位置采样时看到的帧计数，用于判断这一轮 50ms 内有没有出新帧 */
    private var videoFramesAtLastPositionTick = 0L

    private val onResolutionListeners = mutableListOf<(width: Int, height: Int) -> Unit>()
    private val onErrorListeners = mutableListOf<(error: PlaybackException?) -> Unit>()
    private val onReadyListeners = mutableListOf<() -> Unit>()
    private val onBufferingListeners = mutableListOf<(buffering: Boolean) -> Unit>()
    private val onPreparedListeners = mutableListOf<() -> Unit>()
    private val onLoadStartedListeners = mutableListOf<() -> Unit>()
    private val onIsPlayingChanged = mutableListOf<(isPlaying: Boolean) -> Unit>()
    private val onDurationChanged = mutableListOf<(duration: Long) -> Unit>()
    private val onCurrentPositionChanged = mutableListOf<(position: Long) -> Unit>()
    private val onMetadataListeners = mutableListOf<(metadata: Metadata) -> Unit>()
    private val onRealtimeBitrateListeners = mutableListOf<(bps: Int) -> Unit>()
    private val onRealtimeFrameRateListeners = mutableListOf<(fps: Float) -> Unit>()
    private val onInterruptListeners = mutableListOf<() -> Unit>()
    private val onPlaybackEndedListeners = mutableListOf<() -> Unit>()
    private val onFallbackToWebViewListeners = mutableListOf<(String) -> Unit>()
    private val onAsrAheadLeadListeners = mutableListOf<(leadMs: Long?) -> Unit>()

    /** 上一次上报的实际领先量与上报时刻（毫秒），按 [ASR_AHEAD_LEAD_REPORT_INTERVAL_MS] 节流 */
    private var lastAsrAheadLeadMs: Long? = null
    private var lastAsrAheadLeadReportAtMs = Long.MIN_VALUE

    private fun clearAllListeners() {
        onResolutionListeners.clear()
        onErrorListeners.clear()
        onReadyListeners.clear()
        onBufferingListeners.clear()
        onPreparedListeners.clear()
        onLoadStartedListeners.clear()
        onIsPlayingChanged.clear()
        onDurationChanged.clear()
        onCurrentPositionChanged.clear()
        onMetadataListeners.clear()
        onRealtimeBitrateListeners.clear()
        onRealtimeFrameRateListeners.clear()
        onInterruptListeners.clear()
        onPlaybackEndedListeners.clear()
        onFallbackToWebViewListeners.clear()
        onAsrAheadLeadListeners.clear()
        onASRResultListeners.clear()
        onAheadStateListeners.clear()
    }

    protected fun triggerResolution(width: Int, height: Int) {
        coroutineScope.launch {
            onResolutionListeners.forEach { it(width, height) }
        }
    }

    protected fun triggerError(error: PlaybackException?) {
        coroutineScope.launch {
            // 起播超时定时器必须在任何守卫之前取消。播放器在后台（pauseForLifecycle 把
            // playbackAllowed 置 false）期间补发的缓冲/错误事件会被下面的守卫整条跳过，
            // 定时器因此留着；回到前台它才到点，于是误报一次 ERROR_LOAD_TIMEOUT，
            // 上层据此换线/重载——「从设置页回来播放失败」就是这么来的。
            // 放在这里还顺带让「监听器抛异常」不再漏掉取消。
            if (error != PlaybackException.LOAD_TIMEOUT) {
                loadTimeoutJob?.cancel()
                loadTimeoutJob = null
            }
            if (!playbackAllowed()) return@launch
            if (error != null) {
                // 已经进入同线路重试或停滞重载流程时，忽略旧播放器随后补发的错误，
                // 避免同一故障并发启动多条重试链。
                if (isPlaybackRetrying()) return@launch
                if (shouldRetrySameLine(error)) {
                    retryInProgress = true
                    cancelInterruptWatchdog()
                    retrySameLineJob = launch { retrySameLine(error) }
                    return@launch
                }
                playbackActive = false
                playbackBuffering = false
                retryInProgress = false
                cancelInterruptWatchdog()
            }
            // error 为 null（如进入缓冲态）时不重置计数，避免重试循环被清零
            if (error != null) retrySameLineAttempt = 0
            onErrorListeners.forEach { it(error) }
        }
    }

    /**
     * 同线路断线重试：播放出错时不立即上报，先延迟重新 prepare 当前线路。
     * 重试次数/间隔复用 networkRetryCount/networkRetryInterval 配置；重试耗尽后正常上报错误，
     * 上层据此切换到下一线路。换台（prepare）、停止、播放结束、WebView 回退都会取消挂起的重试。
     */
    private var retrySameLineJob: Job? = null
    private var retrySameLineAttempt = 0

    /** 本实例是否成功就绪过；冷启动加载超时的同线路重试仅在从未就绪时放行一次。 */
    private var hasEverTriggeredReady = false

    /**
     * IJK/VLC 冷启动首次起播偶发无任何播放器事件直到加载超时（此前只能手动换台恢复），
     * 允许这些内核在冷启动超时时做一次同线路重试自愈；其他内核维持旧行为。
     */
    protected open val supportsColdStartLoadTimeoutRetry: Boolean = false

    /**
     * 重置同线路断线重试计数。仅由新的播放目标建立时调用（换台/换线/换回看，
     * 见 VideoPlayerState.prepare）；同线路重试自身的重新 [prepare] 不得重置，
     * 否则计数永远到不了上限、上层永远收不到错误。
     */
    fun resetSameLineRetryCount() {
        retrySameLineAttempt = 0
    }

    private fun isPlaybackRetrying(): Boolean =
        retryInProgress || retrySameLineJob?.isActive == true

    private fun shouldRetrySameLine(error: PlaybackException?): Boolean {
        if (error == null) return false
        // 换容器不重试（Media3 内部已逐容器尝试）；组件未就绪重试无意义；
        // 加载超时原则上由中断看门狗（onInterrupt → 同线路重载）处理，避免坏线路起播时额外等待，
        // 冷启动卡死例外（见下方 LOAD_TIMEOUT 分支）
        if (error == PlaybackException.UNSUPPORTED_TYPE) return false
        if (error == PlaybackException.COMPONENT_NOT_READY) return false
        if (error == PlaybackException.LOAD_TIMEOUT) {
            // 例外：冷启动首次起播卡死（无任何事件直到超时）与手动换台等效的自愈是
            // 重新 prepare 一次。仅对从未就绪过的 IJK/VLC 实例放行一次；
            // 其后维持“超时直接换线”的原行为，坏线路扫描不额外等待。
            return supportsColdStartLoadTimeoutRetry && !hasEverTriggeredReady &&
                retrySameLineAttempt < 1 &&
                retrySameLineAttempt < Configs.networkRetryCount
        }
        // 解码器初始化失败（Media3 ERROR_CODE_DECODER_INIT_FAILED）：上报前播放器已经历过
        // 自动软解回退（见 Media3VideoPlayer），仍失败说明是解码能力不匹配的确定性错误
        // （如 TS 实际音频为设备不支持的编码），同一线路重试不可能成功，直接上报换线
        if (error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED) return false
        return retrySameLineAttempt < Configs.networkRetryCount
    }

    private suspend fun retrySameLine(error: PlaybackException) {
        val currentLine = line ?: run {
            retryInProgress = false
            retrySameLineAttempt = 0
            onErrorListeners.forEach { it(error) }
            return
        }
        retrySameLineAttempt++
        logger.i("同线路重试 ${retrySameLineAttempt}/${Configs.networkRetryCount}: ${error.errorCodeName} (${currentLine.name})")
        delay(Configs.networkRetryInterval)
        if (!playbackAllowed()) {
            retryInProgress = false
            return
        }
        // 置空避免 prepare 内的取消逻辑作用于当前协程；prepare 不再重置重试计数，预算跨本轮保留
        retrySameLineJob = null
        prepare(currentLine)
    }

    protected fun triggerReady() {
        hasEverTriggeredReady = true
        coroutineScope.launch {
            onReadyListeners.forEach { it() }
            loadTimeoutJob?.cancel()
        }
    }

    protected fun triggerBuffering(buffering: Boolean) {
        val wasBuffering = playbackBuffering
        playbackBuffering = buffering
        applyInterruptWatchdogAction(
            nextPlaybackInterruptWatchdogAction(
                isPlaying = playbackActive,
                positionChanged = wasBuffering && !buffering,
                isBuffering = buffering,
                isRetrying = isPlaybackRetrying(),
            ),
        )
        coroutineScope.launch {
            onBufferingListeners.forEach { it(buffering) }
        }
    }

    /**
     * 起播超时时长（毫秒）：[triggerPrepared] 之后既没就绪也没进缓冲就算起播失败。
     * 单独开一个可覆写的入口，单测不必初始化 SP 就能把时长压到几十毫秒。
     */
    protected open val loadTimeoutMs: Long
        get() = Configs.videoPlayerLoadTimeout

    protected fun triggerPrepared() {
        // Reset synchronously at the source lifecycle boundary.  If this stayed at the
        // end of the launched callback, an early native metadata invalidation could publish
        // the new source snapshot first and then be overwritten by stale async work.
        metadata = Metadata()
        // 换源后从零开始数帧：旧源的帧计数会让新一轮播放被误判成「画面已恢复」
        videoFramesRendered = 0
        videoFramesAtLastPositionTick = 0
        coroutineScope.launch {
            onPreparedListeners.forEach { it() }
            loadTimeoutJob?.cancel()
            loadTimeoutJob = launch {
                delay(loadTimeoutMs)
                triggerError(PlaybackException.LOAD_TIMEOUT)
            }
            cancelInterruptWatchdog()
        }
    }

    protected fun triggerSurfaceFrameRate(frameRate: Float) {
        coroutineScope.launch {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && frameRate >= 0) {
                setSurfaceFrameRate(frameRate)
            }
        }
    }
    protected fun applySurfaceFrameRate(surface: Surface?, frameRate: Float) {
        try{
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                logger.d("Requesting surface frame rate: frameRate=$frameRate, compatibility=FIXED_SOURCE, changeFrameRateStrategy=ALWAYS")
                surface?.setFrameRate(frameRate,
                        Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                        Surface.CHANGE_FRAME_RATE_ALWAYS)
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                logger.d("Requesting surface frame rate: frameRate=$frameRate, compatibility=FIXED_SOURCE")
                surface?.setFrameRate(
                    frameRate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
        }catch (e: Exception) {
            logger.e("Failed to set surface frame rate: ${e.message}", e)
        }
    }

    protected fun triggerIsPlayingChanged(isPlaying: Boolean) {
        val wasPlaying = playbackActive
        playbackActive = isPlaying
        applyInterruptWatchdogAction(
            nextPlaybackInterruptWatchdogAction(
                isPlaying = isPlaying,
                positionChanged = isPlaying && !wasPlaying,
                isBuffering = playbackBuffering,
                isRetrying = isPlaybackRetrying(),
            ),
        )
        coroutineScope.launch {
            onIsPlayingChanged.forEach { it(isPlaying) }
        }
    }

    private fun applyInterruptWatchdogAction(action: PlaybackInterruptWatchdogAction) {
        when (action) {
            PlaybackInterruptWatchdogAction.KEEP -> {
                if (!isPlaybackStallEligible() || playbackStallTimeoutMs() <= 0) {
                    cancelInterruptWatchdog()
                }
            }
            PlaybackInterruptWatchdogAction.CANCEL -> cancelInterruptWatchdog()
            PlaybackInterruptWatchdogAction.RESTART -> {
                val stallTimeoutMs = playbackStallTimeoutMs()
                if (stallTimeoutMs <= 0 || !isPlaybackStallEligible()) {
                    cancelInterruptWatchdog()
                    return
                }
                interruptGeneration += 1L
                interruptJob?.cancel()
                val generation = interruptGeneration
                val positionAtStart = currentPosition
                val videoFramesAtStart = videoFramesRendered
                interruptJob = coroutineScope.launch {
                    delay(stallTimeoutMs)
                    val positionStalled = currentPosition == positionAtStart
                    // 画面冻结但音频继续时位置仍在走，此时帧计数不变才是停滞证据；
                    // videoFramesAtStart == 0 表示内核不上报渲染帧，只看位置
                    val videoStalled =
                        videoFramesAtStart > 0 && videoFramesRendered == videoFramesAtStart
                    if (generation != interruptGeneration ||
                        !isPlaybackStallEligible() ||
                        (!positionStalled && !videoStalled)
                    ) return@launch

                    interruptJob = null
                    retryInProgress = true
                    logger.w(
                        "播放停滞 ${stallTimeoutMs}ms（位置未变=$positionStalled，画面未更新=$videoStalled），触发同线路重试"
                    )
                    onInterruptListeners.forEach { it() }
                }
            }
        }
    }

    private fun isPlaybackStallEligible(): Boolean =
        playbackActive && !playbackBuffering && !isPlaybackRetrying()

    /**
     * 停滞判定时长，取自用户「停滞重试」设置（毫秒）；0 表示关闭看门狗。
     * 时长不叠加缓冲设置：需要更宽容的时间就调大本项。
     */
    private fun playbackStallTimeoutMs(): Long = Configs.videoPlayerStallRetryTimeout

    private fun cancelInterruptWatchdog() {
        interruptGeneration += 1L
        interruptJob?.cancel()
        interruptJob = null
    }

    protected fun triggerDuration(duration: Long) {
        coroutineScope.launch {
            onDurationChanged.forEach { it(duration) }
        }
    }

    protected fun triggerMetadata(metadata: Metadata) {
        // 只放声音（融合频道声音一路）：自带字幕轨不显示，不当原生字幕用，实时字幕照跑
        if (!audioOnly && !subtitleTrackAvailable && metadata.subtitleTracks.isNotEmpty()) {
            subtitleTrackAvailable = true
            lastASRText = null
            ptsStore.clear()
            translationStore.clear()
            resetASRSentenceState()
            onSubtitleTrackAvailable()
            // 清掉已经排队的 ASR cue，但保留当前原生字幕 cue 及其翻译。
            triggerCues(lastCues)
        }
        coroutineScope.launch {
            onMetadataListeners.forEach { it(metadata) }
            val targetRefreshRate = metadata.video?.targetRefreshRate
            triggerSurfaceFrameRate(targetRefreshRate ?: -1f)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && targetRefreshRate != null && targetRefreshRate >= 0) {
                displayModeRequester?.requestRefreshRate(targetRefreshRate)
            }
        }
    }

    protected fun triggerRealtimeBitrate(bps: Int) {
        lastRealtimeBitrateBps = bps
        coroutineScope.launch {
            onRealtimeBitrateListeners.forEach { it(bps) }
        }
    }

    protected fun triggerRealtimeFrameRate(fps: Float) {
        coroutineScope.launch {
            onRealtimeFrameRateListeners.forEach { it(fps) }
        }
    }

    protected fun triggerCurrentPosition(position: Long, asrPosition: Long = position) {
        coroutineScope.launch {
            val positionChanged = currentPosition != position
            currentPosition = position
            currentAsrPosition = asrPosition
            // 有画面的源必须同时看出帧：位置在走却不出帧（解码器停摆、帧被当迟到帧丢弃）时，
            // 只靠位置变化重置看门狗会让停滞永远无法触发重试
            val videoFramesNow = videoFramesRendered
            val videoProgress = videoFramesNow == 0L || videoFramesNow != videoFramesAtLastPositionTick
            videoFramesAtLastPositionTick = videoFramesNow
            applyInterruptWatchdogAction(
                nextPlaybackInterruptWatchdogAction(
                    isPlaying = playbackActive,
                    positionChanged = positionChanged,
                    isBuffering = playbackBuffering,
                    isRetrying = isPlaybackRetrying(),
                    videoProgress = videoProgress,
                ),
            )
            onCurrentPositionChanged.forEach { it(position) }
            reportAsrAheadLead()
            // 领先字幕：随播放位置刷新一次 cue，让 ptsStore 中已就绪的文本按时显示
            if (asrUseGatedDisplay && !subtitleTrackAvailable) {
                triggerCues(lastCues)
            }
        }
    }

    /** 领先字幕的实际领先量（毫秒）；内核在领先识别运行时覆写，未运行时为 null */
    protected open fun currentAsrAheadLeadMs(): Long? = null

    /** 随播放位置刷新，每秒最多上报一次；持续为 null 时不重复上报 */
    private fun reportAsrAheadLead() {
        val nowMs = System.nanoTime() / 1_000_000L
        if (lastAsrAheadLeadReportAtMs != Long.MIN_VALUE &&
            nowMs - lastAsrAheadLeadReportAtMs < ASR_AHEAD_LEAD_REPORT_INTERVAL_MS
        ) return
        lastAsrAheadLeadReportAtMs = nowMs
        val leadMs = currentAsrAheadLeadMs()
        if (leadMs == null && lastAsrAheadLeadMs == null) return
        lastAsrAheadLeadMs = leadMs
        onAsrAheadLeadListeners.forEach { it(leadMs) }
    }

    protected fun triggerPlaybackEnded() {
        playbackActive = false
        playbackBuffering = false
        retryInProgress = false
        retrySameLineJob?.cancel()
        retrySameLineAttempt = 0
        loadTimeoutJob?.cancel()
        cancelInterruptWatchdog()
        coroutineScope.launch {
            onPlaybackEndedListeners.forEach { it() }
        }
    }

    protected fun triggerFallbackToWebView(url: String) {
        playbackActive = false
        playbackBuffering = false
        retryInProgress = false
        retrySameLineJob?.cancel()
        retrySameLineAttempt = 0
        loadTimeoutJob?.cancel()
        cancelInterruptWatchdog()
        coroutineScope.launch {
            onFallbackToWebViewListeners.forEach { it(url) }
        }
    }

    /**
     * 使用无头 WebView 加载页面，通过拦截网络请求和页面源码提取视频链接。
     * 适用于需要 JavaScript 渲染才能显示视频 URL 的动态网页。
     */
    private suspend fun extractVideoUrlWithWebView(
        url: String,
        headers: Map<String, String>,
        videoRegex: Regex
    ): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val context = Globals.context
            val mainHandler = Handler(Looper.getMainLooper())
            var webView: WebView? = null
            var foundVideoUrl: String? = null
            var isContinuationResumed = false
            val timeoutMs = Configs.webViewLoadTimeout

            fun resumeOnce(result: String?) {
                if (isContinuationResumed) return
                isContinuationResumed = true
                webView?.let { wv ->
                    wv.stopLoading()
                    wv.destroy()
                }
                webView = null
                continuation.resume(result) {}
            }

            try {
                webView = WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.userAgentString = headers["User-Agent"]
                        ?: settings.userAgentString

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val requestUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                            val match = videoRegex.find(requestUrl)
                            if (match != null) {
                                val videoUrl = match.value
                                logger.i("WebViewVideo: 从网络请求中拦截到视频链接: $videoUrl")
                                foundVideoUrl = videoUrl
                                mainHandler.post { resumeOnce(videoUrl) }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            logger.i("WebViewVideo: WebView开始加载页面: $url")
                        }

                        override fun onPageFinished(view: WebView, pageUrl: String) {
                            logger.i("WebViewVideo: WebView页面加载完成: $pageUrl")
                            // 页面加载完成后，通过JS检查页面中的视频元素和源码
                            view.evaluateJavascript("""
                                (function() {
                                    var urls = [];
                                    // 检查 video/audio 元素的 src
                                    var videos = document.querySelectorAll('video, audio, source');
                                    for (var i = 0; i < videos.length; i++) {
                                        var src = videos[i].src || videos[i].getAttribute('src');
                                        if (src) urls.push(src);
                                    }
                                    // 检查页面上所有包含视频扩展名的链接
                                    var allElements = document.querySelectorAll('[src], [href], [data-src], [data-url]');
                                    for (var i = 0; i < allElements.length; i++) {
                                        var el = allElements[i];
                                        ['src', 'href', 'data-src', 'data-url'].forEach(function(attr) {
                                            var val = el.getAttribute(attr);
                                            if (val) urls.push(val);
                                        });
                                    }
                                    // 检查页面innerHTML中的视频链接
                                    var bodyHtml = document.body ? document.body.innerHTML : '';
                                    return JSON.stringify({elements: urls, html: bodyHtml});
                                })();
                            """.trimIndent()) { result ->
                                if (isContinuationResumed) return@evaluateJavascript
                                try {
                                    val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                                    val jsonObj = json.parseToJsonElement(result ?: "{}").jsonObject
                                    val elementUrls = jsonObj["elements"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                                    val bodyHtml = jsonObj["html"]?.jsonPrimitive?.contentOrNull ?: ""
                                    
                                    // 先检查元素中的URL
                                    for (elemUrl in elementUrls) {
                                        val match = videoRegex.find(elemUrl)
                                        if (match != null) {
                                            logger.i("WebViewVideo: 从页面元素中提取到视频链接: ${match.value}")
                                            resumeOnce(match.value)
                                            return@evaluateJavascript
                                        }
                                    }
                                    // 再检查innerHTML
                                    val htmlMatch = videoRegex.find(bodyHtml)
                                    if (htmlMatch != null) {
                                        logger.i("WebViewVideo: 从页面HTML中提取到视频链接: ${htmlMatch.value}")
                                        resumeOnce(htmlMatch.value)
                                        return@evaluateJavascript
                                    }
                                    // 没有找到视频链接，继续等待后续的网络请求
                                    logger.i("WebViewVideo: 页面加载完成但未在页面内容中找到视频链接，等待后续网络请求...")
                                } catch (e: Exception) {
                                    logger.i("WebViewVideo: 解析页面内容失败: ${e.message}")
                                }
                            }
                        }
                    }

                    // 设置请求头
                    val extraHeaders = mutableMapOf<String, String>()
                    headers.forEach { (key, value) ->
                        when (key.lowercase()) {
                            "referer" -> extraHeaders["Referer"] = value
                            "cookie" -> {}
                            "user-agent" -> {}
                            else -> extraHeaders[key] = value
                        }
                    }
                    loadUrl(url, extraHeaders)
                }

                // 设置超时
                mainHandler.postDelayed({
                    if (!isContinuationResumed) {
                        logger.i("WebViewVideo: WebView加载超时(${timeoutMs}ms)，尝试最后一次提取")
                        // 超时时再做一次JS检查
                        webView?.evaluateJavascript("""
                            (function() {
                                var urls = [];
                                var videos = document.querySelectorAll('video, audio, source');
                                for (var i = 0; i < videos.length; i++) {
                                    var src = videos[i].src || videos[i].getAttribute('src');
                                    if (src) urls.push(src);
                                }
                                var allElements = document.querySelectorAll('[src], [href], [data-src], [data-url]');
                                for (var i = 0; i < allElements.length; i++) {
                                    var el = allElements[i];
                                    ['src', 'href', 'data-src', 'data-url'].forEach(function(attr) {
                                        var val = el.getAttribute(attr);
                                        if (val) urls.push(val);
                                    });
                                }
                                var bodyHtml = document.body ? document.body.innerHTML : '';
                                return JSON.stringify({elements: urls, html: bodyHtml});
                            })();
                        """.trimIndent()) { result ->
                            if (isContinuationResumed) return@evaluateJavascript
                            try {
                                val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                                val jsonObj = json.parseToJsonElement(result ?: "{}").jsonObject
                                val elementUrls = jsonObj["elements"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                                val bodyHtml = jsonObj["html"]?.jsonPrimitive?.contentOrNull ?: ""
                                for (elemUrl in elementUrls) {
                                    val match = videoRegex.find(elemUrl)
                                    if (match != null) {
                                        resumeOnce(match.value)
                                        return@evaluateJavascript
                                    }
                                }
                                val htmlMatch = videoRegex.find(bodyHtml)
                                if (htmlMatch != null) {
                                    resumeOnce(htmlMatch.value)
                                    return@evaluateJavascript
                                }
                            } catch (_: Exception) {}
                            resumeOnce(null)
                        }
                        // 如果JS评估也失败了，确保最终会resume
                        mainHandler.postDelayed({
                            resumeOnce(null)
                        }, 3000)
                    }
                }, timeoutMs)

            } catch (e: Exception) {
                logger.e("WebViewVideo: 创建WebView失败: ${e.message}", e)
                resumeOnce(null)
            }

            continuation.invokeOnCancellation {
                mainHandler.post {
                    isContinuationResumed = true
                    mainHandler.removeCallbacksAndMessages(null)
                    webView?.let { wv ->
                        wv.stopLoading()
                        wv.destroy()
                    }
                    webView = null
                }
            }
        }
    }

    fun onResolution(listener: (width: Int, height: Int) -> Unit) {
        onResolutionListeners.add(listener)
    }

    fun onError(listener: (error: PlaybackException?) -> Unit) {
        onErrorListeners.add(listener)
    }

    fun onReady(listener: () -> Unit) {
        onReadyListeners.add(listener)
    }

    fun onBuffering(listener: (buffering: Boolean) -> Unit) {
        onBufferingListeners.add(listener)
    }

    fun onPrepared(listener: () -> Unit) {
        onPreparedListeners.add(listener)
    }

    /**
     * 开始从新的位置加载：换源、同线路重试、重连追直播边缘都走 [prepare]，在这里同步回调。
     * 和 [onPrepared] 不同：VLC 每次从暂停恢复都会报 prepared，这个只在真的重新加载时报（融合频道两路对时用）。
     */
    fun onLoadStarted(listener: () -> Unit) {
        onLoadStartedListeners.add(listener)
    }

    fun onIsPlayingChanged(listener: (isPlaying: Boolean) -> Unit) {
        onIsPlayingChanged.add(listener)
    }

    fun onDurationChanged(listener: (duration: Long) -> Unit) {
        onDurationChanged.add(listener)
    }

    fun onCurrentPositionChanged(listener: (position: Long) -> Unit) {
        onCurrentPositionChanged.add(listener)
    }

    fun onMetadata(listener: (metadata: Metadata) -> Unit) {
        onMetadataListeners.add(listener)
    }

    fun onRealtimeBitrate(listener: (bps: Int) -> Unit) {
        onRealtimeBitrateListeners.add(listener)
    }

    fun onRealtimeFrameRate(listener: (fps: Float) -> Unit) {
        onRealtimeFrameRateListeners.add(listener)
    }

    fun onInterrupt(listener: () -> Unit) {
        onInterruptListeners.add(listener)
    }

    fun onPlaybackEnded(listener: () -> Unit) {
        onPlaybackEndedListeners.add(listener)
    }

    fun onFallbackToWebView(listener: (url: String) -> Unit) {
        onFallbackToWebViewListeners.add(listener)
    }

    fun onAsrAheadLead(listener: (leadMs: Long?) -> Unit) {
        onAsrAheadLeadListeners.add(listener)
    }

    /**
     * @param errorCodeName 符号化错误名，如 MEDIA3_ERROR_IO_BAD_HTTP_STATUS
     * @param errorCode 与 errorCodeName 对应的错误码
     * @param detail 播放器给出的原始报错文本，可能为空
     */
    data class PlaybackException(
        val errorCodeName: String,
        val errorCode: Int,
        val detail: String? = null,
    ) : Exception(errorCodeName) {
        companion object {
            val UNSUPPORTED_TYPE = PlaybackException("ERROR_UNSUPPORTED_TYPE", 10002)
            val LOAD_TIMEOUT = PlaybackException("ERROR_LOAD_TIMEOUT", 10003)
            val COMPONENT_NOT_READY = PlaybackException("ERROR_COMPONENT_NOT_READY", 10004)
        }
    }

    /**
     * 仅取消动态m3u8刷新任务，不清除HttpServer中的JS数据
     * 用于prepare()中，避免竞态条件下新数据尚未设置就被清除
     */
    protected fun cancelDynamicM3u8Refresh() {
        dynamicM3u8Job?.cancel()
        dynamicM3u8Job = null
    }

    /**
     * 停止动态m3u8刷新任务
     */
    protected fun stopDynamicM3u8Refresh() {
        cancelDynamicM3u8Refresh()
    }

    private fun parseReturnedHeaders(headersElement: JsonElement?): Map<String, String> {
        val parsedHeaders = when (headersElement) {
            is JsonObject -> headersElement.entries.mapNotNull { (key, value) ->
                value.jsonPrimitive.contentOrNull?.let { key to it }
            }.toMap()

            is JsonPrimitive -> parseReturnedHeadersText(headersElement.contentOrNull)

            else -> emptyMap()
        }
        return parsedHeaders.filterBlankValues()
    }

    private fun parseReturnedHeadersText(headersText: String?): Map<String, String> {
        if (headersText.isNullOrBlank()) {
            return emptyMap()
        }

        val trimmedText = headersText.trim()
        if (trimmedText.startsWith("{") && trimmedText.endsWith("}")) {
            val jsonHeaders = runCatching {
                Globals.json.parseToJsonElement(trimmedText).jsonObject
            }.getOrNull()
            if (jsonHeaders != null) {
                return jsonHeaders.entries.mapNotNull { (key, value) ->
                    value.jsonPrimitive.contentOrNull?.let { key to it }
                }.toMap().filterBlankValues()
            }
        }

        return trimmedText.lineSequence()
            .mapNotNull { line ->
                val index = line.indexOf(":")
                if (index > 0) line.substring(0, index) to line.substring(index + 1) else null
            }
            .toMap()
            .filterBlankValues()
    }

    companion object {
        /** 领先字幕比句首 PTS 提前这么多显示：人眼读到字需要时间，略早于开口更跟得上对白。 */
        private const val GATED_PREROLL_US = 150_000L

        /** 播放器信息里「实际领先量」的刷新间隔 */
        private const val ASR_AHEAD_LEAD_REPORT_INTERVAL_MS = 1_000L

        /** 有结束 PTS 的字幕在语音段结束后额外保留一点时间，避免刚说完就闪掉。 */
        private const val GATED_DISPLAY_TAIL_US = 500_000L

        /** 缺少结束 PTS（如流式 partial）时的保守显示时长，避免字幕一直挂住。 */
        private const val GATED_FALLBACK_DURATION_US = 2_500_000L

        /** 云端 ASR 整句字幕的最长保留时长（到下一句替换为止）；覆盖 burst 型引擎
         *  把一整句文本一次性下发、endPts 不等于语音结束的情况。 */
        private const val GATED_HOLD_UNTIL_NEXT_US = 6_000_000L

        /** 词级卡拉OK高亮刷新间隔。10Hz：单句字幕重建 Spannable+Cue 开销可忽略，
         *  且人眼对字幕高亮跟随语音的延迟感知下限约 100ms。 */
        private const val KARAOKE_TICK_MS = 100L

        /** 内核原生字幕在画面底部，译文 cue 上移到 80% 高度避免与原文重叠。 */
        private const val NATIVE_SUBTITLE_TRANSLATION_LINE = 0.80f

        /** 卡拉OK未播放 token 的半透明灰(已播放继承 SubtitleView 前景色)。 */
        private const val KARAOKE_UNPLAYED_COLOR = 0x66FFFFFF
    }

    /** 元数据 */
    data class Metadata(
        val video: Video? = null,
        val audio: Audio? = null,
        val subtitle: Subtitle? = null,
        val videoTracks: List<Video> = emptyList(),
        val audioTracks: List<Audio> = emptyList(),
        val subtitleTracks: List<Subtitle> = emptyList(),
    ) {
        data class Video(
            val index: Int? = null,
            val isSelected: Boolean? = null,
            val width: Int? = null,
            val height: Int? = null,
            val color: String? = null,
            val frameRate: Float? = null,
            val fieldsPerSecond: Float? = null,
            val scanType: ScanType = ScanType.UNKNOWN,
            val bitrate: Int? = null,
            val mimeType: String? = null,
            val decoder: String? = null,
            val language: String? = null
        ) {
            override fun equals(other: Any?): Boolean {
                if (other !is Video) return false

                return width == other.width &&
                        height == other.height &&
                        color == other.color &&
                        frameRate == other.frameRate &&
                        fieldsPerSecond == other.fieldsPerSecond &&
                        scanType == other.scanType &&
                        bitrate == other.bitrate &&
                        mimeType == other.mimeType &&
                        language == other.language
            }

            override fun hashCode(): Int {
                var result = width ?: 0
                result = 31 * result + (height ?: 0)
                result = 31 * result + (color?.hashCode() ?: 0)
                result = 31 * result + (frameRate?.hashCode() ?: 0)
                result = 31 * result + (fieldsPerSecond?.hashCode() ?: 0)
                result = 31 * result + scanType.hashCode()
                result = 31 * result + (bitrate ?: 0)
                result = 31 * result + (mimeType?.hashCode() ?: 0)
                return result
            }

            val targetRefreshRate: Float?
                get() {
                    if (!Configs.videoPlayerFitFrameRate) return null
                    val refreshRate = listOf(fieldsPerSecond, frameRate)
                        .firstOrNull { it != null && it > 0 }
                        ?: Configs.videoPlayerFrameRateFallback.refreshRate.takeIf { it >= 0 }
                        ?: return null

                    // Some streams expose only half-rate timing for interlaced content.
                    // Prefer common display refresh rates to give Surface.setFrameRate a better HDMI/display-mode hint.
                    return when {
                        refreshRate.isCloseTo(25f) -> 50f
                        refreshRate.isCloseTo(29.97f) -> 59.94f
                        refreshRate.isCloseTo(30f) -> 60f
                        else -> refreshRate
                    }
                }

            val shortLabel: String
                get() = listOfNotNull(
                    "${width.toString()}x${height.toString()}",
                    codecLabel,
                    frameRate?.takeIf { it > 0 }?.let { "${it.roundToInt()}FPS" },
                    fieldsPerSecond?.takeIf { it > 0 && it != frameRate }?.let { "${it.roundToInt()}fields/s" },
                    scanType.takeIf { it != ScanType.UNKNOWN }?.label,
                    bitrate?.takeIf { nnBitrate -> nnBitrate > 0 }?.humanizeBitrate(),
                    language?.humanizeLanguage(),
                )
                    .joinToString(", ")

            /** 视轨编码短名（HEVC/H264/AV1 等），统一大写，用于列表项显示。 */
            private val codecLabel: String?
                get() = mimeType?.substringAfter('/')?.takeIf { it.isNotBlank() }?.uppercase()

            /** 杜比视界：Media3/VLC 使用编码描述，IJK 将精确片源标记附在 color 中。 */
            val isDolbyVision: Boolean
                get() = color?.hasExactLabel("Dolby Vision") == true ||
                        listOfNotNull(mimeType, decoder).any { it.isDolbyVisionCodec() }

            /** IJK 将精确标记附在与 Media3 共用的 color 中。 */
            val isHdr10Plus: Boolean
                get() = color?.hasExactLabel("HDR10+") == true

            /** HDR10（PQ 曲线）；IJK 的 generic PQ 会用同一 color 字段显式排除。 */
            val isHdr10: Boolean
                get() = !isDolbyVision && !isHdr10Plus &&
                        color?.hasExactLabel("HDR (PQ-only)") != true &&
                        (color?.hasExactLabel("HDR10") == true ||
                            color?.contains("PQ", ignoreCase = true) == true)

            /** HLG 广播 HDR。 */
            val isHlg: Boolean
                get() = !isDolbyVision && color?.contains("HLG", ignoreCase = true) == true

            /** 播放器明确标注的通用 HDR+ 格式。 */
            val isHdrPlus: Boolean
                get() = !isDolbyVision && !isHdr10Plus &&
                        listOfNotNull(color, mimeType, decoder).any { it.containsHdrPlusLabel() }

            /** 播放器明确标注的通用 HDR 格式。 */
            val isHdr: Boolean
                get() = !isDolbyVision && !isHdr10Plus && !isHdr10 && !isHlg && !isHdrPlus &&
                        listOfNotNull(color, mimeType, decoder).any { it.containsHdrLabel() }

            val scanRateLabel: String?
                get() = when (scanType) {
                    ScanType.PROGRESSIVE -> frameRate
                        ?.takeIf { it > 0 }
                        ?.let { "${it.formatScanRate()}p" }
                    ScanType.INTERLACED -> fieldsPerSecond
                        ?.let { "${it.formatScanRate()}i" }
                    ScanType.UNKNOWN -> frameRate
                        ?.takeIf { it > 0 }
                        ?.let { "${it.formatScanRate()}FPS" }
                }

            enum class ScanType(val label: String) {
                PROGRESSIVE("progressive"),
                INTERLACED("interlaced"),
                UNKNOWN("unknown"),
            }
        }

        data class Audio(
            val index: Int? = null,
            val isSelected: Boolean? = null,
            val channels: Int? = null,
            val channelsLabel: String? = null,
            val sampleRate: Int? = null,
            val bitrate: Int? = null,
            val mimeType: String? = null,
            val language: String? = null,
            val decoder: String? = null,
            val codecProfile: String? = null,
        ) {
            override fun equals(other: Any?): Boolean {
                if (other !is Audio) return false

                return channels == other.channels && sampleRate == other.sampleRate &&
                        bitrate == other.bitrate && mimeType == other.mimeType &&
                        language == other.language && codecProfile == other.codecProfile
            }

            override fun hashCode(): Int {
                var result = channels ?: 0
                result = 31 * result + (sampleRate ?: 0)
                result = 31 * result + (bitrate ?: 0)
                result = 31 * result + (mimeType?.hashCode() ?: 0)
                result = 31 * result + (language?.hashCode() ?: 0)
                result = 31 * result + (codecProfile?.hashCode() ?: 0)
                return result
            }

            /** E-AC-3 JOC 或解码器明确给出的 Atmos profile。 */
            val isDolbyAtmos: Boolean
                get() = mimeType?.isDolbyAtmosMimeType() == true ||
                        codecProfile?.contains("atmos", ignoreCase = true) == true

            /** 杜比数字（AC-3/E-AC-3/AC-4）。IJK 用 codec name，media3 用 audio/ac3 等 mimeType。 */
            val isDolbyDigital: Boolean
                get() = !isDolbyAtmos && (
                        mimeType?.equals("audio/ac3", ignoreCase = true) == true ||
                                mimeType?.equals("ac3", ignoreCase = true) == true ||
                                mimeType?.equals("audio/eac3", ignoreCase = true) == true ||
                                mimeType?.equals("eac3", ignoreCase = true) == true ||
                                mimeType?.equals("audio/ac4", ignoreCase = true) == true ||
                                mimeType?.equals("ac4", ignoreCase = true) == true ||
                                decoder?.contains("ac3", ignoreCase = true) == true ||
                                decoder?.contains("eac3", ignoreCase = true) == true ||
                                decoder?.contains("ac4", ignoreCase = true) == true
                        )

            val shortLabel: String
                get() = listOfNotNull(
                    codecLabel,
                    channelsLabel ?: channels?.humanizeAudioChannels(),
                    bitrate?.takeIf { nnBitrate -> nnBitrate > 0 }?.humanizeBitrate(),
                    language?.humanizeLanguage(),
                )
                    .joinToString(", ")

            /** 音轨编码短名（AC3/EAC3/AAC/TRUEHD 等），统一大写，用于列表项显示。 */
            private val codecLabel: String?
                get() = mimeType?.substringAfter('/')?.takeIf { it.isNotBlank() }?.uppercase()
        }

        data class Subtitle(
            val index: Int? = null,
            val isSelected: Boolean? = null,
            val bitrate: Int? = null,
            val mimeType: String? = null,
            val language: String? = null,
            /** 内核自带的轨道名（mpv 的 track-list/N/title、MKV 的轨道名等）。 */
            val title: String? = null,
        ) {
            override fun equals(other: Any?): Boolean {
                if (other !is Subtitle) return false

                return bitrate == other.bitrate && mimeType == other.mimeType &&
                    language == other.language && title == other.title
            }

            override fun hashCode(): Int {
                var result = (bitrate ?: 0)
                result = 31 * result + (mimeType?.hashCode() ?: 0)
                result = 31 * result + (language?.hashCode() ?: 0)
                result = 31 * result + (title?.hashCode() ?: 0)
                return result
            }

            /**
             * 列表项文字。HLS 字幕轨、部分 TS/MKV 轨既没有 language 也没有 title，
             * 只剩一个 mimeType——三者全空时也不能给空行，退回「字幕」。
             */
            val shortLabel: String
                get() = listOfNotNull(
                    title?.takeIf { it.isNotBlank() },
                    language?.humanizeLanguage(),
                    mimeType?.substringAfter('/')?.takeIf { it.isNotBlank() }?.uppercase(),
                )
                    .joinToString(", ")
                    .ifBlank { "字幕" }
        }
    }
}

private val DETAIL_URL_QUERY = Regex("""([a-zA-Z][a-zA-Z0-9+.\-]*://[^\s'"]*)\?[^\s'"]*""")

/**
 * 播放器原始报错文本常带完整 URL，查询串里可能有 token 或会话 ID，展示前统一抹掉。
 * 与 [AheadLogSanitizer] 同一原则：查询串不进日志、不进 UI，只保留 scheme://host/path。
 */
internal fun sanitizePlaybackErrorDetail(detail: String?): String? {
    val trimmed = detail?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return DETAIL_URL_QUERY.replace(trimmed) { it.groupValues[1] }
}

/**
 * 停滞看门狗的下一步动作。
 *
 * [positionChanged] 与 [videoProgress] 分别代表「播放位置在走」和「画面在出帧」。
 * 两者必须同时成立才算有进展：画面冻结但音频继续播时位置仍在走，只认位置会漏判，
 * 看门狗也就永远不会触发同线路重试。
 */
internal fun nextPlaybackInterruptWatchdogAction(
    isPlaying: Boolean,
    positionChanged: Boolean,
    isBuffering: Boolean = false,
    isRetrying: Boolean = false,
    videoProgress: Boolean = true,
): PlaybackInterruptWatchdogAction = when {
    !isPlaying || isBuffering || isRetrying -> PlaybackInterruptWatchdogAction.CANCEL
    positionChanged && videoProgress -> PlaybackInterruptWatchdogAction.RESTART
    else -> PlaybackInterruptWatchdogAction.KEEP
}

/** 播放位置采样间隔必须小于卡顿判定阈值，避免正常播放在两次采样之间被误判。 */
internal const val PLAYBACK_POSITION_POLL_INTERVAL_MS = 50L

internal enum class PlaybackInterruptWatchdogAction {
    KEEP,
    RESTART,
    CANCEL,
}

private fun Float.isCloseTo(value: Float): Boolean = abs(this - value) < 0.05f

/**
 * media3 把带杜比视界描述符的流暴露为 video/dolby-vision；VLC 的 IMedia.Track.codec /
 * originalCodec 是描述串，其中 dvav/dva1（AVC 基层）与 dvhe/dvh1（HEVC 基层）表示杜比视界。
 */
private fun String.isDolbyVisionCodec(): Boolean {
    val codec = lowercase()
    return codec.contains("dolby-vision") ||
            codec.startsWith("dvav") || codec.startsWith("dva1") ||
            codec.startsWith("dvhe") || codec.startsWith("dvh1")
}

private fun String.containsHdrPlusLabel(): Boolean =
    Regex("(^|[^a-z0-9])hdr\\+([^a-z0-9]|$)", RegexOption.IGNORE_CASE).containsMatchIn(this)

private fun String.containsHdrLabel(): Boolean =
    Regex("(^|[^a-z0-9])hdr(?![a-z0-9+])", RegexOption.IGNORE_CASE).containsMatchIn(this)

private fun String.hasExactLabel(label: String): Boolean =
    split('/', ',').any { it.trim().equals(label, ignoreCase = true) }

/** E-AC-3 JOC 明确表示 Atmos；AC-4 本身不等于 Atmos。 */
private fun String.isDolbyAtmosMimeType(): Boolean =
    equals("audio/eac3-joc", ignoreCase = true)

private fun Float.formatScanRate(): String {
    return String.format(Locale.US, "%.2f", this).removeSuffix(".00")
}

/**
 * 提取的播放数据
 * @param url 播放URL（如果是m3u8文本，则为临时文件路径）
 * @param headers 请求头
 * @param m3u8Content m3u8文本内容（如果JS返回的是m3u8而非URL）
 * @param jsCode JavaScript代码（用于后续刷新m3u8片段）
 * @param jsData JavaScript数据参数
 * @param isDynamicM3u8 是否为动态m3u8（需要定期刷新）
 */
data class ExtractedPlayData(
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val m3u8Content: String? = null,
    val jsCode: String? = null,
    val jsData: String? = null,
    val isDynamicM3u8: Boolean = false,
)
