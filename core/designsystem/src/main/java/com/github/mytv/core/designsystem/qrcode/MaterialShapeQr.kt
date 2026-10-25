package com.github.mytv.core.designsystem.qrcode

import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.withTranslation
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.github.mytv.core.designsystem.R
import kotlinx.coroutines.isActive
import kotlin.math.min

@Composable
fun MaterialShapeQr(
    modifier: Modifier = Modifier,
    content: String,
    ecLevel: MaterialShapeQrErrorCorrectionLevel = MaterialShapeQrErrorCorrectionLevel.M,
    colorScheme: ColorScheme? = null
) {
    val context = LocalContext.current
    val view = LocalView.current
    val state = rememberMaterialShapeQrState(
        colorScheme = colorScheme ?: remember(context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                androidx.compose.material3.dynamicLightColorScheme(context)
            } else {
                androidx.compose.material3.lightColorScheme()
            }
        }
    )
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.lottie_qrcode_background))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = LottieConstants.IterateForever
    )

    val lottieDynamicProperties = rememberMaterialShapeQrLottieDynamicProperties(state.colorMap)

    LaunchedEffect(state, content, ecLevel) {
        state.updateContent(content, ecLevel.level)
        while (isActive) {
            withFrameMillis {
                state.frameElapsed = System.currentTimeMillis() - state.qrStartTime
            }
            // 在动画循环中更新背景缩放和颜色，而非在 Canvas 绘制回调中修改状态
            if (!state.hasFinalDataImage) {
                state.drawAnimationBackground(state.frameElapsed)
                if (state.frameElapsed > 3000L) {
                    state.hasFinalDataImage = true
                }
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && state.hasFinalDataImage) {
                break
            }
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f),
        contentAlignment = Alignment.Center
    ) {
        LottieAnimation(
            modifier = Modifier.graphicsLayer {
                scaleX = state.lottieScale
                scaleY = state.lottieScale
            },
            composition = composition,
            progress = { progress },
            dynamicProperties = lottieDynamicProperties
        )
        if (view.isInEditMode) {
            LottieAnimation(
                composition = composition,
                progress = { progress },
                dynamicProperties = lottieDynamicProperties
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize(0.8f)
        ) {

            val nonFinderFrameElapsed by remember(state) {
                derivedStateOf {
                    if (state.hasFinalDataImage) 3000L else state.frameElapsed
                }
            }

            val graph = state.graph
            NonFinderPatternsCanvas(
                qrcodeLineCount = graph?.lineCount ?: 0,
                qrcodeSize = graph?.size ?: 0,
                frameElapsedProvider = { nonFinderFrameElapsed },
                dataModuleShapeList = graph?.dataModules.orEmpty(),
                backgroundModuleShapeList = graph?.backgroundModules.orEmpty(),
                colorFiltersProvider = { state.colors.filters },
            )
            FinderPatternsCanvas(
                qrcodeLineCount = graph?.lineCount ?: 0,
                qrcodeSize = graph?.size ?: 0,
                frameElapsedProvider = { state.frameElapsed },
                finderPatternShapeList = graph?.finderPatterns.orEmpty(),
                colorFiltersProvider = { state.colors.filters },
            )
        }
    }
}

@Composable
fun NonFinderPatternsCanvas(
    modifier: Modifier = Modifier,
    qrcodeLineCount: Int,
    qrcodeSize: Int,
    frameElapsedProvider: () -> Long,
    dataModuleShapeList: List<MaterialShapeRenderer>,
    backgroundModuleShapeList: List<MaterialShapeRenderer>,
    colorFiltersProvider: () -> List<PorterDuffColorFilter> = { emptyList() },
) {
    Canvas(
        modifier = modifier.fillMaxSize()
    ) {
        val native = drawContext.canvas.nativeCanvas

        if (qrcodeLineCount == 0) return@Canvas

        val canvasWidth = size.width
        val canvasHeight = size.height

        val scale = min(canvasWidth / qrcodeSize.toFloat(), canvasHeight / qrcodeSize.toFloat())
        val scaledWidth = qrcodeSize * scale
        val scaledHeight = qrcodeSize * scale

        val tx = (canvasWidth - scaledWidth) / 2f
        val ty = (canvasHeight - scaledHeight) / 2f

        val elapsed = frameElapsedProvider()
        val colorFilters = colorFiltersProvider()

        native.withTranslation(tx, ty) {
            scale(scale, scale)
            drawShapeListOnCanvas(dataModuleShapeList, this, elapsed, colorFilters)
            drawShapeListOnCanvas(backgroundModuleShapeList, this, elapsed, colorFilters)
        }
    }
}

@Composable
fun FinderPatternsCanvas(
    modifier: Modifier = Modifier,
    qrcodeLineCount: Int,
    qrcodeSize: Int,
    frameElapsedProvider: () -> Long,
    finderPatternShapeList: List<MaterialShapeRenderer>,
    colorFiltersProvider: () -> List<PorterDuffColorFilter> = { emptyList() },
) {
    Canvas(
        modifier = modifier.fillMaxSize()
    ) {
        val native = drawContext.canvas.nativeCanvas

        if (qrcodeLineCount == 0) return@Canvas

        val canvasWidth = size.width
        val canvasHeight = size.height

        val scale = min(canvasWidth / qrcodeSize.toFloat(), canvasHeight / qrcodeSize.toFloat())
        val scaledWidth = qrcodeSize * scale
        val scaledHeight = qrcodeSize * scale

        val tx = (canvasWidth - scaledWidth) / 2f
        val ty = (canvasHeight - scaledHeight) / 2f

        val elapsed = frameElapsedProvider()
        val colorFilters = colorFiltersProvider()

        native.withTranslation(tx, ty) {
            scale(scale, scale)
            drawShapeListOnCanvas(finderPatternShapeList, this, elapsed, colorFilters)
        }
    }
}

private fun drawShapeListOnCanvas(
    list: List<MaterialShapeRenderer>,
    canvas: Canvas,
    elapsedMs: Long,
    colorFilters: List<PorterDuffColorFilter>,
) {
    list.forEach { it.draw(canvas, elapsedMs, colorFilters) }
}

@Composable
private fun rememberMaterialShapeQrLottieDynamicProperties(
    colorMap: Map<String, Int>
): com.airbnb.lottie.compose.LottieDynamicProperties {
    val properties = colorMap.map { (key, color) ->
        val filter = remember(color) { PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }
        rememberLottieDynamicProperty(
            property = LottieProperty.COLOR_FILTER,
            keyPath = arrayOf("**", key, "**"),
        ) {
            filter
        }
    }.toTypedArray()
    return rememberLottieDynamicProperties(*properties)
}
