package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/**
 * 纯追加增量的原文/译文配对器，阿里云百炼 3.8 与 Soniox 共用。
 *
 * 两家的增量都是纯追加、且服务端另行给出句子边界：
 * 阿里云 3.8 的 delta 按接收顺序累加、不重发整段；讲话过程中的边界是
 * response.inference_unit_finished（不带文本），整段说完后才有 .completed / response.done；
 * Soniox 只转发 is_final 的 token（官方保证只发一次、不再变化），句子边界是 <end> token。
 * 不加区分地按标点切句会把一句话切成两句（例如 "Mr. Smith" 中间的句号），
 * 与按轮次成句的译文错位，表现为翻两句后只剩英文、同一句反复出现。
 *
 * 不适用于 Gemini：它的增量会重发"到目前为止的整段文本"，需要前缀匹配去重，
 * 见 [GeminiTranscriptPairer]。
 *
 * 纯逻辑类，不依赖 Android；片段到达在 OkHttp reader 线程，轮询在
 * [kotlinx.coroutines.Dispatchers.Default]，所有状态经内部锁保护。
 */
class AliyunTurnPairer(
    /** 一直没有句末标点时的兜底字符上限；0 = 不按长度切（Soniox 逐句定稿，不需要） */
    private val hardCutChars: Int = 0,
) {

    /**
     * 一句话开始的时刻：首段原文到达的 nanoTime，引擎给出的音频起点（毫秒，未知为 -1），
     * 及这句之前最后一段原文到达的 nanoTime（未知为 -1）
     */
    data class UtteranceStart(
        val arrivalNanos: Long,
        val audioStartMs: Long = -1L,
        val previousArrivalNanos: Long = -1L,
    )

    data class PairedText(val source: String, val target: String, val start: UtteranceStart?)

    private val lock = Any()

    /** 当前轮次尚未完成的增量 */
    private val sourceBuffer = StringBuilder()
    private val targetBuffer = StringBuilder()

    /** 服务端已确认、但译文还没到齐的原文，按完成顺序暂存 */
    private val sourceAwaitingTarget = ArrayDeque<String>()

    private val sourceDone = ArrayDeque<String>()
    private val targetDone = ArrayDeque<String>()

    /** 与 [sourceAwaitingTarget] / [sourceDone] 逐条对应的句首时刻 */
    private val awaitingStarts = ArrayDeque<UtteranceStart?>()
    private val doneStarts = ArrayDeque<UtteranceStart?>()

    /** 尚未收句的原文（[sourceBuffer] + [unitSource]）中最早一段的开始时刻 */
    private var openStart: UtteranceStart? = null

    /** 最近一段非空原文增量的到达时刻；-1 = 还没有 */
    private var lastSourceArrivalNanos = -1L

    /** 自上个单元边界以来的原文/译文增量，凑成一句再弹出 */
    private val unitSource = StringBuilder()
    private val unitTarget = StringBuilder()

    /** 本 turn 已按单元边界/长度上限弹过字幕（收尾时不再重放整段） */
    private var unitsSeen = false
    private var sourceTurnEnded = false
    private var targetTurnEnded = false

    /**
     * 原文增量（conversation.item.input_audio_transcription.delta 的 delta）。
     *
     * @param arrivalNanos 增量到达时刻（System.nanoTime）
     * @param audioStartMs 引擎给出的该段在输入音频上的起点（毫秒），未知为 -1
     */
    fun appendSource(
        chunk: String,
        arrivalNanos: Long = System.nanoTime(),
        audioStartMs: Long = -1L,
    ) = synchronized(lock) {
        if (chunk.isNotBlank()) {
            if (openStart == null) {
                openStart = UtteranceStart(arrivalNanos, audioStartMs, lastSourceArrivalNanos)
            }
            lastSourceArrivalNanos = arrivalNanos
        }
        appendDelta(sourceBuffer, chunk)
    }

    /** 译文增量（response.text.delta / response.audio_transcript.delta 的 delta） */
    fun appendTarget(chunk: String) = synchronized(lock) {
        appendDelta(targetBuffer, chunk)
    }

    /**
     * 一段说话结束、后续不再有本段的增量（Soniox 端点检测定稿后的间隔）。
     *
     * 两侧各自以已追加的增量收句。不依赖服务端哨兵属于哪一路：
     * Soniox 的 <end> token 是否带 translation_status 文档没有说明。
     */
    fun completeTurn() = synchronized(lock) {
        val source = sourceBuffer.toString()
        sourceBuffer.clear()
        finishSource(source)
        val target = targetBuffer.toString()
        targetBuffer.clear()
        finishTarget(target)
    }

    /**
     * 原文整句最终稿（阿里云 .completed 的 transcript）。
     *
     * 丢弃本轮的增量缓冲：最终稿已经包含它们，再保留会在下一轮里重复出现。
     * 本 turn 已按单元边界弹过字幕时，transcript 是整段说话的重放，不能再配一次；
     * 只把两侧收尾后的残余增量补成最后一句。
     */
    fun completeSource(transcript: String) = synchronized(lock) {
        if (unitsSeen) {
            // 上一轮只收到原文收尾（译文丢失）时，残余不能带进新的一轮
            if (sourceTurnEnded) {
                unitSource.clear()
                unitTarget.clear()
                if (sourceBuffer.isBlank()) openStart = null
            }
            sourceTurnEnded = true
            flushTurnTail()
            return@synchronized
        }
        sourceBuffer.clear()
        finishSource(transcript)
    }

    /**
     * 译文整句最终稿（阿里云 response.text.done 的 text /
     * response.audio_transcript.done 的 transcript）。
     *
     * 与最早一条暂存原文配对；没有暂存原文时不配出，避免把译文错配给下一句。
     * 已按单元边界弹过字幕时，整段文本是重复内容，同上只补残余增量。
     */
    fun completeTarget(transcript: String) = synchronized(lock) {
        if (unitsSeen) {
            targetTurnEnded = true
            flushTurnTail()
            return@synchronized
        }
        targetBuffer.clear()
        finishTarget(transcript)
    }

    /**
     * 一个译文单元结束（3.8 的 response.inference_unit_finished，事件不带文本）。
     *
     * 3.8 的一个 response 覆盖整段连续说话：期间不发 response.done，只发单元事件。
     * 每个单元两侧的增量一一对应，但单元常在半句处切分，所以先各自累积，
     * 译文凑到句末标点（或长度上限）再弹出一对，让字幕按句替换而不是一路变长。
     */
    fun finishTargetUnit(nowNanos: Long = System.nanoTime()) = synchronized(lock) {
        unitsSeen = true
        moveToUnitBuffers()
        if (unitTargetEndsSentence()) flushUnit(nowNanos)
    }

    /** 未收句的原文整体收句（进入等译文队列），句首时刻随之移交 */
    private fun finishSource(transcript: String) {
        val start = openStart
        openStart = null
        val text = transcript.trim()
        if (text.isEmpty()) return
        sourceAwaitingTarget.addLast(text)
        awaitingStarts.addLast(start)
        enforceAwaitingBound()
    }

    private fun finishTarget(transcript: String) {
        val text = transcript.trim()
        if (text.isEmpty()) return
        if (sourceAwaitingTarget.isEmpty()) return
        sourceDone.addLast(sourceAwaitingTarget.removeFirst())
        doneStarts.addLast(awaitingStarts.removeFirstOrNull())
        targetDone.addLast(text)
    }

    /** 原文与译文各已确认一整句时弹出一对；否则 null。 */
    fun pollPaired(): Pair<String, String>? = pollPairedWithStart()?.let { it.source to it.target }

    /** 同 [pollPaired]，并带出这句原文的开始时刻（未知时 start 为 null） */
    fun pollPairedWithStart(): PairedText? = synchronized(lock) {
        if (sourceDone.isEmpty() || targetDone.isEmpty()) return null
        PairedText(sourceDone.removeFirst(), targetDone.removeFirst(), doneStarts.removeFirstOrNull())
    }

    /** 当前尚未配对的原文（已确认但等译文的部分 + 本单元增量），用于 partial 显示 */
    fun partialSource(): String = synchronized(lock) {
        (sourceAwaitingTarget.joinToString("") + unitSource + sourceBuffer).trim()
    }

    /** [partialSource] 的开始时刻：最早一条有记录的等译文原文的，没有则取未收句原文的 */
    fun partialStart(): UtteranceStart? = synchronized(lock) {
        awaitingStarts.firstOrNull { it != null } ?: openStart
    }

    /** 当前尚未配对的译文，用于 partial 显示 */
    fun partialTarget(): String = synchronized(lock) {
        (unitTarget.toString() + targetBuffer).trim()
    }

    fun reset() = synchronized(lock) {
        sourceBuffer.clear()
        targetBuffer.clear()
        unitSource.clear()
        unitTarget.clear()
        sourceAwaitingTarget.clear()
        sourceDone.clear()
        targetDone.clear()
        awaitingStarts.clear()
        doneStarts.clear()
        openStart = null
        lastSourceArrivalNanos = -1L
        unitsSeen = false
        sourceTurnEnded = false
        targetTurnEnded = false
    }

    /** 单元边界：把本轮缓冲里尚未归档的增量并进当前句 */
    private fun moveToUnitBuffers() {
        unitSource.append(sourceBuffer)
        sourceBuffer.clear()
        unitTarget.append(targetBuffer)
        targetBuffer.clear()
    }

    /** 当前译文已经是一句（句末标点），或长到必须断行（长时间没有标点的兜底） */
    private fun unitTargetEndsSentence(): Boolean {
        val target = unitTarget.toString().trim()
        if (target.isEmpty()) return false
        if (target.last() in SENTENCE_END_CHARS) return true
        return hardCutChars > 0 && target.length >= hardCutChars
    }

    /**
     * 把累积的原文/译文作为一对弹出。任一侧为空时不弹（保留内容等下一单元补齐），
     * 避免出现只有译文或只有原文的错位字幕。
     *
     * 完整的一整句不拆：句末标点后整句弹出。只有长时间没有句末标点、
     * 达到兜底长度时才在上限内切一段，余下部分留在缓冲里。
     */
    private fun flushUnit(nowNanos: Long) {
        val source = unitSource.toString().trim()
        val target = unitTarget.toString().trim()
        if (source.isEmpty() || target.isEmpty()) return
        val sentenceComplete = target.last() in SENTENCE_END_CHARS
        if (!sentenceComplete && hardCutChars > 0 && target.length > hardCutChars) {
            var cut = atWordBoundary(target, preferredCut(target))
            if (cut < target.length && Character.isLowSurrogate(target[cut])) cut--
            // 两侧语种字数不同，按比例切原文；原文滞后时可能切不出，等下一批增量
            val sourceCut = atWordBoundary(source, (source.length.toLong() * cut / target.length).toInt())
            val targetPart = target.substring(0, cut).trim()
            val sourcePart = source.substring(0, sourceCut).trim()
            if (targetPart.isEmpty() || sourcePart.isEmpty()) return
            unitTarget.clear()
            unitTarget.append(target.substring(cut))
            unitSource.clear()
            unitSource.append(source.substring(sourceCut))
            sourceDone.addLast(sourcePart)
            targetDone.addLast(targetPart)
            // 切下的前半句沿用句首时刻；余下部分按原文字数比例插值
            val start = openStart
            doneStarts.addLast(start)
            openStart = start?.let {
                val previous = it.previousArrivalNanos
                if (previous > 0 && lastSourceArrivalNanos > 0) {
                    // 整批下发：这句音频大致覆盖「上一段到达 → 最新一段到达」（两端减同一识别延迟），
                    // 余下部分的开口按比例落在其间，以此作为它的「上一段到达」
                    UtteranceStart(
                        arrivalNanos = lastSourceArrivalNanos,
                        previousArrivalNanos = previous +
                            (lastSourceArrivalNanos - previous) * sourceCut / source.length,
                    )
                } else {
                    UtteranceStart(it.arrivalNanos + (nowNanos - it.arrivalNanos) * sourceCut / source.length)
                }
            }
            return
        }
        unitSource.clear()
        unitTarget.clear()
        sourceDone.addLast(source)
        targetDone.addLast(target)
        doneStarts.addLast(openStart)
        openStart = null
    }

    /**
     * 无标点长句的兜底切点：优先落在逗号/顿号这类句中标点上（不早于上限的一半），
     * 找不到就硬切在上限处。正常整句不受这个上限影响。
     */
    private fun preferredCut(target: String): Int {
        val cap = hardCutChars
        val min = cap / 2
        for (i in minOf(target.length - 1, cap) downTo min) {
            if (i > 0 && target[i - 1] in CLAUSE_END_CHARS) return i
        }
        return cap
    }

    /**
     * 按空格分词的文字（英文等）不把一个词切成两半：切点挪到附近的空格后；
     * 不用空格分词的（中日文）或附近没有空格时原样返回。
     */
    private fun atWordBoundary(text: String, cut: Int): Int {
        if (cut <= 0 || cut >= text.length) return cut
        if (!isSpacedWordChar(text[cut - 1]) || !isSpacedWordChar(text[cut])) return cut
        val back = text.lastIndexOf(' ', cut - 1)
        if (back > 0 && cut - back <= WORD_SNAP_CHARS) return back + 1
        val forward = text.indexOf(' ', cut)
        if (forward > 0 && forward - cut <= WORD_SNAP_CHARS) return forward
        return cut
    }

    /** 一段说话结束：两侧都已收尾时，残余增量作为最后一句弹出（不再等标点） */
    private fun flushTurnTail() {
        if (!sourceTurnEnded || !targetTurnEnded) return
        moveToUnitBuffers()
        flushUnit(System.nanoTime())
        unitSource.clear()
        unitTarget.clear()
        // 未收句的原文已全部弹出或丢弃
        openStart = null
        unitsSeen = false
        sourceTurnEnded = false
        targetTurnEnded = false
    }

    /** 译文长期不到时，暂存的已完成原文不能无限堆积 */
    private fun enforceAwaitingBound() {
        while (sourceAwaitingTarget.size > MAX_UNPAIRED) {
            sourceAwaitingTarget.removeFirst()
            awaitingStarts.removeFirstOrNull()
        }
    }

    private companion object {
        /** 一侧允许积压的未配对整句上限 */
        const val MAX_UNPAIRED = 4

        /** 句末标点：与 SentenceBuffer 的切句口径一致 */
        val SENTENCE_END_CHARS = charArrayOf('。', '！', '？', '.', '!', '?', '…')

        /** 句中标点：超长译文优先在这些位置断开 */
        val CLAUSE_END_CHARS = charArrayOf('，', '、', '；', '：', ',', ';', ':')

        /** 单条流增量缓冲上限（字符数），超出后从头部裁剪 */
        const val MAX_BUFFER_CHARS = 4000

        /** 切点挪向空格的最大距离（字符数），太远就不挪 */
        const val WORD_SNAP_CHARS = 15

        /** 拉丁/西里尔等靠空格分词的文字里的字母数字；中日韩文字不算（码位 ≥ U+2E80） */
        fun isSpacedWordChar(c: Char): Boolean = c.code < 0x2E80 && c.isLetterOrDigit()

        fun appendDelta(buffer: StringBuilder, chunk: String) {
            if (chunk.isEmpty()) return
            buffer.append(chunk)
            if (buffer.length > MAX_BUFFER_CHARS) {
                var cut = buffer.length - MAX_BUFFER_CHARS
                if (cut < buffer.length && buffer[cut].isLowSurrogate()) cut++
                if (cut > 0) buffer.delete(0, cut)
            }
        }
    }
}
