package com.github.mytv.android.ui.screen.settings

import androidx.compose.ui.graphics.Color
import com.github.mytv.android.ui.screen.components.AppThemeDef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ThemePaletteControllerTest {
    @Test
    fun hostAndSelectionCoalesceAndLateOldResultCannotWin() = runBlocking {
        var current: String? = "old"
        var requests = 0
        val colors = mutableListOf<Color>()
        val oldResult = CompletableDeferred<Color>()
        val newestResult = CompletableDeferred<Color>()
        val controller = ThemePaletteController(this, { current }, { colors.add(it) })
        controller.request("old") {
            requests++
            // A non-cooperative decoder still cannot publish after its job is cancelled.
            withContext(NonCancellable) { oldResult.await() }
        }
        yield()
        controller.request("old") { requests++; Color.Green }
        current = "new"
        controller.request("new") { requests++; newestResult.await() }
        yield()
        newestResult.complete(Color.Blue)
        yield()
        oldResult.complete(Color.Red)
        yield()
        controller.request("new") { requests++; Color.Yellow }
        yield()
        assertEquals(2, requests)
        assertEquals(listOf(Color.Blue), colors)
        controller.cancel()
    }

    @Test
    fun resetAndTargetCheckPreventLatePublication() = runBlocking {
        var current: String? = "old"
        val result = CompletableDeferred<Color>()
        val colors = mutableListOf<Color>()
        val controller = ThemePaletteController(this, { current }, { colors.add(it) })
        controller.request("old") { result.await() }
        yield()
        current = null
        result.complete(Color.Red)
        yield()
        controller.request(null) { Color.Blue }
        assertEquals(emptyList<Color>(), colors)
        controller.cancel()
    }

    @Test
    fun explicitReselectionCanRegenerateCompletedPalette() = runBlocking {
        val colors = mutableListOf<Color>()
        val controller = ThemePaletteController(this, { "same" }, { colors.add(it) })
        controller.request("same") { Color.Red }
        yield()
        controller.cancel(clearCompleted = true)
        controller.request("same") { Color.Blue }
        yield()
        assertEquals(listOf(Color.Red, Color.Blue), colors)
        controller.cancel()
    }

    @Test
    fun timestampResolutionIsExplicitAndBuiltInsKeepTheirIdentity() {
        val builtIn = AppThemeDef("built in", "base64")
        assertSame(builtIn, builtIn.resolveTimestamp(1L))
        val raw = AppThemeDef("custom", "https://example.invalid/{timestamp}", "file:/{timestamp}")
        val first = raw.resolveTimestamp(10L)
        assertSame(first, first.resolveTimestamp(20L))
        assertEquals("https://example.invalid/10", first.background)
        assertEquals("file:/10", first.texture)
        assertEquals("https://example.invalid/20", raw.resolveTimestamp(20L).background)
        assertEquals("https://example.invalid/{timestamp}", raw.background)
    }
}
