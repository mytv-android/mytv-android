package com.github.mytv.android.ui.screen.components

import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.github.mytv.core.data.utils.Globals
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.Button
import com.github.mytv.android.ui.utils.DevicePerformance
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.request.maxBitmapSize
import coil3.size.Size
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.screen.settings.categories.loadBitmapFromModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.HandlePredictiveBack
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.predictiveBackLayer
import com.github.mytv.android.ui.utils.rememberPredictiveBackVisuals
import com.github.mytv.android.ui.utils.isPortraitLayout
import kotlin.math.pow
import kotlin.math.roundToInt
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.github.mytv.core.designsystem.Icon.Filled
@Composable
fun AppScreen(
    modifier: Modifier = Modifier,
    focusRequesterProvider:  () -> FocusRequester = { FocusRequester() },
    header: @Composable (() -> Unit)? = null,
    headerExtra: @Composable (() -> Unit)? = null,
    canBack: Boolean = false,
    enableTopBarHidden: Boolean = false,
    onBackPressed: () -> Unit = {},
    content: @Composable BoxScope.(updateTopBarVisibility: (Boolean) -> Unit) -> Unit,
) {
    val density = LocalDensity.current
    var isTopBarVisible by remember { mutableStateOf(true) }
    var topBarHeightPx by rememberSaveable {
        mutableIntStateOf(with(density) { 64.dp.toPx().roundToInt() })
    }
    // 用 remember 锁定 provider 调用结果：
    // - 默认 lambda `{ FocusRequester() }` 每次重组都新建 FocusRequester，引起焦点系统反复重建
    // - 外部显式传入的 lambda（如 `{ prevFieldFocus }`）虽返回同一对象但 lambda 本身每次新建，破坏下游稳定性
    // 这里强制只调用一次 provider，下游拿到的 provider 引用与返回值都稳定。
    val resolvedFocusRequester = remember { focusRequesterProvider() }
    val stableFocusRequesterProvider = remember(resolvedFocusRequester) { { resolvedFocusRequester } }
    // tween() 默认 300ms 会让进入屏幕时 topBar 长时间在动，收紧到 150ms。
    val lowPerf = DevicePerformance.isLowPerformance
    val topBarYOffsetPx by animateIntAsState(
        targetValue = if (isTopBarVisible) 0 else -topBarHeightPx,
        animationSpec = if (lowPerf) snap() else tween(durationMillis = 150),
        label = "",
    )
    val contentPaddingPx by animateIntAsState(
        targetValue = if (isTopBarVisible) topBarHeightPx else 0,
        animationSpec = if (lowPerf) snap() else tween(durationMillis = 150),
        label = "",
    )

    // 页面级预测性返回：手势跟手位移缩小，提交后执行页面自己的返回动作。
    // 无手势来源（TV 遥控器/三键导航）时不产生进度事件，等同普通返回，零视觉开销。
    val predictiveBack = rememberPredictiveBackVisuals()
    HandlePredictiveBack(predictiveBack) { onBackPressed() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .predictiveBackLayer(predictiveBack),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
            AppThemeWrapper(pageBackground = true) {
                if (enableTopBarHidden) {
                    Box(
                        modifier = Modifier.offset { IntOffset(x = 0, y = topBarYOffsetPx) },
                    ) {
                        AppScaffoldTopBar(
                            modifier = Modifier
                                .height(64.dp)
                                .onSizeChanged { topBarHeightPx = it.height },
                            focusRequesterProvider = stableFocusRequesterProvider,
                            header = header,
                            headerExtra = headerExtra,
                            canBack = canBack,
                            onBackPressed = onBackPressed,
                        )
                    }
                    Box(
                        modifier = modifier
                            .offset { IntOffset(x = 0, y = contentPaddingPx) }
                            // 内容随顶栏下移多少，底部就收起多少：否则列表视口比屏幕多出顶栏的高度，
                            // 滚到底部时最后一项会被屏幕底边切掉（收藏、全部频道的竖屏列表实测）
                            .padding(bottom = with(density) { contentPaddingPx.toDp() }),
                    ) {
                        content { isTopBarVisible = it }
                    }
                } else {
                    Column {
                        AppScaffoldTopBar(
                            modifier = Modifier.height(64.dp),
                            focusRequesterProvider = stableFocusRequesterProvider,
                            header = header,
                            headerExtra = headerExtra,
                            canBack = canBack,
                            onBackPressed = onBackPressed,
                        )

                        Box(modifier = modifier) {
                            content { }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppScaffoldTopBar(
    modifier: Modifier = Modifier,
    focusRequesterProvider:  () -> FocusRequester = { FocusRequester() },
    header: @Composable (() -> Unit)? = null,
    headerExtra: @Composable (() -> Unit)? = null,
    canBack: Boolean = false,
    onBackPressed: () -> Unit = {},
) {
    if (isPortraitLayout()) {
        PortraitSmallTopBar(
            modifier = modifier,
            header = header,
            headerExtra = headerExtra,
            canBack = canBack,
            onBackPressed = onBackPressed,
        )
        return
    }
    val childPadding = rememberChildPadding()
    val focusRequester = focusRequesterProvider()
    if (header != null || headerExtra != null) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(childPadding.copy(bottom = 0.dp).paddingValues),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canBack) {
                    AppScaffoldHeaderBtn(
                        modifier = Modifier.focusOnLaunched()
                            .focusRequester(focusRequester),
                        title = stringResource(R.string.ui_return),
                        imageVector = Filled.ArrowBack,
                        onSelect = onBackPressed
                    )
                }

                CompositionLocalProvider(
                    LocalTextStyle provides MaterialTheme.typography.titleLargeEmphasized
                ) { header?.let { nnHeader -> nnHeader() } }
            }
            Box { headerExtra?.let { nnHeaderExtra -> nnHeaderExtra() } }
        }
    }
}

@Composable
private fun PortraitSmallTopBar(
    modifier: Modifier,
    header: @Composable (() -> Unit)?,
    headerExtra: @Composable (() -> Unit)?,
    canBack: Boolean,
    onBackPressed: () -> Unit,
) {
    if (header == null && headerExtra == null) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canBack) {
            PortraitIconButton(
                imageVector = Filled.ArrowBack,
                contentDescription = stringResource(R.string.ui_return),
                onClick = onBackPressed,
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(start = if (canBack) 4.dp else 12.dp, end = 4.dp),
        ) {
            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.titleLarge,
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) { header?.invoke() }
        }
        headerExtra?.invoke()
    }
}

@Composable
fun AppScaffoldHeaderBtn(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector,
    loading: Boolean = false,
    onSelect: () -> Unit = {},
) {
    fun selectIfReady() {
        if (!loading) onSelect()
    }

    // 竖屏顶栏的操作按小应用栏规格画成图标按钮，标题文字当无障碍描述
    if (isPortraitLayout()) {
        if (loading) {
            Box(modifier = modifier.size(48.dp), contentAlignment = Alignment.Center) {
                ProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            PortraitIconButton(
                modifier = modifier,
                imageVector = imageVector,
                contentDescription = title,
                onClick = ::selectIfReady,
            )
        }
        return
    }

    Button(
        modifier = modifier.handleKeyEvents(
            onKeyTap = mapOf(
                KeyEvent.KEYCODE_DPAD_CENTER to ::selectIfReady,
                KeyEvent.KEYCODE_ENTER to ::selectIfReady,
                KeyEvent.KEYCODE_NUMPAD_ENTER to ::selectIfReady,
            ),
        ),
        // 静止 card 72%，聚焦走焦点令牌（反色），不再借 primary
        contentColor = MaterialTheme.colorScheme.onSurface,
        onClick = ::selectIfReady,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                ProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(
                    imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }

            Text(title)
        }
    }
}

/**
 * 页面标题面包屑：整串按 " / " 拆开，前面的层级用次要色常规字重，当前页用当前标题样式（顶栏为 titleLargeEmphasized）。
 * 用法：header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_theme)}") }
 */
@Composable
fun BreadcrumbTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    val parentColor = MaterialTheme.colorScheme.onSurfaceVariant
    val separatorIndex = text.lastIndexOf(BREADCRUMB_SEPARATOR)
    Text(
        text = buildAnnotatedString {
            if (separatorIndex >= 0) {
                withStyle(SpanStyle(color = parentColor, fontWeight = FontWeight.Normal)) {
                    append(text.substring(0, separatorIndex + BREADCRUMB_SEPARATOR.length))
                }
                append(text.substring(separatorIndex + BREADCRUMB_SEPARATOR.length))
            } else {
                append(text)
            }
        },
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private const val BREADCRUMB_SEPARATOR = " / "

@Serializable
data class AppThemeDef(
    val name: String,
    val background: String,
    val texture: String? = null,
    val textureAlpha: Float? = null,
)

/**
 * 整页背景开关：false 时 [AppScreen] 不再画整页主题背景，由外层已画好的背景透出。
 * 电视设置页左侧导航 + 右侧分类页时，分类页只占右侧一块，再画一次背景会与外层背景在导航边界错开。
 */
val LocalPageBackdrop = compositionLocalOf { true }

/**
 * [pageBackground] 为 true 表示这是整页背景：竖屏时整窗主题背景已由 ProvideAdaptiveLayout 铺满（连状态栏、导航栏底下也画），
 * 这里再画一次会在安全区边界留下接缝，所以竖屏跳过；横屏照常画（[LocalPageBackdrop] 为 false 时也跳过）。
 * 主题预览、音频屏保这类局部用法保持 false。
 */
@Composable
fun AppThemeWrapper(
    appThemeDef: AppThemeDef? = settingsVM.themeAppCurrent,
    pageBackground: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (!(pageBackground && (isPortraitLayout() || !LocalPageBackdrop.current))) {
        AppThemeBackdrop(appThemeDef, cacheImage = pageBackground)
    }
    content()
}

/**
 * 主题背景层：背景图 + 纹理（无主题时是 surfaceDim）+ surfaceContainer 遮罩。直接画进调用方的布局，不额外包容器。
 * 遮罩默认 40%；背景是照片时按图片亮度加深（见 [photoScrimAlpha]），取样出来前先用 40%（或缓存的结果），
 * 变化按面板时长过渡。视频上的浮层不走这里，不受影响。
 *
 * [cacheImage] 为 true（仅整页用法）时缓存已解码的背景图：切换界面时新组合先用它铺底，
 * 等 AsyncImage 加载完再交叉淡入，避免中间黑一两帧。主题预览这类小尺寸用法保持 false，
 * 否则小图先进缓存、又被整页用法拿去铺底会糊。遮罩取样另有自己的小图与缓存，不受此影响。
 */
@Composable
fun AppThemeBackdrop(
    appThemeDef: AppThemeDef? = settingsVM.themeAppCurrent,
    cacheImage: Boolean = false,
) {
    val tokens = LocalDynamicCinemaTokens.current
    if (appThemeDef == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.surfaces.background)
        )
    } else {
        AppThemeWrapperImage(
            model = appThemeDef.background,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            cacheImage = cacheImage,
        )

        appThemeDef.texture?.let { nnTexture ->
            AppThemeWrapperImage(
                model = nnTexture,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(appThemeDef.textureAlpha ?: 1f),
                contentScale = ContentScale.Crop,
                cacheImage = cacheImage,
            )
        }
    }

    val scrimColor = tokens.surfaces.content
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val scrimSample = if (appThemeDef != null) rememberThemeScrimSample(appThemeDef.background) else null
    val targetScrimAlpha = remember(scrimSample, scrimColor, textColor) {
        scrimSample?.let { photoScrimAlpha(it, scrimColor, textColor) } ?: THEME_SCRIM_MIN_ALPHA
    }
    val scrimDuration = tokens.motion.panelDurationMillis
    val scrimAlpha by animateFloatAsState(
        targetValue = targetScrimAlpha,
        animationSpec = if (scrimDuration == 0) snap() else tween(durationMillis = scrimDuration),
        label = "themeScrimAlpha",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            // 透明度只在绘制阶段读，过渡时只重绘
            .drawBehind { drawRect(scrimColor, alpha = scrimAlpha) },
    ) {}
}

/** 页面遮罩的透明度下限：不是照片的背景（内置主题）固定用它 */
private const val THEME_SCRIM_MIN_ALPHA = 0.4f

/** 照片遮罩的透明度上限：再高照片就基本看不出来了 */
private const val THEME_SCRIM_MAX_ALPHA = 0.9f

/** WCAG 2 正文最低对比度 */
private const val THEME_SCRIM_MIN_CONTRAST = 4.5f

/** 宽和高都不超过它的背景图不算照片：内置主题都是 5×5 的 PNG，放大后是平滑渐变，40% 遮罩够用 */
private const val THEME_PHOTO_MIN_SIZE_PX = 64

/** 遮罩取样的尺寸：16:9，576 个像素，配色变化时在组合里直接重算也不费事 */
private const val THEME_SCRIM_SAMPLE_WIDTH = 32
private const val THEME_SCRIM_SAMPLE_HEIGHT = 18

/**
 * 照片背景的遮罩透明度。「Bing每日」和自定义主题是真实照片，亮处接近纯白、暗处接近纯黑，固定 40% 压不住。
 * 目标：页摘要、分组小标题这类 onSurfaceVariant 的次要文字压在「遮罩叠照片」上，也达到 WCAG 正文的 4.5:1
 * （onSurface 的主文字对比度更高，自然也过）。
 * - 逐像素求最小透明度：从 40% 起按 1% 往上找，遮罩色按该透明度在 sRGB 里叠到像素上后，与 [text] 的对比度 ≥ 4.5:1；
 * - 取全部像素的第 90 百分位：最亮（深色配色怕亮）/ 最暗（浅色配色怕暗）的那 10% 多是小块高光，不让它们把整页压暗；
 * - 结果限制在 40%～90%。
 * 只看对比度、不分配色深浅，任何配色都适用。[pixels] 为空（不是照片）时返回 40%。
 */
private fun photoScrimAlpha(pixels: IntArray, scrim: Color, text: Color): Float {
    if (pixels.isEmpty()) return THEME_SCRIM_MIN_ALPHA
    val scrimArgb = scrim.toArgb()
    val textLuminance = text.luminance()
    val minPercent = (THEME_SCRIM_MIN_ALPHA * 100).roundToInt()
    val maxPercent = (THEME_SCRIM_MAX_ALPHA * 100).roundToInt()
    val requiredPercents = IntArray(pixels.size) { index ->
        var percent = minPercent
        while (
            percent < maxPercent &&
            contrastRatio(textLuminance, blendedLuminance(pixels[index], scrimArgb, percent / 100f)) < THEME_SCRIM_MIN_CONTRAST
        ) {
            percent++
        }
        percent
    }
    requiredPercents.sort()
    return requiredPercents[requiredPercents.lastIndex * 9 / 10] / 100f
}

/** sRGB 8 位通道值 → 线性值（WCAG 相对亮度用） */
private val SrgbToLinear = FloatArray(256) {
    val channel = it / 255f
    if (channel <= 0.04045f) channel / 12.92f else ((channel + 0.055f) / 1.055f).pow(2.4f)
}

/** 透明度 [alpha] 的 [scrim] 按 sRGB source-over 叠在 [pixel] 上（与 Android 绘制一致，像素按不透明算）后的 WCAG 相对亮度 */
private fun blendedLuminance(pixel: Int, scrim: Int, alpha: Float): Float {
    fun linear(shift: Int): Float {
        val bottom = pixel shr shift and 0xFF
        val top = scrim shr shift and 0xFF
        return SrgbToLinear[(bottom + (top - bottom) * alpha).roundToInt()]
    }
    return 0.2126f * linear(16) + 0.7152f * linear(8) + 0.0722f * linear(0)
}

private fun contrastRatio(luminance1: Float, luminance2: Float): Float =
    (maxOf(luminance1, luminance2) + 0.05f) / (minOf(luminance1, luminance2) + 0.05f)

/**
 * 当前背景图的遮罩取样（见 [loadThemeScrimSample]），按解析后的模型缓存在 [ThemeBackdropCache]：
 * 命中时第一帧就有，切换界面不重新解码；没命中时先沿用上一张图的取样（首次为 null，遮罩 40%），解码完再换。
 */
@Composable
private fun rememberThemeScrimSample(model: String): IntArray? {
    val resolvedModel = rememberResolvedThemeModel(model)
    val context = LocalContext.current
    var sample by remember { mutableStateOf(ThemeBackdropCache.scrimSample(resolvedModel)) }
    LaunchedEffect(resolvedModel) {
        // 「Bing每日」还没解析出图片直链，等直链
        if (resolvedModel.startsWith("bing:", ignoreCase = true)) return@LaunchedEffect
        sample = ThemeBackdropCache.scrimSample(resolvedModel)
            ?: loadThemeScrimSample(context.applicationContext, resolvedModel)
                ?.also { ThemeBackdropCache.putScrimSample(resolvedModel, it) }
    }
    return sample
}

/**
 * 解码遮罩取样。复用「基于背景颜色」取色的小图（[loadBitmapFromModel]：软件位图、最长边不超过 128px、不放大，
 * 与取色共用 Coil 内存缓存，和整页显示的大图互不干扰）。
 * - 解码后宽或高 > 64px 才算照片。原图超过 64px 的缩到 128px 以内仍超过 64px，不超过的保持原尺寸，
 *   所以用这张小图判断与按整页解码出的尺寸判断结果相同；
 * - 照片居中裁成 16:9（接近整页 Crop 显示的区域），缩到 32×18 取像素，像素运算放在 [dispatcher] 上。
 * 不是照片返回空数组；解码失败返回 null（不缓存，下次进入界面重试）。
 */
private suspend fun loadThemeScrimSample(
    context: Context,
    model: String,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): IntArray? {
    // Coil 拥有这张位图（可能被取色共用），只读不改、不回收
    val bitmap = loadBitmapFromModel(model, context) ?: return null
    return withContext(dispatcher) {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= THEME_PHOTO_MIN_SIZE_PX && height <= THEME_PHOTO_MIN_SIZE_PX) return@withContext IntArray(0)
        val cropWidth = minOf(width, height * 16 / 9).coerceAtLeast(1)
        val cropHeight = minOf(height, width * 9 / 16).coerceAtLeast(1)
        val cropped = Bitmap.createBitmap(bitmap, (width - cropWidth) / 2, (height - cropHeight) / 2, cropWidth, cropHeight)
        val scaled = Bitmap.createScaledBitmap(cropped, THEME_SCRIM_SAMPLE_WIDTH, THEME_SCRIM_SAMPLE_HEIGHT, true)
        IntArray(THEME_SCRIM_SAMPLE_WIDTH * THEME_SCRIM_SAMPLE_HEIGHT).also {
            scaled.getPixels(it, 0, THEME_SCRIM_SAMPLE_WIDTH, 0, 0, THEME_SCRIM_SAMPLE_WIDTH, THEME_SCRIM_SAMPLE_HEIGHT)
        }
    }
}

/**
 * 主题背景的进程级缓存，各界面/Activity 共享：
 * - [resolvedModels]：`bing:` 模型解析出的图片直链，按自然日失效，保证「Bing 每日」每天仍换图；
 * - [decodedImages]：已解码的整页背景（LRU），切屏时先铺底，省掉网络请求与异步加载的空窗；
 * - [scrimSamples]：页面遮罩的取样像素（LRU，见 loadThemeScrimSample），切屏时直接算遮罩，不再解码。
 *   主题列表里每张预览也会取样，所以留足条数，不把当前主题挤掉；每条最多 576 个像素。
 */
private object ThemeBackdropCache {
    private const val MAX_DECODED_IMAGES = 4
    private const val MAX_SCRIM_SAMPLES = 64
    val resolutionMutex = Mutex()

    private class ResolvedModel(val url: String, val day: Long)

    private val resolvedModels = ConcurrentHashMap<String, ResolvedModel>()
    private val decodedImages = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>): Boolean =
            size > MAX_DECODED_IMAGES
    }
    private val scrimSamples = object : LinkedHashMap<String, IntArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, IntArray>): Boolean =
            size > MAX_SCRIM_SAMPLES
    }

    /** 当天已解析出的图片直链；跨天返回 null，触发重新解析 */
    fun freshUrl(model: String): String? =
        resolvedModels[model]?.takeIf { it.day == currentDay() }?.url

    /** 最近一次解析出的图片直链（可能已跨天），用于跨天刷新期间先铺底 */
    fun lastUrl(model: String): String? = resolvedModels[model]?.url

    fun putResolvedModel(model: String, url: String) {
        resolvedModels[model] = ResolvedModel(url, currentDay())
    }

    @Synchronized
    fun decodedImage(key: String): ImageBitmap? = decodedImages[key]

    @Synchronized
    fun putDecodedImage(key: String, image: ImageBitmap) {
        decodedImages[key] = image
    }

    @Synchronized
    fun scrimSample(key: String): IntArray? = scrimSamples[key]

    @Synchronized
    fun putScrimSample(key: String, sample: IntArray) {
        scrimSamples[key] = sample
    }

    private fun currentDay(): Long = System.currentTimeMillis() / 86_400_000L
}

@Composable
private fun rememberResolvedThemeModel(model: String): String {
    // 解析结果当天有效：命中的话新组合第一帧就直接拿到图片直链，切屏不用再等网络。
    // 过期（跨天）时仍先用旧直链铺底，后台重新解析后换新图。
    var resolved by remember(model) {
        mutableStateOf(ThemeBackdropCache.lastUrl(model) ?: model)
    }
    LaunchedEffect(model) {
        resolved = resolveThemeImageModel(model)
    }
    return resolved
}

internal suspend fun resolveThemeImageModel(
    model: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
): String {
    if (!model.startsWith("bing:", ignoreCase = true)) return model
    ThemeBackdropCache.freshUrl(model)?.let { return it }
    return withContext(dispatcher) {
        ThemeBackdropCache.resolutionMutex.withLock {
            ThemeBackdropCache.freshUrl(model)?.let { return@withLock it }
            val url = fetchBingImageUrl(model) ?: return@withLock model
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            ThemeBackdropCache.putResolvedModel(model, url)
            url
        }
    }
}

/** 解析 `bing:<json-api-url>`：访问 Bing 官方 HPImageArchive 接口取当日图片直链，失败返回 null（下次进入界面重试）。 */
private fun fetchBingImageUrl(model: String): String? = runCatching {
    val apiUrl = model.removePrefix("bing:").removePrefix("Bing:")
    val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 15000
        setRequestProperty("User-Agent", "Mozilla/5.0")
    }
    val json = try {
        conn.inputStream.use { it.bufferedReader().readText() }
    } finally {
        conn.disconnect()
    }
    Globals.json.decodeFromString<BingImageResponse>(json).images.firstOrNull()?.url
        ?.let { "https://cn.bing.com$it" }
}.getOrNull()

@Serializable
private data class BingImageResponse(
    val images: List<BingImage> = emptyList(),
)

@Serializable
private data class BingImage(
    val url: String = "",
)

@Composable
private fun AppThemeWrapperImage(
    model: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    cacheImage: Boolean = false,
) {
    val resolvedModel = rememberResolvedThemeModel(model)
    // Keep the cross-screen placeholder separate from preview/palette sizes.
    val decodedImage = remember(resolvedModel, cacheImage) {
        if (cacheImage) ThemeBackdropCache.decodedImage(resolvedModel) else null
    }
    val context = LocalContext.current
    val windowSize = LocalWindowInfo.current.containerSize
    val maxImageDimension = maxOf(4096, windowSize.width, windowSize.height)
    val imageRequest = remember(context, resolvedModel, maxImageDimension) {
        themeImageRequest(context, resolvedModel)
            .crossfade(resolvedModel.startsWith("http") || resolvedModel.startsWith("file"))
            // The palette's small limit must never leak into display requests (including 4K).
            .maxBitmapSize(Size(maxImageDimension, maxImageDimension))
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .build()
    }
    val placeholderPainter = remember(decodedImage) { decodedImage?.let { BitmapPainter(it) } }
    AsyncImage(
        model = imageRequest,
        placeholder = placeholderPainter,
        onSuccess = { state ->
            if (cacheImage) {
                (state.result.image as? BitmapImage)?.bitmap?.let {
                    ThemeBackdropCache.putDecodedImage(resolvedModel, it.asImageBitmap())
                }
            }
        },
        modifier = modifier,
        contentScale = contentScale,
        contentDescription = null,
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun AppScaffoldPreview() {
    MyTvTheme {
        AppScreen(
            header = { Text("Header头部") },
            headerExtra = {
                AppScaffoldHeaderBtn(
                    title = "操作",
                    imageVector = Filled.Circle,
                    loading = true,
                )
            },
            canBack = true,
        ) {
            Text("Content".repeat(10))
        }
//        PreviewWithLayoutGrids { }
    }
}