package com.github.mytv.android.ui.screensold.classicchannel

import com.github.mytv.core.data.entities.channel.ChannelGroup

internal fun sourceSelectionTargetGroupIndex(
    groups: List<ChannelGroup>,
    isSelectable: (ChannelGroup) -> Boolean,
): Int? {
    for ((index, group) in groups.withIndex()) {
        if (isSelectable(group)) return index
    }
    return null
}
