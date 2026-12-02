package com.github.mytv.core.data.entities.channel

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
@Immutable
data class ChannelFusionList(
    val value: List<ChannelFusion> = emptyList(),
) : List<ChannelFusion> by value
