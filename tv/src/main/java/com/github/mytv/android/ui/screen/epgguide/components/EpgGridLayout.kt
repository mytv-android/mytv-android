package com.github.mytv.android.ui.screen.epgguide.components

import com.github.mytv.core.data.entities.epg.EpgProgramme

sealed class EpgGridItem(val start: Long, val end: Long) {
    class Program(val program: EpgProgramme, start: Long, end: Long) : EpgGridItem(start, end)
    class Gap(start: Long, end: Long) : EpgGridItem(start, end)
}

internal fun buildEpgGridItems(programs: List<EpgProgramme>, dayStart: Long, dayEnd: Long): List<EpgGridItem> {
    val blocks = mutableListOf<EpgGridItem>()
    var currentTime = dayStart
    programs.filter { it.endAt > dayStart && it.startAt < dayEnd }.sortedBy { it.startAt }.forEach { program ->
        if (program.startAt > currentTime) blocks.add(EpgGridItem.Gap(currentTime, program.startAt))
        val start = maxOf(program.startAt, dayStart)
        val end = minOf(program.endAt, dayEnd)
        if (end > start) blocks.add(EpgGridItem.Program(program, start, end))
        currentTime = end
    }
    if (currentTime < dayEnd) blocks.add(EpgGridItem.Gap(currentTime, dayEnd))
    return blocks
}

internal data class EpgGridRange(
    val first: Int,
    val endExclusive: Int,
    val focusFirst: Int,
    val focusEndExclusive: Int,
)

/** Precompute the original row's accumulated widths once, then locate four bounds in O(log N). */
internal class EpgGridLayout(val blocks: List<EpgGridItem>, private val hourWidthDp: Float, density: Float) {
    private val starts = FloatArray(blocks.size)
    private val ends = FloatArray(blocks.size)
    private val durations = LongArray(blocks.size + 1)
    val hasPrograms = blocks.any { it is EpgGridItem.Program }

    init {
        var x = 0f
        blocks.forEachIndexed { index, block ->
            starts[index] = x
            x += widthDp(index) * density
            ends[index] = x
            durations[index + 1] = durations[index] + block.end - block.start
        }
    }

    fun widthDp(index: Int): Float = (blocks[index].end - blocks[index].start).toFloat() / 3_600_000f * hourWidthDp
    fun prefixDp(index: Int): Float = durations[index].toFloat() / 3_600_000f * hourWidthDp
    fun suffixDp(index: Int): Float = (durations.last() - durations[index]).toFloat() / 3_600_000f * hourWidthDp

    /** [prewarmPx]：视口两侧额外组合的预热宽度（竖屏 2500px，横屏按半个视口）。 */
    fun range(scrollPx: Float, screenWidthPx: Float, viewportPx: Float, prewarmPx: Float = 2500f): EpgGridRange {
        val first = firstIndex(ends) { it >= scrollPx - prewarmPx }
        val end = firstIndex(starts) { it > scrollPx + screenWidthPx + prewarmPx }.coerceAtLeast(first)
        return EpgGridRange(
            first, end,
            firstIndex(ends) { it > scrollPx },
            firstIndex(starts) { it >= scrollPx + viewportPx },
        )
    }

    /** 块起点（px，从当天 0 点量起） */
    fun startPx(index: Int): Float = starts[index]

    /** 跨过可视区左缘（起点在左缘之外、终点在左缘之内）的块；没有时返回 -1。每行最多一块 */
    fun crossingIndex(scrollPx: Float): Int {
        val index = firstIndex(ends) { it > scrollPx }
        return if (index < blocks.size && starts[index] < scrollPx - 0.5f) index else -1
    }

    private inline fun firstIndex(values: FloatArray, predicate: (Float) -> Boolean): Int {
        var low = 0
        var high = values.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (predicate(values[middle])) high = middle else low = middle + 1
        }
        return low
    }
}
