package com.github.mytv.android.mcp

import com.github.mytv.core.data.entities.channel.Channel

/**
 * MCP 的频道寻址：频道号精确 → 名称/标准名精确（经 ChannelAlias 归一）→ 包含匹配。
 *
 * 与语音换台（[com.github.mytv.android.ui.utils.VoiceChannelMatcher]）的差别只在最后一步：
 * 包含匹配命中多个时不取第一个，而是回候选让模型自己纠正。
 */
object ChannelResolver {
    sealed interface Resolution {
        data class Found(val channel: Channel) : Resolution
        data class Ambiguous(val candidates: List<Channel>) : Resolution
        data object NotFound : Resolution
    }

    /** [standardName] 由调用方注入（ChannelAlias 依赖 app 侧资源），便于单测替换 */
    fun resolve(
        raw: String,
        channels: List<Channel>,
        standardName: (String) -> String = { it },
        maxCandidates: Int = 5,
    ): Resolution {
        val query = raw.trim()
        if (query.isEmpty() || channels.isEmpty()) return Resolution.NotFound

        query.toIntOrNull()?.let { number ->
            channels.firstOrNull { numberOf(it) == number }?.let {
                return Resolution.Found(it)
            }
        }

        channels.firstOrNull {
            it.name.equals(query, true) || it.standardName.equals(query, true)
        }?.let { return Resolution.Found(it) }

        val normalizedQuery = runCatching { standardName(query) }.getOrDefault(query)
        channels.firstOrNull {
            runCatching { standardName(it.name) }.getOrDefault(it.name).equals(normalizedQuery, true) ||
                runCatching { standardName(it.standardName) }.getOrDefault(it.standardName)
                    .equals(normalizedQuery, true)
        }?.let { return Resolution.Found(it) }

        val partial = channels.filter { channel ->
            channel.name.contains(query, true) ||
                channel.standardName.contains(query, true) ||
                numberOf(channel)?.toString() == query
        }
        return when {
            partial.isEmpty() -> Resolution.NotFound
            partial.size == 1 -> Resolution.Found(partial[0])
            else -> {
                // 同名频道（多分组里重复出现的同一个台）视为同一个目标
                val distinct = partial.distinctBy { it.name to it.standardName }
                if (distinct.size == 1) Resolution.Found(distinct[0])
                else Resolution.Ambiguous(distinct.take(maxCandidates))
            }
        }
    }

    /** 与屏幕显示一致：优先 tvg-chno，没有就按列表序号（从 1 开始） */
    fun numberOf(channel: Channel): Int? =
        channel.channelNumber ?: (channel.index + 1).takeIf { channel.index >= 0 }
}
