package com.github.mytv.android.ui.utils

/**
 * 起播时用户所在的列表，决定播放器里上/下键换台的范围。
 *
 * 同一个频道可能同时出现在收藏和某个分组里，不能再按台名猜测来源：
 * 从收藏起播就在收藏里循环，从央视分组起播就在央视分组里换台。
 */
enum class ChannelChangeSource {
    /** 未知来源：沿用旧的换台优先级（收藏 → 最近 → 分组） */
    Auto,

    /** 收藏列表 */
    Favorite,

    /** 最近观看列表 */
    History,

    /** 全部频道（播放器频道面板货架） */
    All,

    /** 指定分组，配合 [Configs.iptvChannelChangeGroupName] 使用 */
    Group,
}
