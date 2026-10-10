package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/**
 * Gemini Live Translate 原文/译文配对器。
 *
 * 识别文本（inputTranscription）与译文文本（outputTranscription）是两条独立的
 * 增量流，译文通常滞后于原文。这里把两条流各自按句切分，再按下标一一配对：
 * 两侧都攒够一整句时 [pollPaired] 弹出一对。
 *
 * 纯逻辑类，不依赖 Android；片段到达在 OkHttp reader 线程，轮询在
 * [kotlinx.coroutines.Dispatchers.Default]，所有状态经内部锁保护。
 */
class GeminiTranscriptPairer {

    private val lock = Any()
    private val sourceBuffer = StringBuilder()
    private val targetBuffer = StringBuilder()
    private val sourceDone = ArrayDeque<String>()
    private val targetDone = ArrayDeque<String>()

    /** 已切成整句的下标，缓冲本身不截断（截断会破坏整段重写的前缀匹配） */
    private var sourceConsumed = 0
    private var targetConsumed = 0

    fun appendSource(chunk: String) = synchronized(lock) {
        val trimmed = GeminiTranscriptBuffer.append(sourceBuffer, chunk, MAX_BUFFER_CHARS)
        sourceConsumed = (sourceConsumed - trimmed).coerceIn(0, sourceBuffer.length)
        sourceConsumed = drainSentences(sourceBuffer, sourceDone, sourceConsumed)
        enforcePairingBound()
    }

    fun appendTarget(chunk: String) = synchronized(lock) {
        val trimmed = GeminiTranscriptBuffer.append(targetBuffer, chunk, MAX_BUFFER_CHARS)
        targetConsumed = (targetConsumed - trimmed).coerceIn(0, targetBuffer.length)
        targetConsumed = drainSentences(targetBuffer, targetDone, targetConsumed)
        enforcePairingBound()
    }

    /** 原文与译文各已攒够一整句时弹出一对；否则 null。 */
    fun pollPaired(): Pair<String, String>? = synchronized(lock) {
        while (sourceDone.isNotEmpty() && targetDone.isNotEmpty()) {
            val src = sourceDone.removeFirst().trim()
            val tgt = targetDone.removeFirst().trim()
            // 修剪后为空的条目直接丢弃，不配对给下游
            if (src.isEmpty() || tgt.isEmpty()) continue
            return src to tgt
        }
        null
    }

    /** 当前尚未配对的原文（已成句但等译文的部分 + 未成句的尾巴），用于 partial 显示 */
    fun partialSource(): String = synchronized(lock) {
        buildPartial(sourceDone, sourceBuffer, sourceConsumed)
    }

    /** 当前尚未配对的译文，用于 partial 显示 */
    fun partialTarget(): String = synchronized(lock) {
        buildPartial(targetDone, targetBuffer, targetConsumed)
    }

    fun reset() = synchronized(lock) {
        sourceBuffer.clear()
        targetBuffer.clear()
        sourceDone.clear()
        targetDone.clear()
        sourceConsumed = 0
        targetConsumed = 0
    }

    /**
     * 从 [consumedFrom] 起把新出现的整句切出推入 [done]，返回新的已消费下标。
     *
     * 不从 [buffer] 删除已消费内容：服务端会重发"到目前为止的整段文本"，
     * [GeminiTranscriptBuffer.append] 靠前缀匹配识别这种重写，缓冲被截断就会误判成新片段。
     */
    private fun drainSentences(buffer: StringBuilder, done: ArrayDeque<String>, consumedFrom: Int): Int {
        var start = consumedFrom
        var consumed = consumedFrom
        for (i in consumedFrom until buffer.length) {
            if (buffer[i] in SENTENCE_END_CHARS) {
                done.addLast(buffer.substring(start, i + 1))
                start = i + 1
                consumed = i + 1
            }
        }
        return consumed
    }

    /** 已成句但尚未配对的部分，接上未成句的尾巴，保证 partial 显示连续不跳字 */
    private fun buildPartial(done: ArrayDeque<String>, buffer: StringBuilder, consumed: Int): String {
        val tail = if (consumed < buffer.length) buffer.substring(consumed) else ""
        return if (done.isEmpty()) tail.trim() else (done.joinToString("") + tail).trim()
    }

    /** 漂移护栏：一侧积压超过 [MAX_UNPAIRED] 而另一侧为空时丢弃最旧的一条，
     *  防止模型两侧吐句数量不一致导致队列无限增长。 */
    private fun enforcePairingBound() {
        if (sourceDone.size > MAX_UNPAIRED && targetDone.isEmpty()) sourceDone.removeFirst()
        if (targetDone.size > MAX_UNPAIRED && sourceDone.isEmpty()) targetDone.removeFirst()
    }

    private companion object {
        /** 单条流缓冲上限（字符数），超出后从头部裁剪 */
        const val MAX_BUFFER_CHARS = 4000

        /** 一侧允许积压的未配对整句上限 */
        const val MAX_UNPAIRED = 4

        /** 句末标点集合（与 SentenceBuffer 保持一致） */
        val SENTENCE_END_CHARS = charArrayOf('。', '！', '？', '.', '!', '?', '…')
    }
}
