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
    /** 单条字幕译文的字符上限；0 = 不按长度切（Soniox 逐句定稿，不需要） */
    private val unitCutChars: Int = 0,
) {

    private val lock = Any()

    /** 当前轮次尚未完成的增量 */
    private val sourceBuffer = StringBuilder()
    private val targetBuffer = StringBuilder()

    /** 服务端已确认、但译文还没到齐的原文，按完成顺序暂存 */
    private val sourceAwaitingTarget = ArrayDeque<String>()

    private val sourceDone = ArrayDeque<String>()
    private val targetDone = ArrayDeque<String>()

    /** 自上个单元边界以来的原文/译文增量，凑成一句再弹出 */
    private val unitSource = StringBuilder()
    private val unitTarget = StringBuilder()

    /** 本 turn 已按单元边界/长度上限弹过字幕（收尾时不再重放整段） */
    private var unitsSeen = false
    private var sourceTurnEnded = false
    private var targetTurnEnded = false

    /** 原文增量（conversation.item.input_audio_transcription.delta 的 delta） */
    fun appendSource(chunk: String) = synchronized(lock) {
        appendDelta(sourceBuffer, chunk)
    }

    /** 译文增量（response.text.delta / response.audio_transcript.delta 的 delta） */
    fun appendTarget(chunk: String) = synchronized(lock) {
        appendDelta(targetBuffer, chunk)
        // 单元事件要等服务端翻完一小段才来，单段可能远超上限；按增量到顶就地切成一条
        if (unitCutChars > 0 && unitTarget.length + targetBuffer.length >= unitCutChars) {
            unitsSeen = true
            moveToUnitBuffers()
            flushUnit()
        }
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
    fun finishTargetUnit() = synchronized(lock) {
        unitsSeen = true
        moveToUnitBuffers()
        if (unitTargetEndsSentence()) flushUnit()
    }

    private fun finishSource(transcript: String) {
        val text = transcript.trim()
        if (text.isEmpty()) return
        sourceAwaitingTarget.addLast(text)
        enforceAwaitingBound()
    }

    private fun finishTarget(transcript: String) {
        val text = transcript.trim()
        if (text.isEmpty()) return
        if (sourceAwaitingTarget.isEmpty()) return
        sourceDone.addLast(sourceAwaitingTarget.removeFirst())
        targetDone.addLast(text)
    }

    /** 原文与译文各已确认一整句时弹出一对；否则 null。 */
    fun pollPaired(): Pair<String, String>? = synchronized(lock) {
        if (sourceDone.isEmpty() || targetDone.isEmpty()) return null
        sourceDone.removeFirst() to targetDone.removeFirst()
    }

    /** 当前尚未配对的原文（已确认但等译文的部分 + 本单元增量），用于 partial 显示 */
    fun partialSource(): String = synchronized(lock) {
        (sourceAwaitingTarget.joinToString("") + unitSource + sourceBuffer).trim()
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

    /** 当前译文已经是一句（句末标点）或长到必须断行 */
    private fun unitTargetEndsSentence(): Boolean {
        val target = unitTarget.toString().trim()
        if (target.isEmpty()) return false
        if (target.last() in SENTENCE_END_CHARS) return true
        return unitCutChars > 0 && target.length >= unitCutChars
    }

    /**
     * 把累积的原文/译文作为一对弹出。任一侧为空时不弹（保留内容等下一单元补齐），
     * 避免出现只有译文或只有原文的错位字幕。
     *
     * 译文超过长度上限时只弹出上限内的前缀，余下部分留在缓冲里等后续增量，
     * 否则单条字幕会超长，一次弹两条又会被后一条瞬间覆盖。
     */
    private fun flushUnit() {
        val source = unitSource.toString().trim()
        val target = unitTarget.toString().trim()
        if (source.isEmpty() || target.isEmpty()) return
        if (unitCutChars > 0 && target.length > unitCutChars) {
            var cut = preferredCut(target)
            if (cut < target.length && Character.isLowSurrogate(target[cut])) cut--
            // 两侧语种字数不同，按比例切原文；原文滞后时可能切不出，等下一批增量
            val sourceCut = (source.length.toLong() * cut / target.length).toInt()
            val targetPart = target.substring(0, cut).trim()
            val sourcePart = source.substring(0, sourceCut).trim()
            if (targetPart.isEmpty() || sourcePart.isEmpty()) return
            unitTarget.clear()
            unitTarget.append(target.substring(cut))
            unitSource.clear()
            unitSource.append(source.substring(sourceCut))
            sourceDone.addLast(sourcePart)
            targetDone.addLast(targetPart)
            return
        }
        unitSource.clear()
        unitTarget.clear()
        sourceDone.addLast(source)
        targetDone.addLast(target)
    }

    /**
     * 超长译文的切点：优先落在逗号/顿号这类句中标点上（不早于上限的一半），
     * 找不到就硬切在上限处，避免把一条字幕拖到整行铺满。
     */
    private fun preferredCut(target: String): Int {
        val cap = unitCutChars
        val min = cap / 2
        for (i in minOf(target.length - 1, cap) downTo min) {
            if (i > 0 && target[i - 1] in CLAUSE_END_CHARS) return i
        }
        return cap
    }

    /** 一段说话结束：两侧都已收尾时，残余增量作为最后一句弹出（不再等标点） */
    private fun flushTurnTail() {
        if (!sourceTurnEnded || !targetTurnEnded) return
        moveToUnitBuffers()
        flushUnit()
        unitSource.clear()
        unitTarget.clear()
        unitsSeen = false
        sourceTurnEnded = false
        targetTurnEnded = false
    }

    /** 译文长期不到时，暂存的已完成原文不能无限堆积 */
    private fun enforceAwaitingBound() {
        while (sourceAwaitingTarget.size > MAX_UNPAIRED) sourceAwaitingTarget.removeFirst()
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
