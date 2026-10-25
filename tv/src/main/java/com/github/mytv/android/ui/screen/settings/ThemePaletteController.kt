package com.github.mytv.android.ui.screen.settings

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Main-thread owner: selection and screen hosts share one latest palette request. */
internal class ThemePaletteController(
    private val scope: CoroutineScope,
    private val currentBackground: () -> String?,
    private val applyColor: (Color) -> Unit,
) {
    private var requestedBackground: String? = null
    private var completedBackground: String? = null
    private var job: Job? = null

    fun cancel(clearCompleted: Boolean = false) {
        if (clearCompleted) completedBackground = null
        job?.cancel()
        job = null
        requestedBackground = null
    }

    fun request(background: String?, generate: suspend () -> Color?) {
        if (background == null) {
            cancel()
            return
        }
        if (background != currentBackground()) return
        if (requestedBackground == background && job?.isActive == true) return
        cancel()
        if (completedBackground == background) return
        requestedBackground = background
        job = scope.launch {
            val color = generate() ?: return@launch
            ensureActive()
            if (currentBackground() == background && requestedBackground == background) {
                applyColor(color)
                completedBackground = background
            }
        }
    }
}
