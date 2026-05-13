package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class SentenceResult(val sentence: String, val ptsUs: Long)

class SentenceBuffer(
    private val scope: CoroutineScope,
    private val maxLength: Int = DEFAULT_MAX_LENGTH,
) {
    private val _sentenceFlow = MutableSharedFlow<SentenceResult>(extraBufferCapacity = 8)
    val sentenceFlow: SharedFlow<SentenceResult> = _sentenceFlow.asSharedFlow()

    private val buffer = StringBuilder()
    private var firstPtsUs: Long = -1L

    fun feed(text: String, ptsUs: Long) {
        if (text.isBlank()) return

        if (buffer.isEmpty() && ptsUs >= 0) firstPtsUs = ptsUs
        buffer.append(text)

        val content = buffer.toString()
        val lastEnd = findLastSentenceEnd(content)

        if (lastEnd >= 0) {
            // 有句末标点：拆分输出完整句子，剩余继续缓冲
            val complete = content.substring(0, lastEnd + 1).trim()
            val remaining = content.substring(lastEnd + 1).trim()
            emitAndReset(complete)
            if (remaining.isNotBlank()) {
                buffer.append(remaining)
                firstPtsUs = ptsUs
            }
        } else if (buffer.length >= maxLength) {
            // 超长无标点：强制输出
            emitAndReset(content.trim())
        } else {
            // 无标点且未超长：直接输出当前内容，不跨chunk累积
            emitAndReset(content.trim())
        }
    }

    fun clear() {
        buffer.clear()
        firstPtsUs = -1L
    }

    private fun emitAndReset(sentence: String) {
        val pts = firstPtsUs
        buffer.clear()
        firstPtsUs = -1L
        if (sentence.isNotBlank()) {
            _sentenceFlow.tryEmit(SentenceResult(sentence, pts))
        }
    }

    private fun findLastSentenceEnd(text: String): Int {
        var last = -1
        for (i in text.indices) {
            if (text[i] in SENTENCE_END_CHARS) last = i
        }
        return last
    }

    companion object {
        const val DEFAULT_MAX_LENGTH = 100
        private val SENTENCE_END_CHARS = charArrayOf('。', '！', '？', '.', '!', '?', '…')
    }
}
