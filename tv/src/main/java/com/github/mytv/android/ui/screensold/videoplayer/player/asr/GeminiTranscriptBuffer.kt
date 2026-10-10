package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/**
 * Gemini Live Translate 增量文本拼接缓冲。
 *
 * 移植自 https://github.com/luoxiaoxin123/live-translate
 * （app/src/main/java/com/livetranslate/app/util/TranscriptBuffer.kt，Apache-2.0 License）。
 *
 * 服务端的增量文本有两种形态：有时重发"到目前为止的整段文本"，有时只发下一个片段。
 * 英文片段之间需要补一个拼接空格；CJK 文字之间不能加空格。
 */
object GeminiTranscriptBuffer {

    /**
     * 把 [chunk] 并入 [buffer]。
     *
     * 调用方绝不能自行删除 [buffer] 已消费的部分——整段重写靠 `chunk.startsWith(buffer)`
     * 前缀匹配识别，缓冲被截断后重写会被误判成新片段而重复拼接。需要记录消费进度的
     * 调用方请另存下标，并按本函数的返回值修正。
     *
     * @return 因超出 [maxChars] 而从头部裁掉的字符数（调用方据此修正已消费下标）
     */
    fun append(buffer: StringBuilder, chunk: String, maxChars: Int): Int {
        if (chunk.isEmpty()) return 0
        if (chunk.length >= buffer.length && chunk.startsWith(buffer)) {
            // 整段重写：直接替换。已有内容是新内容的前缀，原下标依然有效
            buffer.clear(); buffer.append(chunk)
        } else if (buffer.endsWith(chunk)) {
            // 重复尾部，忽略
        } else {
            if (shouldInsertJoinSpace(buffer, chunk)) buffer.append(' ')
            buffer.append(chunk)
        }
        if (maxChars > 0 && buffer.length > maxChars) {
            var cut = buffer.length - maxChars
            if (cut < buffer.length && buffer[cut].isLowSurrogate()) cut++
            if (cut > 0) {
                buffer.delete(0, cut)
                return cut
            }
        }
        return 0
    }

    internal fun shouldInsertJoinSpace(buffer: StringBuilder, chunk: String): Boolean {
        if (buffer.isEmpty() || chunk.isEmpty()) return false
        val left = buffer.last(); val right = chunk.first()
        if (left.isWhitespace() || right.isWhitespace()) return false
        if (isCjkWriting(left) || isCjkWriting(right)) return false
        return true
    }

    internal fun isCjkWriting(c: Char): Boolean {
        val code = c.code
        return when {
            code == 0x3000 -> false
            code in 0x2E80..0x9FFF -> true
            code in 0xF900..0xFAFF -> true
            code in 0xFF00..0xFFEF -> true
            code in 0xAC00..0xD7AF -> true
            else -> false
        }
    }
}
