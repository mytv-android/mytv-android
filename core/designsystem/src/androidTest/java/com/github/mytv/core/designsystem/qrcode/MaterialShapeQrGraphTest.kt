package com.github.mytv.core.designsystem.qrcode

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialShapeQrGraphTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun packedModulesCoverMatrixExactlyOutsideFinderRegions() {
        for (level in ErrorCorrectionLevel.values()) {
            for (content in listOf("batch2", "https://example.invalid/" + "abc123".repeat(80))) {
                val builder = createMaterialShapeQrBuilder(context)
                val graph = builder.updateContent(content, level)
                val matrix = builder.qrcode.matrix
                assertEquals(matrix.width, graph.lineCount)
                assertEquals(matrix.height, graph.lineCount)
                assertEquals(0, (graph.lineCount - 21) % 4)
                assertEquals(graph.lineCount * graph.moduleSize, graph.size)
                assertTrue(graph.moduleSize in 1..29)
                assertEquals(6, graph.finderPatterns.size)
                val occupied = Array(graph.lineCount) { BooleanArray(graph.lineCount) }
                val corners = listOf(0 to 0, graph.lineCount - 7 to 0, 0 to graph.lineCount - 7)
                corners.forEachIndexed { index, (x, y) ->
                    val ring = graph.finderPatterns[index]
                    val center = graph.finderPatterns[index + 3]
                    assertEquals(x * graph.moduleSize.toFloat(), ring.destRect.left, 0f)
                    assertEquals(y * graph.moduleSize.toFloat(), ring.destRect.top, 0f)
                    assertEquals(7 * graph.moduleSize.toFloat(), ring.destRect.width(), 0f)
                    assertEquals((x + 2) * graph.moduleSize.toFloat(), center.destRect.left, 0f)
                    assertEquals(833L, ring.startDelay)
                    assertEquals(1167L, center.startDelay)
                    assertEquals(EntryAnimationStyle.RotateEmphasizedZoomIn, center.animationStyle)
                    for (dx in 0..6) for (dy in 0..6) occupied[x + dx][y + dy] = true
                }
                fun checkModules(renderers: List<MaterialShapeRenderer>, foreground: Boolean) {
                    for (renderer in renderers) {
                        val rect = renderer.destRect
                        val left = (rect.left / graph.moduleSize).toInt()
                        val top = (rect.top / graph.moduleSize).toInt()
                        val right = (rect.right / graph.moduleSize).toInt()
                        val bottom = (rect.bottom / graph.moduleSize).toInt()
                        assertTrue(left >= 0 && right <= graph.lineCount && right > left)
                        assertTrue(top >= 0 && bottom <= graph.lineCount && bottom > top)
                        for (x in left until right) for (y in top until bottom) {
                            assertFalse("duplicate cell $x,$y", occupied[x][y])
                            assertEquals(foreground, matrix.get(x, y).toInt() == 1)
                            occupied[x][y] = true
                        }
                        assertTrue(renderer.colorIndex in (if (foreground) 0..2 else 3..5))
                    }
                }
                checkModules(graph.dataModules, true)
                checkModules(graph.backgroundModules, false)
                assertTrue(occupied.all { row -> row.all { it } })
            }
        }
    }

    @Test
    fun colorsDoNotReplaceGraphOrRestartEntryAnimation() = runBlocking {
        withContext(Dispatchers.Main) {
            val state = MaterialShapeQrState(context, Dispatchers.Default)
            state.updateContent("batch2", ErrorCorrectionLevel.M)
            val graph = state.graph
            val start = state.qrStartTime
            state.frameElapsed = 5000L
            state.hasFinalDataImage = true
            val colors = MaterialShapeQrColors(lightColorScheme(primary = Color.Red))
            state.updateColors(colors)
            assertSame(graph, state.graph)
            assertEquals(start, state.qrStartTime)
            assertEquals(5000L, state.frameElapsed)
            assertTrue(state.hasFinalDataImage)
            assertEquals(Color.Red.toArgb(), state.colors.primary)
            assertEquals(colors.dot1, state.colorMap[".dot1"])
            assertEquals(colors.background, state.colorMap[".bg"])
            state.updateContent("another QR", ErrorCorrectionLevel.H)
            assertNotSame(graph, state.graph)
            assertEquals(0L, state.frameElapsed)
            assertFalse(state.hasFinalDataImage)
            assertSame(colors, state.colors)
        }
    }
}
