package top.yogiczy.mytv.tv.ui.screensold.classicchannel

import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup

internal fun sourceSelectionTargetGroupIndex(
    groups: List<ChannelGroup>,
    isSelectable: (ChannelGroup) -> Boolean,
): Int? {
    for ((index, group) in groups.withIndex()) {
        if (isSelectable(group)) return index
    }
    return null
}
