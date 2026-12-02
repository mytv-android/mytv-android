package com.github.mytv.android.ui.screensold.fusioncalibration

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Slider
import com.github.mytv.android.ui.material.popupable
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.player.portrait.portraitPaneVideoRect
import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionAlignStatus
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionAlignUnavailableReason
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionAudioSession
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionCalibrationMath
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionCalibrationState
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionWaveform
import com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.PaneLayoutState
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.designsystem.Icon.Filled
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.max

/** 波形约每 50 ms 取一次（只触发重绘） */
private const val WAVEFORM_POLL_MS = 50L

/** 竖屏 −/＋ 按住多久开始连发、连发间隔 */
private const val HOLD_REPEAT_DELAY_MS = 400L
private const val HOLD_REPEAT_INTERVAL_MS = 80L

/**
 * 融合频道校准页（播放页里的整页层）：预览窗是播放页的视频容器挪进来的（[fusionCalibrationPreview]），
 * 这里画顶栏、窗口标签、对照窗（声音一路临时出画面）、两条声音波形、偏移和按钮。
 * 不画页面底色：底下就是主题背景（与频道页同底），视频容器挪走后自然露出来；预览窗所在的区域也不能盖，
 * 否则 SurfaceView 的画面被挡住。电视按键全由本页根节点处理（行 / 按钮序号是页内状态，同设计稿）。
 */
@Composable
fun FusionCalibrationScreen(
    mainContentState: MainContentState,
    isPortrait: Boolean,
    isPortraitPanes: Boolean,
    paneLayoutState: PaneLayoutState,
) {
    val calibration = mainContentState.fusionCalibration ?: return
    val session = mainContentState.fusionSession

    // 声音会话可能被重建（画面一路出错换线、重载）：换了就重新挂上，当前偏移、进行中的自动对齐跟过去
    DisposableEffect(calibration, session) {
        session?.let { calibration.attach(it) }
        onDispose { session?.let { calibration.detach(it) } }
    }
    // 关页时摘掉对照窗：声音一路关回视频轨
    DisposableEffect(session) {
        onDispose { session?.hideAudioVideo() }
    }

    val waveform = remember(calibration) { CalibWaveformHolder() }
    LaunchedEffect(session) {
        if (session == null) {
            waveform.clear()
            return@LaunchedEffect
        }
        while (true) {
            waveform.update(session.waveformSnapshot())
            delay(WAVEFORM_POLL_MS)
        }
    }

    val onBack: () -> Unit = { mainContentState.backFromFusionCalibration() }
    val onSave: () -> Unit = { mainContentState.saveFusionCalibration() }
    val onSwap: () -> Unit = { mainContentState.swapFusionCalibrationAudio() }
    val onAuto: () -> Unit = { calibration.startAutoAlign() }

    val unavailable = (session?.alignStatus as? FusionAlignStatus.Unavailable)?.reason
    val audioState = session?.audioState
    // 声音源只有音轨（广播）：对照窗没有画面，提示改看波形和口型
    val isRadio = audioState != null &&
        audioState.metadata.audioTracks.isNotEmpty() &&
        audioState.metadata.videoTracks.isEmpty()
    val ui = CalibUiModel(
        calibration = calibration,
        session = session,
        isRadio = isRadio,
        unavailable = unavailable,
        hint = calibHint(
            calibration,
            unavailable,
            isRadio,
            portrait = isPortrait,
            offsetTooLarge = session?.offsetTooLarge == true,
        ),
        waveform = waveform,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // 挡住底下播放页的触摸（竖屏面板、画面手势）
            .clickableNoIndication(onClick = {}),
    ) {
        if (isPortrait) {
            PortraitCalibration(
                ui = ui,
                isPortraitPanes = isPortraitPanes,
                paneLayoutState = paneLayoutState,
                widthDp = maxWidth.value,
                heightDp = maxHeight.value,
                onBack = onBack,
                onSave = onSave,
                onSwap = onSwap,
                onAuto = onAuto,
            )
        } else {
            TvCalibration(
                ui = ui,
                widthDp = maxWidth.value,
                heightDp = maxHeight.value,
                onBack = onBack,
                onSave = onSave,
                onSwap = onSwap,
                onAuto = onAuto,
            )
        }
    }
}

/**
 * 页面根节点：压进弹层焦点栈（关页时焦点回到播放页），返回键在抬起时处理。
 * 同播放页根节点：返回键「按下」会被当成焦点退出，在这里先吃掉。
 */
private fun Modifier.calibPageRoot(onBack: () -> Unit): Modifier = this
    .fillMaxSize()
    .onPreviewKeyEvent { it.key == Key.Back && it.type == KeyEventType.KeyDown }
    .popupable()
    .backHandler(onBack)

/** 两种布局共用的数据，免得每个子组件都去读一遍 */
@Stable
private class CalibUiModel(
    val calibration: FusionCalibrationState,
    val session: FusionAudioSession?,
    val isRadio: Boolean,
    val unavailable: FusionAlignUnavailableReason?,
    val hint: String,
    val waveform: CalibWaveformHolder,
) {
    val fusion: ChannelFusion get() = calibration.fusion
}

/** 波形快照：数组不进快照系统，只用 [tick] 触发重绘；取不到的原因很少变，单独做状态 */
@Stable
private class CalibWaveformHolder {
    var tick by mutableIntStateOf(0)
        private set
    var video: FloatArray? = null
        private set
    var audio: FloatArray? = null
        private set
    var videoUnavailable by mutableStateOf<FusionAlignUnavailableReason?>(null)
        private set
    var audioUnavailable by mutableStateOf<FusionAlignUnavailableReason?>(null)
        private set

    fun update(snapshot: FusionWaveform) {
        video = snapshot.video
        audio = snapshot.audio
        videoUnavailable = snapshot.videoUnavailable
        audioUnavailable = snapshot.audioUnavailable
        tick++
    }

    fun clear() {
        video = null
        audio = null
        tick++
    }
}

@Composable
private fun calibHint(
    calibration: FusionCalibrationState,
    unavailable: FusionAlignUnavailableReason?,
    isRadio: Boolean,
    portrait: Boolean,
    offsetTooLarge: Boolean,
): String {
    val result = calibration.autoResult
    return when {
        // 这个偏移要停的那一路缓冲放不下：比对齐提示要紧，先说
        offsetTooLarge -> stringResource(R.string.ui_fusion_calib_hint_offset_too_large)
        unavailable != null -> unavailableHint(unavailable)
        calibration.autoRunning -> stringResource(R.string.ui_fusion_calib_hint_running)
        result is FusionAlignStatus.Found -> stringResource(
            R.string.ui_fusion_calib_hint_found,
            String.format(Locale.US, "%.2f", result.similarity),
        )
        result is FusionAlignStatus.NotFound -> stringResource(R.string.ui_fusion_calib_hint_not_found)
        result is FusionAlignStatus.Unavailable -> unavailableHint(result.reason)
        isRadio -> stringResource(R.string.ui_fusion_calib_hint_radio)
        portrait -> stringResource(R.string.ui_fusion_calib_hint_portrait)
        else -> stringResource(R.string.ui_fusion_calib_hint_default)
    }
}

@Composable
private fun unavailableHint(reason: FusionAlignUnavailableReason): String = stringResource(
    when (reason) {
        FusionAlignUnavailableReason.VIDEO_CORE_NO_PCM -> R.string.ui_fusion_calib_unavailable_video_core
        FusionAlignUnavailableReason.VIDEO_SILENT -> R.string.ui_fusion_calib_unavailable_video_silent
        FusionAlignUnavailableReason.AUDIO_CORE_NO_PCM -> R.string.ui_fusion_calib_unavailable_audio_core
        FusionAlignUnavailableReason.ORIGINAL_AUDIO -> R.string.ui_fusion_calib_unavailable_original_audio
    },
)

@Composable
private fun waveUnavailableText(reason: FusionAlignUnavailableReason?): String? = when (reason) {
    null -> null
    FusionAlignUnavailableReason.VIDEO_CORE_NO_PCM,
    FusionAlignUnavailableReason.AUDIO_CORE_NO_PCM,
    -> stringResource(R.string.ui_fusion_calib_wave_core_no_pcm)
    FusionAlignUnavailableReason.VIDEO_SILENT -> stringResource(R.string.ui_fusion_calib_wave_video_silent)
    FusionAlignUnavailableReason.ORIGINAL_AUDIO -> stringResource(R.string.ui_fusion_calib_wave_original_audio)
}

@Composable
private fun subtitleText(fusion: ChannelFusion): String = stringResource(
    R.string.ui_fusion_calib_subtitle,
    fusion.video.channel.name,
    fusion.audio.channel.name,
)

@Composable
private fun offsetValueText(offsetMs: Int): String =
    stringResource(R.string.ui_fusion_calib_offset_value, FusionCalibrationMath.signedSeconds(offsetMs))

@Composable
private fun offsetMeaningText(offsetMs: Int): String = stringResource(
    when (FusionCalibrationMath.direction(offsetMs)) {
        FusionCalibrationMath.Direction.LATER -> R.string.ui_fusion_calib_offset_later
        FusionCalibrationMath.Direction.EARLIER -> R.string.ui_fusion_calib_offset_earlier
        FusionCalibrationMath.Direction.NONE -> R.string.ui_fusion_calib_offset_none
    },
)

// ───────────────────────── 电视 ─────────────────────────

/** 电视按住 ◀ / ▶ 的连发计数 */
private class HoldCounter {
    var repeat = 0
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvCalibration(
    ui: CalibUiModel,
    widthDp: Float,
    heightDp: Float,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onSwap: () -> Unit,
    onAuto: () -> Unit,
) {
    val calibration = ui.calibration
    val density = LocalDensity.current.density
    val geometry = remember(widthDp, heightDp) { FusionCalibrationGeometry.tv(widthDp, heightDp) }
    val autoEnabled = ui.unavailable == null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    // 焦点在页内：0 = 偏移，1 = 按钮行（按钮序号 0 保存、1 换声音、2 自动对齐）
    var row by remember(calibration) { mutableIntStateOf(0) }
    var button by remember(calibration) { mutableIntStateOf(0) }
    val hold = remember { HoldCounter() }

    fun press(index: Int) {
        when (index) {
            0 -> onSave()
            1 -> onSwap()
            2 -> if (autoEnabled) onAuto()
        }
    }

    // sign：-1 = 遥控器左键，1 = 右键
    fun horizontal(sign: Int, repeat: Int) {
        if (row == 0) {
            calibration.adjustBy(sign * FusionCalibrationMath.holdStepMs(repeat))
        } else {
            // 按钮行跟着界面方向走：从右到左时左键往序号大的方向
            val step = if (rtl) -sign else sign
            button = (button + step).coerceIn(0, 2)
        }
    }

    Box(
        modifier = Modifier
            .calibPageRoot(onBack)
            .handleKeyEvents(
                onUp = { row = 0 },
                onDown = { row = 1 },
                onLeft = { horizontal(-1, 0) },
                onRight = { horizontal(1, 0) },
                onLongPressStartLeft = {
                    hold.repeat = 0
                    horizontal(-1, 0)
                },
                onContinuousLongLeft = { horizontal(-1, ++hold.repeat) },
                onLongPressStartRight = {
                    hold.repeat = 0
                    horizontal(1, 0)
                },
                onContinuousLongRight = { horizontal(1, ++hold.repeat) },
                onSelect = { if (row == 0) row = 1 else press(button) },
                enableTouch = false,
            ),
    ) {
        val pageWidth = widthDp
        // 顶栏：标题 + 画面 / 声音两路台名，同频道页顶栏
        Row(
            modifier = Modifier
                .calibPlace(
                    CalibRect(0f, FusionCalibrationGeometry.TV_HEADER_TOP, pageWidth, FusionCalibrationGeometry.TV_HEADER_HEIGHT)
                        .toPx(density),
                )
                .padding(horizontal = geometry.sidePadding.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    if (calibration.isNew) R.string.ui_fusion_calib_title_new else R.string.ui_fusion_calib_title_saved,
                ),
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = subtitleText(ui.fusion),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        PreviewLabel(modifier = Modifier.calibPlace(geometry.preview.toPx(density)))

        CompareWindow(
            ui = ui,
            modifier = Modifier.calibPlace(geometry.compare.toPx(density)),
            shape = RoundedCornerShape(12.dp),
        )

        Column(
            modifier = Modifier.calibPlace(
                CalibRect(
                    x = geometry.sidePadding,
                    y = geometry.wavesTop,
                    width = pageWidth - geometry.sidePadding * 2,
                    height = max(heightDp - geometry.wavesTop, 0f),
                ).toPx(density),
            ),
        ) {
            CalibWaves(ui = ui, labelWidth = 88.dp)
            Spacer(Modifier.height(FusionCalibrationGeometry.WAVES_GAP.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvOffsetPill(
                    offsetMs = calibration.offsetMs,
                    focused = row == 0,
                    onStep = { sign ->
                        row = 0
                        calibration.adjustBy(sign * FusionCalibrationMath.holdStepMs(0))
                    },
                )
                Text(
                    text = ui.hint,
                    modifier = Modifier.widthIn(max = 420.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvCalibButton(
                    title = stringResource(
                        if (calibration.isNew) R.string.ui_fusion_calib_save_new else R.string.ui_fusion_calib_save_offset,
                    ),
                    icon = Filled.Check,
                    focused = row == 1 && button == 0,
                    enabled = true,
                    onClick = {
                        row = 1
                        button = 0
                        press(0)
                    },
                )
                TvCalibButton(
                    title = stringResource(
                        if (calibration.isNew) R.string.ui_fusion_calib_swap_new else R.string.ui_fusion_calib_swap_saved,
                    ),
                    icon = Filled.SwapVert,
                    focused = row == 1 && button == 1,
                    enabled = true,
                    onClick = {
                        row = 1
                        button = 1
                        press(1)
                    },
                )
                TvCalibButton(
                    title = stringResource(
                        if (calibration.autoRunning) R.string.ui_fusion_calib_auto_running else R.string.ui_fusion_calib_auto,
                    ),
                    icon = Filled.SyncAlt,
                    focused = row == 1 && button == 2,
                    enabled = autoEnabled,
                    onClick = {
                        row = 1
                        button = 2
                        press(2)
                    },
                )
            }
        }
    }
}

/** 偏移胶囊：◀ 数值 ▶。颜色取页面卡片 / 焦点令牌（同页面按钮）；箭头方向固定，不随从右到左翻转 */
@Composable
private fun TvOffsetPill(
    offsetMs: Int,
    focused: Boolean,
    onStep: (sign: Int) -> Unit,
) {
    val tokens = LocalDynamicCinemaTokens.current
    val container = if (focused) tokens.focus.container else tokens.pageCard
    val content = if (focused) tokens.focus.content else MaterialTheme.colorScheme.onSurface
    val border = tokens.focus.borderStroke.takeIf { focused }
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Ltr,
        LocalContentColor provides content,
    ) {
        Row(
            modifier = Modifier
                .height(60.dp)
                .widthIn(min = 330.dp)
                .clip(tokens.shapes.pill)
                .background(container)
                .then(if (border != null) Modifier.border(border, tokens.shapes.pill) else Modifier)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickableNoIndication(onClick = { onStep(-1) }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Filled.ChevronLeft, contentDescription = null, modifier = Modifier.size(24.dp).alpha(0.78f))
            }
            Column(
                modifier = Modifier.padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = offsetValueText(offsetMs),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
                Text(
                    text = offsetMeaningText(offsetMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = content.copy(alpha = 0.76f),
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickableNoIndication(onClick = { onStep(1) }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(24.dp).alpha(0.78f))
            }
        }
    }
}

/** 校准页按钮：页面按钮的外观（卡片底、焦点反色、胶囊形），焦点由页内状态给；不能用时半透明 */
@Composable
private fun TvCalibButton(
    title: String,
    icon: ImageVector,
    focused: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalDynamicCinemaTokens.current
    val container = if (focused) tokens.focus.container else tokens.pageCard
    val content = if (focused) tokens.focus.content else MaterialTheme.colorScheme.onSurface
    val border = tokens.focus.borderStroke.takeIf { focused }
    CompositionLocalProvider(LocalContentColor provides content) {
        Row(
            modifier = Modifier
                .alpha(if (enabled) 1f else 0.42f)
                .height(44.dp)
                .clip(tokens.shapes.pill)
                .background(container)
                .then(if (border != null) Modifier.border(border, tokens.shapes.pill) else Modifier)
                .clickableNoIndication(onClick = onClick)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text = title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

// ───────────────────────── 竖屏 ─────────────────────────

@Composable
private fun PortraitCalibration(
    ui: CalibUiModel,
    isPortraitPanes: Boolean,
    paneLayoutState: PaneLayoutState,
    widthDp: Float,
    heightDp: Float,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onSwap: () -> Unit,
    onAuto: () -> Unit,
) {
    val calibration = ui.calibration
    val densityScope = LocalDensity.current
    val density = densityScope.density
    val topInset = WindowInsets.safeDrawing.getTop(densityScope) / density
    val bottomInset = WindowInsets.safeDrawing.getBottom(densityScope) / density

    // 大屏分栏：预览窗留在第一栏原处，校准页其余部分排在第二栏
    val widthPx = (widthDp * density).toInt()
    val heightPx = (heightDp * density).toInt()
    val paneBounds = if (isPortraitPanes) paneLayoutState.bounds(widthPx, heightPx) else null
    val region = paneBounds?.second?.let {
        CalibRect(it.left / density, it.top / density, it.width / density, it.height / density)
    } ?: CalibRect(0f, 0f, widthDp, heightDp)
    // 这一栏顶边、底边压在安全区里的高度
    val regionTopInset = max(topInset - region.y, 0f)
    val regionBottomInset = max(region.bottom - (heightDp - bottomInset), 0f)
    val local = FusionCalibrationGeometry.portrait(
        width = region.width,
        height = region.height,
        topInset = regionTopInset,
        bottomInset = regionBottomInset,
        previewInline = !isPortraitPanes,
    )
    val previewPx: IntRect? = if (isPortraitPanes) {
        portraitPaneVideoRect(paneLayoutState.split, paneBounds, widthPx)
    } else {
        local.preview?.shifted(region)?.toPx(density)
    }
    val compare = local.compare.shifted(region)
    val lowerTop = region.y + local.lowerTop
    val lowerBottom = region.bottom - regionBottomInset

    Box(modifier = Modifier.calibPageRoot(onBack)) {
        Row(
            modifier = Modifier
                .calibPlace(
                    CalibRect(region.x, region.y + local.barTop, region.width, FusionCalibrationGeometry.PORTRAIT_BAR)
                        .toPx(density),
                )
                .padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PortraitIconButton(
                imageVector = Filled.ArrowBack,
                contentDescription = stringResource(R.string.ui_return),
                onClick = onBack,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
            ) {
                Text(
                    text = stringResource(
                        if (calibration.isNew) R.string.ui_fusion_calib_title_new_short else R.string.ui_fusion_calib_title_saved,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleText(ui.fusion),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (previewPx != null) {
            PreviewLabel(modifier = Modifier.calibPlace(previewPx))
        }

        CompareWindow(
            ui = ui,
            modifier = Modifier.calibPlace(compare.toPx(density)),
            shape = RoundedCornerShape(0.dp),
        )

        Column(
            modifier = Modifier
                .calibPlace(
                    CalibRect(
                        x = region.x,
                        y = lowerTop,
                        width = region.width,
                        height = max(lowerBottom - lowerTop, 0f),
                    ).toPx(density),
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            CalibWaves(ui = ui, labelWidth = 72.dp)
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = offsetValueText(calibration.offsetMs),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = offsetMeaningText(calibration.offsetMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    text = ui.hint,
                    modifier = Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            PortraitAdjustRow(calibration = calibration)
            PortraitButtons(
                calibration = calibration,
                autoEnabled = ui.unavailable == null,
                onSave = onSave,
                onSwap = onSwap,
                onAuto = onAuto,
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun CalibRect.shifted(region: CalibRect): CalibRect = copy(x = x + region.x, y = y + region.y)

/** −、滑块、＋：−/＋ 每次 0.1 秒，按住加速（同电视）；滑块粗调，落到 0.1 秒的整数倍 */
@Composable
private fun PortraitAdjustRow(calibration: FusionCalibrationState) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PortraitStepButton(text = "−") { repeat ->
                calibration.adjustBy(-FusionCalibrationMath.holdStepMs(repeat))
            }
            Slider(
                first = -FusionCalibrationState.MAX_OFFSET_MS.toFloat(),
                current = calibration.offsetMs.toFloat(),
                last = FusionCalibrationState.MAX_OFFSET_MS.toFloat(),
                modifier = Modifier.weight(1f),
                onProcessUpdate = { calibration.setManual(FusionCalibrationMath.snapToTenth(it)) },
            )
            PortraitStepButton(text = "＋") { repeat ->
                calibration.adjustBy(FusionCalibrationMath.holdStepMs(repeat))
            }
        }
    }
}

/** 48dp 圆形按钮（竖屏图标按钮的外观），按下立即走一步，按住 0.4 秒后连发 */
@Composable
private fun PortraitStepButton(text: String, onStep: (repeat: Int) -> Unit) {
    val currentOnStep by rememberUpdatedState(onStep)
    PortraitPressable(
        modifier = Modifier
            .size(48.dp)
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        // Initial 阶段只看不吃：按压涟漪、形变照常由 PortraitPressable 处理
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        currentOnStep(0)
                        val job = launch {
                            delay(HOLD_REPEAT_DELAY_MS)
                            var repeat = 1
                            while (isActive) {
                                currentOnStep(repeat++)
                                delay(HOLD_REPEAT_INTERVAL_MS)
                            }
                        }
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                        job.cancel()
                    }
                }
            },
        corners = Corners.all(24.dp),
        pressedCorners = Corners.all(12.dp),
        color = portraitContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        onClick = {},
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** 自动对齐 / 换声音 / 保存（主按钮），三个等宽 */
@Composable
private fun PortraitButtons(
    calibration: FusionCalibrationState,
    autoEnabled: Boolean,
    onSave: () -> Unit,
    onSwap: () -> Unit,
    onAuto: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PortraitCalibButton(
            modifier = Modifier
                .weight(1f)
                .alpha(if (autoEnabled) 1f else 0.42f),
            title = stringResource(
                if (calibration.autoRunning) R.string.ui_fusion_calib_auto_running_short else R.string.ui_fusion_calib_auto,
            ),
            color = portraitContainerColor(),
            contentColor = colors.onSurface,
            onClick = { if (autoEnabled) onAuto() },
        )
        PortraitCalibButton(
            modifier = Modifier.weight(1f),
            title = stringResource(
                if (calibration.isNew) R.string.ui_fusion_calib_swap_new else R.string.ui_fusion_calib_swap_saved,
            ),
            color = portraitContainerColor(),
            contentColor = colors.onSurface,
            onClick = onSwap,
        )
        PortraitCalibButton(
            modifier = Modifier.weight(1f),
            title = stringResource(
                if (calibration.isNew) R.string.ui_fusion_calib_save_new else R.string.ui_fusion_calib_save_offset,
            ),
            color = colors.primary,
            contentColor = colors.onPrimary,
            onClick = onSave,
        )
    }
}

@Composable
private fun PortraitCalibButton(
    modifier: Modifier,
    title: String,
    color: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    PortraitPressable(
        modifier = modifier.height(48.dp),
        corners = Corners.all(24.dp),
        pressedCorners = Corners.all(12.dp),
        color = color,
        contentColor = contentColor,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ───────────────────────── 共用 ─────────────────────────

/** 预览窗左下角的标签（预览窗本身是挪进来的播放器画面） */
@Composable
private fun PreviewLabel(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier = modifier) {
        WindowLabel(
            modifier = Modifier.align(Alignment.BottomStart),
            tag = stringResource(R.string.ui_fusion_calib_preview_tag),
            text = stringResource(R.string.ui_fusion_calib_preview_label),
            tagColor = colors.primary,
            onTagColor = colors.onPrimary,
        )
    }
}

/** 窗口标签：小胶囊压在画面角上，不铺整窗 */
@Composable
private fun WindowLabel(
    modifier: Modifier,
    tag: String,
    text: String,
    tagColor: Color,
    onTagColor: Color,
) {
    Row(
        modifier = modifier
            .padding(8.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(start = 3.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(tagColor)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = tag, style = MaterialTheme.typography.labelSmall, color = onTagColor, maxLines = 1)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 对照窗：声音一路自己的画面（只有 Media3 能临时打开视频轨），和耳朵里的声音天然同步。
 * 低性能设备不开；广播、别的内核、退回原声时放台标占位和原因。
 */
@Composable
private fun CompareWindow(
    ui: CalibUiModel,
    modifier: Modifier,
    shape: Shape,
) {
    val session = ui.session
    val audioState = session?.audioState
    val lowPerformance = DevicePerformance.isLowPerformance
    val media3 = audioState?.instance is Media3VideoPlayer
    val audioName = ui.fusion.audio.channel.name
    val colors = MaterialTheme.colorScheme

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (!lowPerformance && session != null && audioState != null && media3) {
                val ratio = audioState.aspectRatio.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
                AndroidView(
                    factory = { TextureView(it) },
                    // 读 session.audioState：声音一路换线路、换播放器实例后重新挂上同一个 TextureView
                    update = { view ->
                        if (session.audioState?.instance is Media3VideoPlayer) session.showAudioVideo(view)
                    },
                    modifier = Modifier.aspectRatio(ratio),
                )
            }

            val placeholder: Pair<String, String?>? = when {
                lowPerformance -> stringResource(R.string.ui_fusion_calib_compare_low_performance) to
                    stringResource(R.string.ui_fusion_calib_compare_hint)
                session?.originalAudio == true -> stringResource(R.string.ui_fusion_calib_compare_original_audio) to null
                session == null || audioState == null -> stringResource(R.string.ui_fusion_calib_compare_loading) to null
                !media3 -> stringResource(R.string.ui_fusion_calib_compare_no_video, audioName) to
                    stringResource(R.string.ui_fusion_calib_compare_hint)
                ui.isRadio -> stringResource(R.string.ui_fusion_calib_compare_radio, audioName) to
                    stringResource(R.string.ui_fusion_calib_compare_hint)
                else -> null
            }
            if (placeholder != null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.surfaceContainerHigh)
                        .padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ChannelLogo(
                        channelProvider = { ui.fusion.audio.channel },
                        modifier = Modifier.width(96.dp),
                    )
                    Text(
                        text = placeholder.first,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    placeholder.second?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                        )
                    }
                }
            }
        }

        WindowLabel(
            modifier = Modifier.align(Alignment.BottomStart),
            tag = stringResource(R.string.ui_fusion_calib_compare_tag),
            text = stringResource(
                if (ui.isRadio || !media3) R.string.ui_fusion_calib_compare_label_audio else R.string.ui_fusion_calib_compare_label,
            ),
            tagColor = colors.tertiary,
            onTagColor = colors.onTertiary,
        )
    }
}

/** 两条波形：上 = 画面源原声，下 = 声音源；各按自己的最大值归一化，取不到的那条写原因 */
@Composable
private fun CalibWaves(ui: CalibUiModel, labelWidth: Dp) {
    val colors = MaterialTheme.colorScheme
    val holder = ui.waveform
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WaveRow(
            label = stringResource(R.string.ui_fusion_calib_wave_video),
            labelWidth = labelWidth,
            unavailable = waveUnavailableText(holder.videoUnavailable),
            color = colors.primary,
            holder = holder,
            samples = { holder.video },
        )
        WaveRow(
            label = stringResource(R.string.ui_fusion_calib_wave_audio),
            labelWidth = labelWidth,
            unavailable = waveUnavailableText(holder.audioUnavailable),
            color = colors.tertiary,
            holder = holder,
            samples = { holder.audio },
        )
    }
}

@Composable
private fun WaveRow(
    label: String,
    labelWidth: Dp,
    unavailable: String?,
    color: Color,
    holder: CalibWaveformHolder,
    samples: () -> FloatArray?,
) {
    val trackColor = LocalDynamicCinemaTokens.current.pageCard
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(labelWidth),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(trackColor)
                .drawBehind {
                    // 只在绘制阶段读 tick：每次取样只重绘这一条，不重组
                    holder.tick
                    if (unavailable != null) return@drawBehind
                    val data = samples() ?: return@drawBehind
                    var peak = 0f
                    for (value in data) if (!value.isNaN() && value > peak) peak = value
                    if (peak <= 0f || data.isEmpty()) return@drawBehind
                    val step = size.width / data.size
                    val middle = size.height / 2
                    val half = size.height / 2 * 0.9f
                    val stroke = max(step, 1f)
                    for (i in data.indices) {
                        val value = data[i]
                        // 没有数据的点（NaN）断开不画
                        if (value.isNaN() || value <= 0f) continue
                        val amplitude = value / peak * half
                        val x = i * step + step / 2
                        drawLine(color, Offset(x, middle - amplitude), Offset(x, middle + amplitude), strokeWidth = stroke)
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            if (unavailable != null) {
                Text(
                    text = unavailable,
                    modifier = Modifier.padding(horizontal = 10.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
