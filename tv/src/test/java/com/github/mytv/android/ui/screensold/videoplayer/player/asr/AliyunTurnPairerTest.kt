package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.AliyunTurnPairerTest"`
 */
class AliyunTurnPairerTest {

    @Test
    fun deltasAccumulateUntilServerConfirmsTheTurn() {
        val pairer = AliyunTurnPairer()
        // 3.8 的 delta 是纯追加，句内句号（Mr.）不能切句
        pairer.appendSource("Good morning, Mr.")
        pairer.appendSource(" Smith.")
        pairer.appendTarget("早上好，")
        pairer.appendTarget("史密斯先生。")
        assertNull(pairer.pollPaired())

        // .completed / .done 给出整句最终稿，此前的 delta 不能再拼一遍
        pairer.completeSource("Good morning, Mr. Smith.")
        assertNull(pairer.pollPaired())
        pairer.completeTarget("早上好，史密斯先生。")

        val pair = pairer.pollPaired()
        assertEquals("Good morning, Mr. Smith.", pair!!.first)
        assertEquals("早上好，史密斯先生。", pair.second)
        assertNull(pairer.pollPaired())
    }

    @Test
    fun consecutiveTurnsPairInOrder() {
        val pairer = AliyunTurnPairer()
        pairer.completeSource("第一句原文。")
        pairer.completeSource("第二句原文。")
        pairer.completeTarget("First sentence.")
        pairer.completeTarget("Second sentence.")

        val first = pairer.pollPaired()
        assertEquals("第一句原文。", first!!.first)
        assertEquals("First sentence.", first.second)
        val second = pairer.pollPaired()
        assertEquals("第二句原文。", second!!.first)
        assertEquals("Second sentence.", second.second)
        assertNull(pairer.pollPaired())
    }

    @Test
    fun targetArrivingBeforeSourceIsNotPaired() {
        val pairer = AliyunTurnPairer()
        pairer.completeTarget("First sentence.")
        // 没有对应原文时不配出，也不能错配给后面的句子
        pairer.completeSource("第二句原文。")
        pairer.completeTarget("Second sentence.")
        assertNull(pairer.pollPaired())
    }

    @Test
    fun completedTurnClearsPartialSoNextTurnStartsFresh() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("第一句")
        pairer.completeSource("第一句原文。")
        pairer.completeTarget("First sentence.")
        pairer.pollPaired()

        pairer.appendSource("第二句")
        assertEquals("第二句", pairer.partialSource())
    }

    @Test
    fun endpointFinalizesBothSidesFromAccumulatedDeltas() {
        val pairer = AliyunTurnPairer()
        // Soniox 的 <end> 不带文本，两侧整句都是此前追加的定稿 token
        pairer.appendSource("How ")
        pairer.appendSource("are you?")
        pairer.appendTarget("你好吗？")
        pairer.completeTurn()

        val pair = pairer.pollPaired()
        assertEquals("How are you?", pair!!.first)
        assertEquals("你好吗？", pair.second)
        // 已收句的内容不会带进下一轮
        assertEquals("", pairer.partialSource())
        assertEquals("", pairer.partialTarget())
    }

    @Test
    fun blankCompletionIsIgnored() {
        val pairer = AliyunTurnPairer()
        pairer.completeSource("   ")
        pairer.completeTarget("")
        assertNull(pairer.pollPaired())
        assertEquals("", pairer.partialSource())
    }
}
