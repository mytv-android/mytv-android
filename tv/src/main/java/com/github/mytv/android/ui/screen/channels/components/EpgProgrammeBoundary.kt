package com.github.mytv.android.ui.screen.channels.components

import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent

/** The repository includes the end instant; wake just after it, or when the next show starts. */
internal fun nextEpgProgrammeBoundary(recent: EpgProgrammeRecent?, now: Long): Long? {
    val currentEnd = recent?.now?.endAt?.takeIf { it >= now && it < Long.MAX_VALUE }?.plus(1L)
    val nextStart = recent?.next?.startAt?.takeIf { it > now }
    return when {
        currentEnd == null -> nextStart
        nextStart == null -> currentEnd
        else -> minOf(currentEnd, nextStart)
    }
}
