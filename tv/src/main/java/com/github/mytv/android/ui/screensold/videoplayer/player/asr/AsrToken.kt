package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/**
 * ASR token 级时间戳(绝对 PTS)。
 *
 * 由 [com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrPipeline] 把
 * sherpa `OfflineRecognizerResult` 的相对时间戳(秒,相对段起点)加上段起始 PTS
 * 转换为绝对 PTS。下游渲染用 `positionUs >= ptsUs` 判定该 token 是否已"播到"，
 * 实现逐 token 卡拉OK式高亮(中文≈逐字)。
 *
 * text 已清洗:去掉 sherpa BPE 词边界标记 `▁`(U+2581)/前导 `_`。
 */
data class AsrToken(
    val text: String,
    val ptsUs: Long,
)
