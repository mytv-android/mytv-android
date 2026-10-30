package com.github.mytv.core.data.entities.actions

/** 全屏滑动分区手势的操作 */
enum class GestureZoneAction(val value: Int) {
    Brightness(0),
    Volume(1),
    ChangeChannel(2),
    NoAction(3);

    companion object {
        fun fromValue(value: Int): GestureZoneAction {
            return entries.firstOrNull { it.value == value } ?: NoAction
        }
    }
}
