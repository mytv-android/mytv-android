package com.github.mytv.android.ui.screen.components

import android.view.KeyEvent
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.HandlePredictiveBack
import com.github.mytv.android.ui.utils.LocalNavHostPredictiveBack
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.predictiveBackLayer
import com.github.mytv.android.ui.utils.rememberPredictiveBackVisuals
import com.github.mytv.android.ui.utils.isPortraitLayout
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
    // 本页内容里嵌套的 NavHost 是否有可弹出的页面；有则预测性返回交给它（能同时显示上一级页面）。
    navHostPredictiveBack: Boolean = false,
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
    // 外层 NavHost 接管时让位：它会在手势期间同时组合上一级页面，抢注册反而只剩当前页跟手。
    val parentNavHostPredictiveBack = LocalNavHostPredictiveBack.current
    HandlePredictiveBack(predictiveBack, enabled = !parentNavHostPredictiveBack) { onBackPressed() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .predictiveBackLayer(predictiveBack),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            LocalNavHostPredictiveBack provides (parentNavHostPredictiveBack || navHostPredictiveBack),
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
                        modifier = modifier.offset { IntOffset(x = 0, y = contentPaddingPx) },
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
 * [pageBackground] 为 true 表示这是整页背景：竖屏时整窗主题背景已由 ProvideAdaptiveLayout 铺满（连状态栏、导航栏底下也画），
 * 这里再画一次会在安全区边界留下接缝，所以竖屏跳过；横屏照常画。主题预览、音频屏保这类局部用法保持 false。
 */
@Composable
fun AppThemeWrapper(
    appThemeDef: AppThemeDef? = settingsVM.themeAppCurrent,
    pageBackground: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (!(pageBackground && isPortraitLayout())) {
        AppThemeBackdrop(appThemeDef, cacheImage = pageBackground)
    }
    content()
}

/**
 * 主题背景层：背景图 + 纹理（无主题时是 surfaceDim）+ 40% 遮罩。直接画进调用方的布局，不额外包容器。
 *
 * [cacheImage] 为 true（仅整页用法）时缓存已解码的背景图：切换界面时新组合先用它铺底，
 * 等 AsyncImage 加载完再交叉淡入，避免中间黑一两帧。主题预览这类小尺寸用法保持 false，
 * 否则小图先进缓存、又被整页用法拿去铺底会糊。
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surfaces.content.copy(alpha = 0.4f)),
    ) {}
}

/**
 * 主题背景的进程级缓存，各界面/Activity 共享：
 * - [resolvedModels]：`bing:` 模型解析出的图片直链，按自然日失效，保证「Bing 每日」每天仍换图；
 * - [decodedImages]：已解码的整页背景（LRU），切屏时先铺底，省掉网络请求与异步加载的空窗。
 */
private object ThemeBackdropCache {
    private const val MAX_DECODED_IMAGES = 4
    val resolutionMutex = Mutex()

    private class ResolvedModel(val url: String, val day: Long)

    private val resolvedModels = ConcurrentHashMap<String, ResolvedModel>()
    private val decodedImages = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>): Boolean =
            size > MAX_DECODED_IMAGES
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