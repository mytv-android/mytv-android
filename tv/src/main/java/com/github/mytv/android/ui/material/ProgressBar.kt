package com.github.mytv.android.ui.material

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.DevicePerformance

/**
 * 节目进度条（横竖屏共用）：平直线条，不用波浪——波浪的振幅让当前位置读不准，持续起伏在视频画面旁也是视觉噪点。
 * 活动段与轨道之间不留间隙、不画终点圆点，活动段的端点就是当前时刻。默认 primary 配 outlineVariant 轨道。
 * 高度由调用方给：一般 3dp，卡片内 4dp；视频浮层里的列表用 2dp，轨道传 Color.Transparent 只画已播部分。
 * 只有电视换台信息条用 [WavyProgressBar]。
 */
@Composable
fun ProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    colors: ProgressBarColors = ProgressBarDefaults.colors(),
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        label = "progress",
    )

    LinearProgressIndicator(
        progress = { animatedProgress },
        modifier = modifier,
        color = colors.progressColor,
        trackColor = colors.barColor,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** 波浪进度：只给电视换台信息条的当前节目用。低性能退回平直进度条。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    colors: ProgressBarColors = ProgressBarDefaults.colors(),
    amplitude: (progress: Float) -> Float = WavyProgressIndicatorDefaults.indicatorAmplitude,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = WavyProgressIndicatorDefaults.ProgressAnimationSpec,
    )
    val isLowPerformance = DevicePerformance.isLowPerformance

    if (isLowPerformance) {
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = modifier,
            color = colors.progressColor,
            trackColor = colors.barColor,
        )
    } else {
        LinearWavyProgressIndicator(
            progress = { animatedProgress },
            modifier = modifier,
            color = colors.progressColor,
            trackColor = colors.barColor,
            amplitude = amplitude,
        )
    }
}

enum class ProgressBarSize {
    Default, Large
}

data class ProgressBarColors(
    val barColor: Color,
    val progressColor: Color,
)

object ProgressBarDefaults {
    @Composable
    fun colors(
        barColor: Color = MaterialTheme.colorScheme.outlineVariant,
        progressColor: Color = MaterialTheme.colorScheme.primary,
    ): ProgressBarColors = ProgressBarColors(barColor, progressColor)
}

@Preview
@Composable
private fun ProgressBarPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .width(500.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            ProgressBar(
                0.5f,
                modifier = Modifier
                    .width(300.dp)
                    .height(3.dp),
            )
            WavyProgressBar(
                0.5f,
                modifier = Modifier
                    .width(300.dp)
                    .height(10.dp),
            )
        }
    }
}
