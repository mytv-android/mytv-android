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
    fun unitBoundariesAccumulateUntilSentenceEnds() {
        val pairer = AliyunTurnPairer()
        // 3.8 讲话期间只有单元边界：译文停在半句（逗号）时先不弹
        pairer.appendSource("Welcome ")
        pairer.appendTarget("欢迎，")
        pairer.finishTargetUnit()
        assertNull(pairer.pollPaired())
        assertEquals("欢迎，", pairer.partialTarget())

        pairer.appendSource("back home.")
        pairer.appendTarget("回到现场。")
        pairer.finishTargetUnit()

        val pair = pairer.pollPaired()
        assertEquals("Welcome back home.", pair!!.first)
        assertEquals("欢迎，回到现场。", pair.second)
        assertNull(pairer.pollPaired())
        // 弹过的内容不带进下一句
        assertEquals("", pairer.partialSource())
        assertEquals("", pairer.partialTarget())
    }

    @Test
    fun unitBoundariesDropWholeTurnReplayOnCompletion() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("First sentence.")
        pairer.appendTarget("第一句。")
        pairer.finishTargetUnit()
        assertEquals("第一句。", pairer.pollPaired()!!.second)

        // 最后一句还没到句末标点，等 turn 收尾补弹
        pairer.appendSource("Second sentence")
        pairer.appendTarget("第二句")
        pairer.finishTargetUnit()
        assertNull(pairer.pollPaired())

        // .completed / response.done 给的是整段重放，不能再配一次
        pairer.completeSource("First sentence. Second sentence")
        pairer.completeTarget("第一句。第二句")

        val tail = pairer.pollPaired()
        assertEquals("Second sentence", tail!!.first)
        assertEquals("第二句", tail.second)
        assertNull(pairer.pollPaired())
    }

    @Test
    fun completeSentenceIsNotSplitByLengthCap() {
        val pairer = AliyunTurnPairer(hardCutChars = 20)
        pairer.appendSource("this is a fairly long English sentence")
        pairer.appendTarget("这是一句超过二十个字但完整的中文译文，不会拆到下一句。")
        pairer.finishTargetUnit()

        // 有句末标点：整句弹出，不按 20 字截断
        val pair = pairer.pollPaired()
        assertEquals("这是一句超过二十个字但完整的中文译文，不会拆到下一句。", pair!!.second)
        assertNull(pairer.pollPaired())
        assertEquals("", pairer.partialTarget())
    }

    @Test
    fun deltasNeverCutBeforeSentenceEnds() {
        val pairer = AliyunTurnPairer(hardCutChars = 20)
        pairer.appendSource("a long sentence without punctuation yet")
        pairer.appendTarget("这是一句还没有结束也没有句号的中文译文内容")

        // 增量到顶也不切：等单元边界/句末标点再决定
        assertNull(pairer.pollPaired())
        assertEquals("这是一句还没有结束也没有句号的中文译文内容", pairer.partialTarget())
    }

    @Test
    fun defaultPairerDoesNotCutByLength() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("source")
        pairer.appendTarget("字".repeat(120))
        assertNull(pairer.pollPaired())
        assertEquals(120, pairer.partialTarget().length)
    }

    @Test
    fun blankCompletionIsIgnored() {
        val pairer = AliyunTurnPairer()
        pairer.completeSource("   ")
        pairer.completeTarget("")
        assertNull(pairer.pollPaired())
        assertEquals("", pairer.partialSource())
    }

    @Test
    fun pairedSentenceCarriesArrivalOfItsFirstSourceDelta() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("Hello ", arrivalNanos = 100L)
        pairer.appendSource("world.", arrivalNanos = 200L)
        assertEquals(AliyunTurnPairer.UtteranceStart(100L), pairer.partialStart())

        pairer.completeSource("Hello world.")
        pairer.completeTarget("你好世界。")

        val pair = pairer.pollPairedWithStart()
        assertEquals("Hello world.", pair!!.source)
        assertEquals("你好世界。", pair.target)
        assertEquals(AliyunTurnPairer.UtteranceStart(100L), pair.start)
        assertNull(pairer.partialStart())

        // 下一句从自己的首段增量算起，并记下它之前最后一段原文的到达时刻
        pairer.appendSource("Second", arrivalNanos = 500L)
        assertEquals(AliyunTurnPairer.UtteranceStart(500L, previousArrivalNanos = 200L), pairer.partialStart())
    }

    @Test
    fun partialStartPrefersSentenceAwaitingTranslation() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("First.", arrivalNanos = 100L)
        pairer.completeSource("First.")
        pairer.appendSource("Second", arrivalNanos = 300L)

        // partial 文本从等译文的第一句开始
        assertEquals("First.Second", pairer.partialSource())
        assertEquals(AliyunTurnPairer.UtteranceStart(100L), pairer.partialStart())

        pairer.completeTarget("第一。")
        assertEquals(AliyunTurnPairer.UtteranceStart(100L), pairer.pollPairedWithStart()!!.start)
        assertEquals(AliyunTurnPairer.UtteranceStart(300L, previousArrivalNanos = 100L), pairer.partialStart())
    }

    @Test
    fun audioStartFromEngineIsCarriedThroughEndpoint() {
        val pairer = AliyunTurnPairer()
        // Soniox：原文 token 带 start_ms，只取一句里第一段的
        pairer.appendSource("How ", arrivalNanos = 10L, audioStartMs = 1_234L)
        pairer.appendSource("are you?", arrivalNanos = 20L, audioStartMs = 1_500L)
        pairer.appendTarget("你好吗？")
        pairer.completeTurn()

        val pair = pairer.pollPairedWithStart()
        assertEquals("How are you?", pair!!.source)
        assertEquals(AliyunTurnPairer.UtteranceStart(10L, 1_234L), pair.start)
    }

    @Test
    fun unitFlushCarriesStartOfWholeSentence() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("Welcome ", arrivalNanos = 100L)
        pairer.appendTarget("欢迎，")
        pairer.finishTargetUnit(nowNanos = 150L)
        pairer.appendSource("back home.", arrivalNanos = 200L)
        pairer.appendTarget("回到现场。")
        pairer.finishTargetUnit(nowNanos = 250L)

        val pair = pairer.pollPairedWithStart()
        assertEquals("Welcome back home.", pair!!.source)
        assertEquals(AliyunTurnPairer.UtteranceStart(100L), pair.start)
        assertNull(pairer.partialStart())
    }

    @Test
    fun hardCutRemainderStartIsInterpolatedBySourceLength() {
        val pairer = AliyunTurnPairer(hardCutChars = 20)
        pairer.appendSource("a".repeat(40), arrivalNanos = 1_000L)
        pairer.appendTarget("字".repeat(30))
        pairer.finishTargetUnit(nowNanos = 2_000L)

        // 无标点长句在 20 字处硬切，原文按比例切在 40 * 20 / 30 = 26
        val pair = pairer.pollPairedWithStart()
        assertEquals("a".repeat(26), pair!!.source)
        assertEquals("字".repeat(20), pair.target)
        assertEquals(AliyunTurnPairer.UtteranceStart(1_000L), pair.start)
        // 余下部分的开始时刻：1000 + (2000 - 1000) * 26 / 40
        assertEquals("a".repeat(14), pairer.partialSource())
        assertEquals(AliyunTurnPairer.UtteranceStart(1_650L), pairer.partialStart())
    }

    @Test
    fun resetClearsTrackedStarts() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("x", arrivalNanos = 100L)
        pairer.completeSource("x.")
        pairer.appendSource("y", arrivalNanos = 200L)
        pairer.reset()

        assertNull(pairer.partialStart())
        assertNull(pairer.pollPairedWithStart())

        pairer.appendSource("z", arrivalNanos = 300L)
        pairer.completeSource("z.")
        pairer.completeTarget("Z。")
        assertEquals(AliyunTurnPairer.UtteranceStart(300L), pairer.pollPairedWithStart()!!.start)
    }

    @Test
    fun droppedUnpairedSourcesDropTheirStarts() {
        val pairer = AliyunTurnPairer()
        for (i in 1..6) {
            pairer.appendSource("S$i", arrivalNanos = i * 100L)
            pairer.completeSource("S$i.")
        }
        // 只保留最近 4 句等译文：S1、S2 与其开始时刻一起丢弃
        assertEquals(AliyunTurnPairer.UtteranceStart(300L, previousArrivalNanos = 200L), pairer.partialStart())

        pairer.completeTarget("第三句。")
        val pair = pairer.pollPairedWithStart()
        assertEquals("S3.", pair!!.source)
        assertEquals(AliyunTurnPairer.UtteranceStart(300L, previousArrivalNanos = 200L), pair.start)
    }

    @Test
    fun hardCutRemainderUsesPreviousTextSpanWhenKnown() {
        val pairer = AliyunTurnPairer(hardCutChars = 20)
        pairer.appendSource("x", arrivalNanos = 400L)
        pairer.appendTarget("X.")
        pairer.finishTargetUnit(nowNanos = 450L)
        assertEquals("x", pairer.pollPaired()!!.first)
        pairer.appendSource("a".repeat(40), arrivalNanos = 1_000L)
        pairer.appendTarget("字".repeat(30))
        pairer.finishTargetUnit(nowNanos = 2_000L)

        val pair = pairer.pollPairedWithStart()
        assertEquals(AliyunTurnPairer.UtteranceStart(1_000L, previousArrivalNanos = 400L), pair!!.start)
        // 余下部分随最新一段到达；它之前的「上一段」按原文比例落在 400 → 1000 之间：400 + 600 * 26 / 40
        assertEquals(
            AliyunTurnPairer.UtteranceStart(1_000L, previousArrivalNanos = 790L),
            pairer.partialStart(),
        )
    }

    @Test
    fun hardCutDoesNotSplitSpacedWords() {
        val pairer = AliyunTurnPairer(hardCutChars = 20)
        pairer.appendSource("when you go to a protest in the united states these")
        pairer.appendTarget("When you go to a protest in the United States these")
        pairer.finishTargetUnit()

        val pair = pairer.pollPaired()
        // 上限 20 落在 "protest" 中间：退到它前面的空格
        assertEquals("When you go to a", pair!!.second)
        assertEquals("when you go to a", pair.first)
        assertEquals("protest in the united states these", pairer.partialSource())
    }

    @Test
    fun whitespaceOnlyDeltaKeepsWordsApart() {
        val pairer = AliyunTurnPairer()
        pairer.appendSource("you know,", arrivalNanos = 100L)
        pairer.appendSource(" ", arrivalNanos = 110L)
        pairer.appendTarget("你知道，")
        pairer.finishTargetUnit(nowNanos = 120L)
        pairer.appendSource("putting students first.", arrivalNanos = 900L)

        assertEquals("you know, putting students first.", pairer.partialSource())
        // 空格增量不算一段文字：不开新句、不刷新到达时刻
        assertEquals(AliyunTurnPairer.UtteranceStart(100L), pairer.partialStart())
    }
}
