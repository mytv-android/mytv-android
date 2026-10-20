package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/**
 * 纯追加增量的原文/译文配对器，阿里云百炼 3.8 与 Soniox 共用。
 *
 * 两家的增量都是纯追加、且服务端另行给出句子边界：
 * 阿里云 3.8 的 delta 按接收顺序累加、不重发整段，整句最终稿由 .completed / response.done 给出；
 * Soniox 只转发 is_final 的 token（官方保证只发一次、不再变化），句子边界是 <end> token。
 * 句子边界以这些事件为准，而不是标点——英文句号（"Mr. Smith"）会把一句话切成两句，
 * 与按轮次成句的译文错位，表现为翻两句后只剩英文、同一句反复出现。
 *
 * 不适用于 Gemini：它的增量会重发"到目前为止的整段文本"，需要前缀匹配去重，
 * 见 [GeminiTranscriptPairer]。
 *
 * 纯逻辑类，不依赖 Android；片段到达在 OkHttp reader 线程，轮询在
 * [kotlinx.coroutines.Dispatchers.Default]，所有状态经内部锁保护。
 */
class AliyunTurnPairer {

    private val lock = Any()

    /** 当前轮次尚未完成的增量 */
    private val sourceBuffer = StringBuilder()
    private val targetBuffer = StringBuilder()

    /** 服务端已确认、但译文还没到齐的原文，按完成顺序暂存 */
    private val sourceAwaitingTarget = ArrayDeque<String>()

    private val sourceDone = ArrayDeque<String>()
    private val targetDone = ArrayDeque<String>()

    /** 原文增量（conversation.item.input_audio_transcription.delta 的 delta） */
    fun appendSource(chunk: String) = synchronized(lock) {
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
     */
    fun completeSource(transcript: String) = synchronized(lock) {
        sourceBuffer.clear()
        finishSource(transcript)
    }

    /**
     * 译文整句最终稿（阿里云 response.text.done 的 text /
     * response.audio_transcript.done 的 transcript）。
     *
     * 与最早一条暂存原文配对；没有暂存原文时不配出，避免把译文错配给下一句。
     */
    fun completeTarget(transcript: String) = synchronized(lock) {
        targetBuffer.clear()
        finishTarget(transcript)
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

    /** 当前尚未配对的原文（已确认但等译文的部分 + 本轮增量），用于 partial 显示 */
    fun partialSource(): String = synchronized(lock) {
        (sourceAwaitingTarget.joinToString("") + sourceBuffer).trim()
    }

    /** 当前尚未配对的译文，用于 partial 显示 */
    fun partialTarget(): String = synchronized(lock) {
        targetBuffer.toString().trim()
    }

    fun reset() = synchronized(lock) {
        sourceBuffer.clear()
        targetBuffer.clear()
        sourceAwaitingTarget.clear()
        sourceDone.clear()
        targetDone.clear()
    }

    /** 译文长期不到时，暂存的已完成原文不能无限堆积 */
    private fun enforceAwaitingBound() {
        while (sourceAwaitingTarget.size > MAX_UNPAIRED) sourceAwaitingTarget.removeFirst()
    }

    private companion object {
        /** 一侧允许积压的未配对整句上限 */
        const val MAX_UNPAIRED = 4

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
