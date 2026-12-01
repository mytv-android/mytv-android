package com.github.mytv.android.ui.screen.epgguide.components

import com.github.mytv.core.data.entities.epg.EpgProgramme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.random.Random

class EpgGridLayoutTest {
    @Test fun binaryRangesMatchOriginalFullScanIncludingEdgeEquality() {
        val random = Random(11)
        val blocks = List(80) { index ->
            EpgGridItem.Gap(index * 60_000L, index * 60_000L + random.nextLong(1, 20) * 60_000L)
        }
        val width = 280f
        val density = 1.5f
        val layout = EpgGridLayout(blocks, width, density)
        val starts = mutableListOf<Float>()
        val ends = mutableListOf<Float>()
        var x = 0f
        for (block in blocks) {
            starts += x
            x += (block.end - block.start).toFloat() / 3_600_000f * width * density
            ends += x
        }
        val positions = listOf(-2500f, 0f, x, x + 2500f) + starts + ends + List(100) { random.nextFloat() * x }
        for (scroll in positions) {
            val range = layout.range(scroll, 1000f, 700f)
            val expected = blocks.indices.filter { !(ends[it] < scroll - 2500f || starts[it] > scroll + 3500f) }
            assertEquals(expected, (range.first until range.endExclusive).toList())
            for (index in expected) {
                assertEquals(ends[index] > scroll && starts[index] < scroll + 700f,
                    index >= range.focusFirst && index < range.focusEndExclusive)
            }
            val prefix = blocks.take(range.first).sumOf { it.end - it.start }.toFloat() / 3_600_000f * width
            val suffix = blocks.drop(range.endExclusive).sumOf { it.end - it.start }.toFloat() / 3_600_000f * width
            assertEquals(prefix, layout.prefixDp(range.first), 0f)
            assertEquals(suffix, layout.suffixDp(range.endExclusive), 0f)
        }
    }

    @Test fun crossingIndexFindsOnlyTheBlockCutByTheLeftEdge() {
        val blocks = listOf(
            EpgGridItem.Gap(0, 1_800_000),
            EpgGridItem.Gap(1_800_000, 3_600_000),
        )
        val layout = EpgGridLayout(blocks, 200f, 1f)
        assertEquals(-1, layout.crossingIndex(0f))
        assertEquals(0, layout.crossingIndex(50f))
        assertEquals(-1, layout.crossingIndex(100f))
        assertEquals(1, layout.crossingIndex(150f))
        assertEquals(-1, layout.crossingIndex(200f))
        assertEquals(100f, layout.startPx(1), 0f)
    }

    @Test fun blockBuilderKeepsOriginalGapsClippingAndOrder() {
        val programs = listOf(
            EpgProgramme(startAt = 50, endAt = 120, title = "second"),
            EpgProgramme(startAt = -20, endAt = 20, title = "first"),
        )
        val blocks = buildEpgGridItems(programs, 0, 100)
        assertEquals(listOf(0L, 20L, 50L), blocks.map { it.start })
        assertEquals(listOf(20L, 50L, 100L), blocks.map { it.end })
        assertEquals(listOf("first", "second"), blocks.filterIsInstance<EpgGridItem.Program>().map { it.program.title })
        assertFalse(EpgGridLayout(emptyList(), 280f, 1f).hasPrograms)
        assertEquals(EpgGridRange(0, 0, 0, 0), EpgGridLayout(emptyList(), 280f, 1f).range(0f, 1000f, 700f))
    }
}
