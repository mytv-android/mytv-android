package com.github.mytv.android.ui.screen.monitor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Debug
import android.view.Display
import android.view.Window
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.metrics.performance.JankStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme

/**
 * 综合性能监控面板：FPS、Frame Time、Jank、PSS 内存。
 *
 * Jank 判定使用 AndroidX JankStats 库 (`androidx.metrics:metrics-performance`)：
 * - API 31+ 用 FrameTimeline（区分 expected vs actual deadline，最准）
 * - API 24-30 用 FrameMetrics
 * - API 23 fallback 到 OnPreDrawListener
 * 库自适应设备刷新率，比手动用 frameInterval 阈值判定更准确。
 *
 * 统计窗口 15s，按时间戳精确滑动。
 */
@Composable
fun MonitorPopup(modifier: Modifier = Modifier) {
    val state = rememberPerfMonitorState()
    Box(modifier = modifier.fillMaxSize()) {
        PerfMonitorPanel(
            state = state,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp),
        )
    }
}

@Composable
private fun PerfMonitorPanel(
    state: PerfMonitorState,
    modifier: Modifier = Modifier,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Column(
        modifier = modifier
            .width(320.dp)
            .background(
                dynamicCinema.surfaces.overlay,
                MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MetricRow(
            label = "FPS",
            current = state.fpsCurrent.toString(),
            stats = "${state.fpsMin}/${state.fpsAvg}/${state.fpsMax}",
            valueColor = fpsColor(state.fpsCurrent, state.targetFps),
            chart = {
                FpsBarChart(
                    values = state.fpsHistory,
                    capacity = FpsHistorySize,
                    targetFps = state.targetFps,
                    modifier = Modifier
                        .height(14.dp)
                        .width(110.dp),
                )
            },
        )
        MetricRow(
            label = "Frame",
            current = "%.1fms".format(state.frameTimeCurrentMs),
            stats = "%.1f/%.1f/%.1f".format(
                state.frameTimeMinMs, state.frameTimeAvgMs, state.frameTimeMaxMs
            ),
            valueColor = frameTimeColor(state.frameTimeCurrentMs, state.frameBudgetMs),
        )
        MetricRow(
            label = "Jank",
            current = state.jankCount.toString(),
            stats = "severe ${state.severeJankCount}",
            valueColor = if (state.jankCount > 0) Color(0xFFFFB300) else Color(0xFF00C853),
        )
        MetricRow(
            label = "PSS",
            current = "${state.pssCurrentMb}MB",
            stats = "${state.pssMinMb}/${state.pssAvgMb}/${state.pssMaxMb}",
            valueColor = pssColor(state.pssCurrentMb),
            chart = {
                PssBarChart(
                    values = state.pssHistory,
                    capacity = PssHistorySize,
                    modifier = Modifier
                        .height(14.dp)
                        .width(110.dp),
                )
            },
        )
        Text(
            text = "min/avg/max · window ${PerfMonitorWindowSec}s · JankStats · target ${state.targetFps}fps",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun MetricRow(
    label: String,
    current: String,
    stats: String,
    valueColor: Color,
    chart: (@Composable () -> Unit)? = null,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.width(40.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.85f),
        )
        Text(
            text = current,
            modifier = Modifier.width(64.dp),
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = valueColor,
        )
        if (chart != null) {
            chart()
        } else {
            Text(
                text = stats,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.65f),
            )
        }
    }
    if (chart != null) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "",
                modifier = Modifier.width(40.dp),
            )
            Text(
                text = stats,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
private fun FpsBarChart(
    values: List<Int>,
    capacity: Int,
    targetFps: Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (capacity <= 0) return@Canvas
        val barSpacing = 1.dp.toPx()
        val barWidth = ((size.width - barSpacing * (capacity - 1)) / capacity).coerceAtLeast(1f)
        val maxBarHeight = size.height
        val offset = capacity - values.size
        for (i in values.indices) {
            val fps = values[i].coerceIn(0, targetFps)
            val barHeight = fps * maxBarHeight / targetFps
            val x = (offset + i) * (barWidth + barSpacing)
            val y = size.height - barHeight
            val color = when {
                fps >= targetFps - 5 -> Color(0xFF00C853)
                fps >= targetFps * 2 / 3 -> Color(0xFFFFB300)
                else -> Color(0xFFEF5350)
            }
            drawRect(color, topLeft = Offset(x, y), size = Size(barWidth, barHeight))
        }
    }
}

@Composable
private fun PssBarChart(
    values: List<Int>,
    capacity: Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (capacity <= 0 || values.isEmpty()) return@Canvas
        val maxVal = ((values.max()) * 1.1f).coerceAtLeast(1f)
        val barSpacing = 1.dp.toPx()
        val barWidth = ((size.width - barSpacing * (capacity - 1)) / capacity).coerceAtLeast(1f)
        val maxBarHeight = size.height
        val offset = capacity - values.size
        for (i in values.indices) {
            val mb = values[i]
            val barHeight = (mb / maxVal) * maxBarHeight
            val x = (offset + i) * (barWidth + barSpacing)
            val y = size.height - barHeight
            drawRect(pssColor(mb), topLeft = Offset(x, y), size = Size(barWidth, barHeight))
        }
    }
}

private fun fpsColor(fps: Int, target: Int): Color = when {
    fps >= target - 5 -> Color(0xFF00C853)
    fps >= target * 2 / 3 -> Color(0xFFFFB300)
    else -> Color(0xFFEF5350)
}

private fun frameTimeColor(ms: Float, budgetMs: Float): Color = when {
    ms <= budgetMs * 1.05f -> Color(0xFF00C853)
    ms <= budgetMs * 2f -> Color(0xFFFFB300)
    else -> Color(0xFFEF5350)
}

private fun pssColor(mb: Int): Color = when {
    mb < 300 -> Color(0xFF00C853)
    mb < 600 -> Color(0xFFFFB300)
    else -> Color(0xFFEF5350)
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/* ---------- State + 采集 ---------- */

internal const val PerfMonitorWindowSec = 15
private const val FpsBucketIntervalMs = 1000L
private const val PssBucketIntervalMs = 1000L
internal const val FpsHistorySize = (PerfMonitorWindowSec * 1000L / FpsBucketIntervalMs).toInt() // 15
internal const val PssHistorySize = (PerfMonitorWindowSec * 1000L / PssBucketIntervalMs).toInt() // 15

data class PerfMonitorState(
    val fpsCurrent: Int = 0,
    val fpsMin: Int = 0,
    val fpsMax: Int = 0,
    val fpsAvg: Int = 0,
    val fpsHistory: List<Int> = emptyList(),
    val frameTimeCurrentMs: Float = 0f,
    val frameTimeMinMs: Float = 0f,
    val frameTimeMaxMs: Float = 0f,
    val frameTimeAvgMs: Float = 0f,
    val jankCount: Int = 0,
    val severeJankCount: Int = 0,
    val pssCurrentMb: Int = 0,
    val pssMinMb: Int = 0,
    val pssMaxMb: Int = 0,
    val pssAvgMb: Int = 0,
    val pssHistory: List<Int> = emptyList(),
    val targetFps: Int = 60,
    val frameBudgetMs: Float = 16.67f,
)

/** 帧记录：来自 JankStats.FrameData。用三个对齐的 ArrayDeque 而不是 data class 列表，避免对象分配开销。
 *  JankStats 在 API 24+ 通过内部 HandlerThread 派发 FrameMetrics 回调（非主线程），而统计协程在主线程读取，
 *  因此对底层 deque 的读写必须加锁，避免 ConcurrentModificationException。 */
private class FrameRingBuffer {
    private val lock = Any()
    private val startNanos = ArrayDeque<Long>(2048)
    private val durationNanos = ArrayDeque<Long>(2048)
    private val isJank = ArrayDeque<Boolean>(2048)

    fun addLast(start: Long, duration: Long, jank: Boolean) = synchronized(lock) {
        startNanos.addLast(start)
        durationNanos.addLast(duration)
        isJank.addLast(jank)
    }

    fun trimBefore(cutoff: Long) = synchronized(lock) {
        while (startNanos.isNotEmpty() && startNanos.first() < cutoff) {
            startNanos.removeFirst()
            durationNanos.removeFirst()
            isJank.removeFirst()
        }
    }

    /** 在锁内一次性拷贝三组对齐数据，保证三个数组长度一致且与同一时刻状态对应。 */
    fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(
            startNanos.toLongArray(),
            durationNanos.toLongArray(),
            isJank.toBooleanArray(),
        )
    }

    class Snapshot(val start: LongArray, val duration: LongArray, val jank: BooleanArray)
}

@Composable
fun rememberPerfMonitorState(): PerfMonitorState {
    val context = LocalContext.current
    val view = LocalView.current

    val (targetFps, frameBudgetMs) = remember {
        val refresh = runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            @Suppress("DEPRECATION")
            val display: Display? = wm.defaultDisplay
            display?.refreshRate ?: 60f
        }.getOrDefault(60f)
        val tf = refresh.roundToInt().coerceAtLeast(30)
        tf to (1000f / refresh)
    }
    val windowNs = remember { PerfMonitorWindowSec * 1_000_000_000L }
    val bucketNs = remember { FpsBucketIntervalMs * 1_000_000L }
    val trimCutoffNs = remember { (PerfMonitorWindowSec + 1) * 1_000_000_000L }

    var snapshot by remember {
        mutableStateOf(PerfMonitorState(targetFps = targetFps, frameBudgetMs = frameBudgetMs))
    }

    val frameBuf = remember { FrameRingBuffer() }
    val fpsBuckets = remember { ArrayDeque<Int>(FpsHistorySize + 2) }
    val pssBuckets = remember { ArrayDeque<Int>(PssHistorySize + 2) }

    // 接入 JankStats：API 24+ 上 FrameMetrics 回调由 JankStats 内部的 HandlerThread 派发（非主线程），
    // 与主线程统计协程并发访问 frameBuf，因此 FrameRingBuffer 内部用锁保护读写。
    DisposableEffect(view) {
        val window: Window? = context.findActivity()?.window
        val jankStats = window?.let { w ->
            JankStats.createAndTrack(w) { frameData ->
                frameBuf.trimBefore(frameData.frameStartNanos - trimCutoffNs)
                frameBuf.addLast(
                    start = frameData.frameStartNanos,
                    duration = frameData.frameDurationUiNanos,
                    jank = frameData.isJank,
                )
            }
        }?.also { it.isTrackingEnabled = true }

        onDispose {
            jankStats?.isTrackingEnabled = false
        }
    }

    // 统计协程：每 500ms 计算 FPS bucket、整窗口 stats 与 snapshot 刷新。
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(FpsBucketIntervalMs)

            val snap = frameBuf.snapshot()
            val startArr = snap.start
            // 必须用 snap 而非 frameBuf.size：size 检查与 snapshot 不原子，
            // 两次锁之间 JankStats 回调可能 trimBefore 清空 deque，导致 last() 崩溃
            if (startArr.size < 2) continue
            val durArr = snap.duration
            val jankArr = snap.jank
            val nowNs = startArr.last()
            val windowCutoff = nowNs - windowNs
            val bucketCutoff = nowNs - bucketNs

            // FPS bucket：最近 500ms 内的帧数。
            var bucketFrames = 0
            var i = startArr.size - 1
            while (i >= 0 && startArr[i] >= bucketCutoff) { bucketFrames++; i-- }
            val fpsBucket = (bucketFrames * 1000L / FpsBucketIntervalMs).toInt()
            if (fpsBuckets.size >= FpsHistorySize) fpsBuckets.removeFirst()
            fpsBuckets.addLast(fpsBucket)

            // 找到 15s 窗口起点。
            var startIdx = 0
            while (startIdx < startArr.size && startArr[startIdx] < windowCutoff) startIdx++
            if (startIdx >= startArr.size - 1) continue

            // 一次遍历同时算 frame interval (用于 FPS) 与 frame duration (用于 Frame Time) 与 jank。
            // jank: 信任 JankStats 的 isJank（库自适应设备刷新率，API 31+ 用 FrameTimeline 判定，最准）。
            // severe: Android Vitals 的 frozen frame 阈值 50ms，跟 JankStats 的 2× 判定区分开。
            var sumInterval = 0L
            var mnInterval = Long.MAX_VALUE
            var mxInterval = 0L
            var intervalCount = 0
            var sumDur = 0L
            var mnDur = Long.MAX_VALUE
            var mxDur = 0L
            var durCount = 0
            var jank = 0
            var severe = 0
            val frozenFrameNs = 50_000_000L

            for (j in startIdx until startArr.size) {
                if (j > startIdx) {
                    val interval = startArr[j] - startArr[j - 1]
                    if (interval in 1_000L..1_000_000_000L) {
                        sumInterval += interval
                        if (interval < mnInterval) mnInterval = interval
                        if (interval > mxInterval) mxInterval = interval
                        intervalCount++
                    }
                }
                val d = durArr[j]
                if (d in 1_000L..1_000_000_000L) {
                    sumDur += d
                    if (d < mnDur) mnDur = d
                    if (d > mxDur) mxDur = d
                    durCount++
                }
                if (jankArr[j]) jank++
                if (d > frozenFrameNs) severe++
            }
            if (intervalCount == 0 || durCount == 0) continue

            val avgIntervalNs = sumInterval / intervalCount
            val currentIntervalNs = startArr.last() - startArr[startArr.size - 2]

            val avgDurNs = sumDur / durCount
            val currentDurNs = durArr.last()

            val msCurrent = currentDurNs / 1_000_000f
            val msAvg = avgDurNs / 1_000_000f
            val msMin = mnDur / 1_000_000f
            val msMax = mxDur / 1_000_000f

            val fpsCurrent = if (currentIntervalNs > 0) (1_000_000_000.0 / currentIntervalNs).roundToInt() else 0
            val fpsAvg = if (avgIntervalNs > 0) (1_000_000_000.0 / avgIntervalNs).roundToInt() else 0
            val fpsMinVal = if (mxInterval > 0) (1_000_000_000.0 / mxInterval).roundToInt() else 0
            val fpsMaxVal = if (mnInterval > 0 && mnInterval != Long.MAX_VALUE)
                (1_000_000_000.0 / mnInterval).roundToInt() else 0

            val pssArr = pssBuckets.toIntArray()
            val pssCurrent = pssArr.lastOrNull() ?: 0
            val pssMin = pssArr.minOrNull() ?: 0
            val pssMax = pssArr.maxOrNull() ?: 0
            val pssAvg = if (pssArr.isNotEmpty()) pssArr.sum() / pssArr.size else 0

            snapshot = snapshot.copy(
                fpsCurrent = fpsCurrent,
                fpsMin = fpsMinVal,
                fpsMax = fpsMaxVal,
                fpsAvg = fpsAvg,
                fpsHistory = fpsBuckets.toList(),
                frameTimeCurrentMs = msCurrent,
                frameTimeMinMs = msMin,
                frameTimeMaxMs = msMax,
                frameTimeAvgMs = msAvg,
                jankCount = jank,
                severeJankCount = severe,
                pssCurrentMb = pssCurrent,
                pssMinMb = pssMin,
                pssMaxMb = pssMax,
                pssAvgMb = pssAvg,
                pssHistory = pssArr.toList(),
            )
        }
    }

    // PSS 协程：每 1s 在 IO 线程 Binder 调用 Debug.MemoryInfo。
    LaunchedEffect(Unit) {
        while (isActive) {
            val mb = withContext(Dispatchers.IO) {
                runCatching {
                    val info = Debug.MemoryInfo()
                    Debug.getMemoryInfo(info)
                    info.totalPss / 1024
                }.getOrDefault(0)
            }
            if (mb > 0) {
                if (pssBuckets.size >= PssHistorySize) pssBuckets.removeFirst()
                pssBuckets.addLast(mb)
            }
            delay(PssBucketIntervalMs)
        }
    }

    return snapshot
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun MonitorPopupPreview() {
    MyTvTheme {
        PerfMonitorPanel(
            state = PerfMonitorState(
                fpsCurrent = 58,
                fpsMin = 32,
                fpsMax = 60,
                fpsAvg = 56,
                fpsHistory = List(FpsHistorySize) { 50 + (it % 10) },
                frameTimeCurrentMs = 17.2f,
                frameTimeMinMs = 14.5f,
                frameTimeMaxMs = 48.1f,
                frameTimeAvgMs = 17.8f,
                jankCount = 12,
                severeJankCount = 3,
                pssCurrentMb = 412,
                pssMinMb = 320,
                pssMaxMb = 520,
                pssAvgMb = 410,
                pssHistory = List(PssHistorySize) { 350 + it * 10 },
            ),
        )
    }
}
