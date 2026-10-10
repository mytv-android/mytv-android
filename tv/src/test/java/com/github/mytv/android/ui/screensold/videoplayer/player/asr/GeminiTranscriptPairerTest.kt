package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.GeminiTranscriptPairerTest"`
 */
class GeminiTranscriptPairerTest {

    @Test
    fun appendOnlyFragmentsPairOnceBothSidesComplete() {
        val pairer = GeminiTranscriptPairer()
        pairer.appendSource("Hello")
        pairer.appendSource(" world.")
        // 译文尚未成句，不配出
        assertNull(pairer.pollPaired())
        pairer.appendTarget("你好")
        pairer.appendTarget("世界。")
        val pair = pairer.pollPaired()
        assertEquals("Hello world.", pair!!.first)
        assertEquals("你好世界。", pair.second)
        // 已配出的句对不会重复
        assertNull(pairer.pollPaired())
    }

    @Test
    fun fullRewriteFragmentsDoNotDuplicate() {
        val pairer = GeminiTranscriptPairer()
        pairer.appendSource("Hello")
        pairer.appendSource("Hello world")
        pairer.appendSource("Hello world.")
        pairer.appendTarget("你好")
        pairer.appendTarget("你好世界。")
        val pair = pairer.pollPaired()
        assertEquals("Hello world.", pair!!.first)
        assertEquals("你好世界。", pair.second)
        assertNull(pairer.pollPaired())
    }

    @Test
    fun fullRewriteAfterSentenceDrainedDoesNotDuplicate() {
        val pairer = GeminiTranscriptPairer()
        // 先让第一句成句出队，再收到"到目前为止的整段文本"重写
        pairer.appendSource("Hello world. How are")
        pairer.appendSource("Hello world. How are you?")
        pairer.appendTarget("你好世界。你好吗？")

        val first = pairer.pollPaired()
        assertEquals("Hello world.", first!!.first)
        assertEquals("你好世界。", first.second)
        val second = pairer.pollPaired()
        // 重写的整段不能被当成新片段再拼一遍
        assertEquals("How are you?", second!!.first)
        assertEquals("你好吗？", second.second)
        assertNull(pairer.pollPaired())
    }

    @Test
    fun cjkFragmentsJoinWithoutSpaceAsciiWithSpace() {
        val cjk = GeminiTranscriptPairer()
        cjk.appendSource("你好")
        cjk.appendSource("世界")
        assertEquals("你好世界", cjk.partialSource())

        val ascii = GeminiTranscriptPairer()
        ascii.appendSource("Hello")
        ascii.appendSource("world")
        assertEquals("Hello world", ascii.partialSource())
    }

    @Test
    fun targetLaggingHoldsPairUntilSentenceCompletes() {
        val pairer = GeminiTranscriptPairer()
        pairer.appendSource("Hello world.")
        // 原文已成句、译文队列为空
        assertNull(pairer.pollPaired())
        pairer.appendTarget("你好")
        // 译文还没凑够一整句
        assertNull(pairer.pollPaired())
        pairer.appendTarget("世界。")
        val pair = pairer.pollPaired()
        assertEquals("Hello world.", pair!!.first)
        assertEquals("你好世界。", pair.second)
    }

    @Test
    fun driftGuardDropsOldestWhenOneSideOverruns() {
        val pairer = GeminiTranscriptPairer()
        repeat(6) { pairer.appendSource("Sentence ${it + 1}.") }
        // 译文一直为空，原文积压超过 MAX_UNPAIRED(4)，最旧的两句应被丢弃
        pairer.appendTarget("译文三。译文四。")
        val first = pairer.pollPaired()
        assertEquals("Sentence 3.", first!!.first)
        assertEquals("译文三。", first.second)
        val second = pairer.pollPaired()
        assertEquals("Sentence 4.", second!!.first)
        assertEquals("译文四。", second.second)
    }
}
