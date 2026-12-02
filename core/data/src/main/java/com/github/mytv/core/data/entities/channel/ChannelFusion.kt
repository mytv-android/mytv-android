package com.github.mytv.core.data.entities.channel

import kotlinx.serialization.Serializable

/**
 * 融合频道：画面取自 [video]，声音取自 [audio]，两个原频道都不改。
 * 单独存储，不写进任何订阅源；每一路按「订阅源 + 线路」钉住，订阅源刷新后对账更新。
 */
@Serializable
data class ChannelFusion(
    /** 生成后不变（UUID） */
    val id: String,

    /** 空 = 用画面源台名 */
    val name: String = "",

    /** 画面 */
    val video: ChannelFusionSource,

    /** 声音 */
    val audio: ChannelFusionSource,

    /** 声音偏移（毫秒）：正 = 声音延后，负 = 声音提前，范围 ±30000 */
    val audioOffsetMs: Int = 0,

    /** 校准时自动对齐成功过：只有这种才在播放中每 10 秒复测 */
    val autoAligned: Boolean = false,
)
