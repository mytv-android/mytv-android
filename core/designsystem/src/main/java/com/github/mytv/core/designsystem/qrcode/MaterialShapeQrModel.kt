package com.github.mytv.core.designsystem.qrcode

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class MaterialShapeQrColors(
    val primary: Int,
    val secondary: Int,
    val accent: Int,
    val background: Int,
    val dot1: Int,
    val dot2: Int,
    val dot3: Int,
) {
    val filters = listOf(primary, secondary, accent, dot1, dot2, dot3).map {
        PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN)
    }

    constructor(scheme: ColorScheme) : this(
        scheme.primary.toArgb(), scheme.secondary.toArgb(), scheme.tertiary.toArgb(),
        scheme.surfaceContainerHighest.toArgb(), scheme.primary.copy(38 / 255f).toArgb(),
        scheme.onSurface.copy(25 / 255f).toArgb(),
        scheme.tertiaryContainer.copy(76 / 255f).toArgb(),
    )
}

internal class MaterialShapeQrGraph(
    val lineCount: Int,
    val size: Int,
    val moduleSize: Int,
    val finderPatterns: List<MaterialShapeRenderer>,
    val dataModules: List<MaterialShapeRenderer>,
    val backgroundModules: List<MaterialShapeRenderer>,
)

internal class MaterialShapeQrState(
    private val context: Context,
    private val preparationDispatcher: CoroutineDispatcher,
) {
    var graph by mutableStateOf<MaterialShapeQrGraph?>(null)
        private set
    var colors by mutableStateOf(MaterialShapeQrColors(lightColorScheme()))
        private set
    val colorMap = mutableStateMapOf(
        ".bg" to colors.background, ".dot1" to colors.dot1,
        ".dot2" to colors.dot2, ".dot3" to colors.dot3,
    )
    var hasFinalDataImage by mutableStateOf(false)
    var qrStartTime = 0L
        private set
    var frameElapsed by mutableLongStateOf(0L)
    var lottieScale by mutableFloatStateOf(0f)

    suspend fun updateContent(content: String, level: ErrorCorrectionLevel) {
        val prepared = withContext(preparationDispatcher) {
            val result = createMaterialShapeQrBuilder(context) { ensureActive() }
                .updateContent(content, level)
            ensureActive()
            result
        }
        // A single publication; the worker never touches this graph again.
        graph = prepared
        qrStartTime = System.currentTimeMillis()
        frameElapsed = 0L
        lottieScale = 0f
        hasFinalDataImage = false
        drawAnimationBackground(0L)
    }

    fun updateColors(value: MaterialShapeQrColors) {
        if (colors == value) return
        colors = value
        colorMap[".dot1"] = value.dot1
        colorMap[".dot2"] = value.dot2
        colorMap[".dot3"] = value.dot3
        updateBackgroundColor(frameElapsed)
    }

    private fun updateBackgroundColor(elapsedMs: Long) {
        val alpha = when {
            elapsedMs < 250L -> 0f
            elapsedMs < 583L -> (elapsedMs - 250L).toFloat() / 333f
            else -> 1f
        }
        colorMap[".bg"] = ColorUtils.setAlphaComponent(colors.background, (alpha * 255).toInt())
    }

    fun drawAnimationBackground(elapsedMs: Long) {
        lottieScale = when {
            elapsedMs < 250L -> 0f
            elapsedMs >= 1083L -> 1f
            else -> (EmphasizedInterpolator.getInterpolation((elapsedMs - 250L) / 833f) * 0.19999999f) + 0.8f
        }
        updateBackgroundColor(elapsedMs)
    }
}

@Composable
internal fun rememberMaterialShapeQrState(
    context: Context = LocalContext.current,
    colorScheme: ColorScheme,
    preparationDispatcher: CoroutineDispatcher = Dispatchers.Default,
): MaterialShapeQrState {
    val state = remember(context, preparationDispatcher) {
        MaterialShapeQrState(context, preparationDispatcher)
    }
    val colors = remember(colorScheme) { MaterialShapeQrColors(colorScheme) }
    SideEffect(state, colors) { state.updateColors(colors) }
    return state
}
