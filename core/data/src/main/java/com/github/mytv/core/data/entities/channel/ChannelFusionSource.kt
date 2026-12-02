package com.github.mytv.core.data.entities.channel

import kotlinx.serialization.Serializable

/**
 * 融合频道的一路（画面或声音）。
 * 来源订阅源按「名 + 地址」识别（同 IptvSourceRef），订阅源改名、改地址时迁移。
 */
@Serializable
data class ChannelFusionSource(
    val iptvSourceName: String,
    val iptvSourceUrl: String,
    val groupName: String,

    /** 最近一次解析到的快照（含全部线路），源里找不到时兜底 */
    val channel: Channel,

    /** 钉住的那条线路：偏移是针对这一对线路校准的 */
    val lineUrl: String,

    /** 订阅源刷新后在原来的源里找不到 / 源被删 */
    val missing: Boolean = false,
)
