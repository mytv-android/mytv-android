package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class SentenceResult(
    val sentence: String,
    val ptsUs: Long,
    val endPtsUs: Long = -1L,
    /** 流式增量结果置 false，最终化结果置 true；下游据此决定是否触发翻译 */
    val isFinal: Boolean = true,
    /** token 级绝对 PTS(仅离线 final + segmentMode 非空)。非空时渲染走词级卡拉OK。
     *  流式 partial / 定长分块路径为空，渲染退回整句纯色显示。 */
    val tokens: List<AsrToken> = emptyList(),
    /** 引擎自带译文时非空（Gemini live-translate），此时下游跳过外部翻译引擎 */
    val translation: String? = null,
)

class SentenceBuffer(
    private val maxLength: Int = DEFAULT_MAX_LENGTH,
    /** 上游一次 feed 即一段完整语音单元（VAD 段或流式 endpoint 句子）。
     *  true → 在 feed 内部按标点拆分并按字符占比分配 PTS。
     *  false → 走老的 chunk 缓冲逻辑（定长非 VAD 离线分块）。*/
    private val segmentMode: Boolean = false,
) {
    private val _sentenceFlow = MutableSharedFlow<SentenceResult>(extraBufferCapacity = 8)
    val sentenceFlow: SharedFlow<SentenceResult> = _sentenceFlow.asSharedFlow()

    private val buffer = StringBuilder()
    private var firstPtsUs: Long = -1L

    fun feed(
        text: String,
        ptsUs: Long,
        endPtsUs: Long = -1L,
        isFinal: Boolean = true,
        tokens: List<AsrToken> = emptyList(),
        translation: String? = null,
    ) {
        if (text.isBlank()) return

        if (!isFinal) {
            // 流式增量：保持同一 PTS，让 ptsStore 自然覆盖之前的局部文本
            _sentenceFlow.tryEmit(
                SentenceResult(text.trim(), ptsUs, endPtsUs, isFinal = false, translation = translation),
            )
            return
        }

        if (segmentMode) {
            // token 级 PTS 已精确：整句 emit 带全部 tokens，不再拆句、不再字符线性插值。
            // 多行换行交给 SubtitleView 自动排版。
            if (tokens.isNotEmpty()) {
                _sentenceFlow.tryEmit(
                    SentenceResult(text.trim(), ptsUs, endPtsUs, isFinal = true, tokens = tokens, translation = translation),
                )
                return
            }
            // 自带译文时不拆句：译文与整段原文一一对应，拆开会错位
            if (translation != null) {
                _sentenceFlow.tryEmit(
                    SentenceResult(text.trim(), ptsUs, endPtsUs, isFinal = true, translation = translation),
                )
                return
            }
            // tokens 空(流式 endpoint 整句 / 老 VAD 路径无时间戳)：按标点拆分；缺 endPts 时所有子句共享同一 PTS
            val pieces = splitSentences(text.trim())
            if (pieces.isEmpty()) return
            val durationUs = (endPtsUs - ptsUs).takeIf { it > 0 } ?: 0L
            val totalChars = pieces.sumOf { it.length }.coerceAtLeast(1)
            var consumedChars = 0
            for (piece in pieces) {
                val subStartPts = if (ptsUs < 0 || durationUs == 0L) {
                    ptsUs
                } else {
                    ptsUs + consumedChars.toLong() * durationUs / totalChars
                }
                consumedChars += piece.length
                val subEndPts = if (ptsUs < 0 || durationUs == 0L) {
                    endPtsUs
                } else {
                    ptsUs + consumedChars.toLong() * durationUs / totalChars
                }
                _sentenceFlow.tryEmit(SentenceResult(piece, subStartPts, subEndPts, isFinal = true))
            }
            return
        }

        // 非段模式（离线定长分块）：跨 chunk 累积直到遇到标点或超长
        if (buffer.isEmpty() && ptsUs >= 0) firstPtsUs = ptsUs
        buffer.append(text)

        val content = buffer.toString()
        val lastEnd = findLastSentenceEnd(content)

        if (lastEnd >= 0) {
            val complete = content.substring(0, lastEnd + 1).trim()
            val remaining = content.substring(lastEnd + 1).trim()
            emitAndReset(complete, endPtsUs)
            if (remaining.isNotBlank()) {
                buffer.append(remaining)
                firstPtsUs = ptsUs
            }
        } else if (buffer.length >= maxLength) {
            emitAndReset(content.trim(), endPtsUs)
        } else {
            emitAndReset(content.trim(), endPtsUs)
        }
    }

    fun clear() {
        buffer.clear()
        firstPtsUs = -1L
    }

    private fun emitAndReset(sentence: String, endPtsUs: Long = -1L) {
        val pts = firstPtsUs
        buffer.clear()
        firstPtsUs = -1L
        if (sentence.isNotBlank()) {
            _sentenceFlow.tryEmit(SentenceResult(sentence, pts, endPtsUs))
        }
    }

    private fun findLastSentenceEnd(text: String): Int {
        var last = -1
        for (i in text.indices) {
            if (text[i] in SENTENCE_END_CHARS) last = i
        }
        return last
    }

    private fun splitSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (ch in text) {
            current.append(ch)
            if (ch in SENTENCE_END_CHARS) {
                val s = current.toString().trim()
                if (s.isNotBlank()) result.add(s)
                current.clear()
            }
        }
        val tail = current.toString().trim()
        if (tail.isNotBlank()) result.add(tail)
        return result
    }

    companion object {
        const val DEFAULT_MAX_LENGTH = 100
        private val SENTENCE_END_CHARS = charArrayOf('。', '！', '？', '.', '!', '?', '…')
    }
}
