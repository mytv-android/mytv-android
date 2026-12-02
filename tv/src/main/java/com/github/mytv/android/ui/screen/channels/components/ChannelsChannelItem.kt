package com.github.mytv.android.ui.screen.channels.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.core.util.utils.M3u8AnalysisUtil
import com.github.mytv.core.util.utils.isIPv6
import com.github.mytv.core.util.utils.urlHost
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.LocalListScrolling
import com.github.mytv.android.ui.utils.awaitImageLoadGate
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProgressBarDefaults
import com.github.mytv.android.ui.screen.components.PlayingIndicator

// 固定行高、不裁剪：台名混排中英文时，回退字体（CJK）会让行变高几个像素，同排卡片高度不一致，滚动时抖动
private val FixedLineHeight = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelsChannelItem(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    onChannelFocused: () -> Unit = {},
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isCurrentPlaying: Boolean = false,
    isFavorite: Boolean = false,
    // 收藏页：收藏已失效（角标「失效」）
    isStale: Boolean = false,
    // 收藏页「移动位置」中被拿起的卡片
    isHeld: Boolean = false,
    // 频道页频道融合：第二行改写（不能选的原因、线路数、失效原因），为空显示节目单
    subtitle: String? = null,
    // 频道页选择模式里不能选的台：整张卡半透明，仍可聚焦（确认时提示原因）
    isDisabled: Boolean = false,
    // 融合频道：角标「融合」
    isFusion: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        modifier = modifier
            .width(3f.gridColumns())
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = onChannelFavoriteToggle,
            )
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    onChannelFocused()
                }
            }
            .ifElse(isDisabled, Modifier.alpha(DisabledCardAlpha)),
        // 卡片：静止 card 72%，聚焦反色 + 1.04 缩放，圆角固定 12；正在播放只在台名后加三竖条
        color = dynamicCinema.pageCard,
        focusedColor = dynamicCinema.focus.container,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContentColor = dynamicCinema.focus.content,
        shape = dynamicCinema.shapes.item,
        // 移动中的卡片一直带焦点：方案 A 没有焦点描边，补一圈焦点色描边
        focusedBorder = if (isHeld) {
            dynamicCinema.focus.borderStroke
                ?: BorderStroke(dynamicCinema.focus.ringWidth, dynamicCinema.focus.container)
        } else dynamicCinema.focus.borderStroke,
        focusedScale = dynamicCinema.focus.scale,
        isFocusable = true,
        interactionSource = interactionSource,
    ) {
        // 移动中：铺「已选」色盖过焦点反色，焦点只靠描边与缩放表达
        if (isHeld) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(dynamicCinema.state.selected),
            )
        }
        CompositionLocalProvider(
            LocalContentColor provides if (isHeld) dynamicCinema.state.onSelected else LocalContentColor.current,
        ) {
            Column {
                ChannelsChannelItemPlate(
                    channelProvider = channelProvider,
                    // 网格里的频道卡都抓预览首帧：抓帧等列表停止滚动后才开始，并按「频道预览并行数」限速，
                    // 逐卡预览与旧版行为一致；只保留「台标显示」这个总开关
                    isShowPreviewProvider = { Configs.uiShowChannelLogo },
                )
                ChannelsChannelItemContent(
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
                    channelProvider = channelProvider,
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    isFocusedProvider = { isFocused && !isHeld },
                    isCurrentPlaying = isCurrentPlaying,
                    showProgress = true,
                    subtitle = subtitle,
                )
            }
        }
        ChannelsChannelItemTagList(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp),
            channelProvider = channelProvider,
            isFavorite = isFavorite,
            isStale = isStale,
            isHeld = isHeld,
            isFusion = isFusion,
        )
    }
}

// 选择模式里不能选的卡片（同设计稿 .tcard.dis）
private const val DisabledCardAlpha = 0.4f

/**
 * 频道页频道融合给频道卡片（电视网格）/ 频道行（竖屏列表）的附加显示；不开融合时不传，卡片照旧。
 */
@Immutable
data class ChannelsCardDecor(
    /** 第二行改写：选择模式里不能选的原因、线路数；融合频道的失效原因（竖屏还写声音来自哪个台）。为空显示节目单 */
    val subtitle: String? = null,
    /** 选择模式里不能选：半透明，仍可聚焦，确认时提示原因 */
    val disabled: Boolean = false,
    /** 融合频道：角标「融合」 */
    val fusionTag: Boolean = false,
    /** 融合频道有一路失效：现有「失效」角标 */
    val stale: Boolean = false,
    /** 正在播的融合频道（按融合频道 id 比，不按台名）：现有的正在播放指示 */
    val playing: Boolean = false,
)

/**
 * 卡片顶部的 16:9 台标底板：深色固定（深色主题 surfaceContainerLowest，浅色主题 inverseSurface），
 * 台标居中；没有台标（关闭台标显示、加载失败）时只显示频道号；开启预览时预览帧盖在上面。
 */
@Composable
private fun ChannelsChannelItemPlate(
    channelProvider: () -> Channel,
    isShowPreviewProvider: () -> Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(if (isLight) colors.inverseSurface else colors.surfaceContainerLowest),
        contentAlignment = Alignment.Center,
    ) {
        ChannelsChannelItemLogo(
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .fillMaxHeight(0.5f),
            channelProvider = channelProvider,
        ) {
            val channel = channelProvider()
            if (channel.index > -1) {
                Text(
                    text = channel.no,
                    style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = if (isLight) colors.inverseOnSurface else colors.onSurface,
                    maxLines = 1,
                )
            }
        }

        ChannelsChannelItemPreview(
            modifier = Modifier.fillMaxSize(),
            channelProvider = channelProvider,
            isShowPreviewProvider = isShowPreviewProvider,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelsChannelImmersiveItem(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFocused: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    ChannelsChannelItemImage(
        modifier = modifier
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = onChannelFavoriteToggle,
            )
            .focusable(interactionSource = interactionSource)
            .scale(if (isFocused) 1.1f else 1f)
            .clip(MaterialTheme.shapes.extraLargeIncreased)
            .background(
                if (isFocused) MaterialTheme.colorScheme.surface.copy(0.9f)
                else MaterialTheme.colorScheme.surface.copy(0.5f)
            )
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    onChannelFocused()
                }
            },
        channelProvider = channelProvider,
        isShowPreviewProvider = { isFocused },
    ){
        Box(modifier = Modifier.align(Alignment.BottomStart).height(64.dp)) {
            ChannelsChannelItemContent(
                channelProvider = channelProvider,
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                isFocusedProvider = { isFocused },
            )
            ChannelsChannelItemProgress(
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                useBar = true,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
fun ChannelsChannelItemImage(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isShowPreviewProvider: () -> Boolean = { true },
    content: @Composable BoxScope.() -> Unit = { },
) {
    if (!Configs.uiShowChannelLogo) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16 / 9f),
    ) {
        // 台标垫在下面，预览帧取到后淡入盖住
        ChannelsChannelItemLogo(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxSize(0.8f),
            channelProvider = channelProvider,
        ) { ChannelsChannelItemNo(channelProvider = channelProvider) }

        ChannelsChannelItemPreview(
            modifier = Modifier.fillMaxSize(),
            channelProvider = channelProvider,
            isShowPreviewProvider = isShowPreviewProvider,
        )

        content()
    }
}

/** 频道预览帧（首帧截图）：取到后淡入，没取到时什么都不画；尺寸由调用方给 */
@Composable
fun ChannelsChannelItemPreview(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isShowPreviewProvider: () -> Boolean = { true },
    onPreviewChanged: (Boolean) -> Unit = {},
) {
    val channel = channelProvider()

    // 订阅源级开关：当前源勾选「关闭预览图」时禁用预览抓帧，优先生效
    val showChannelPreview =
        isShowPreviewProvider() && Configs.uiShowChannelPreview && !Configs.iptvSourceCurrent.disableChannelPreview
    val disabledUrlList = Configs.iptvChannelLineDisabledUrlList
    val isScrollingProvider = LocalListScrolling.current

    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(channel, showChannelPreview, disabledUrlList) {
        preview = null

        if (showChannelPreview) {
            awaitImageLoadGate(isScrollingProvider)
            val line = channel.lineList.firstOrNull { line ->
                line.url !in disabledUrlList &&
                    Configs.iptvChannelLinePlayableUrlList.contains(line.url) &&
                    line.hybridType == ChannelLine.HybridType.None
            } ?: channel.lineList.firstOrNull { line ->
                line.url !in disabledUrlList &&
                    Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost()) &&
                    line.hybridType == ChannelLine.HybridType.None
            } ?: channel.lineList.firstOrNull { it.url !in disabledUrlList }
            if (line != null) {
                // 卡片实际显示宽度只有几百像素；按 1280 宽解码，避免整张 1080p/4K 帧常驻。
                preview = M3u8AnalysisUtil.getFirstFrame(line, maxWidth = 1280)
            }
        }
    }

    val hasPreview = preview != null
    val currentOnPreviewChanged by rememberUpdatedState(onPreviewChanged)
    LaunchedEffect(hasPreview) { currentOnPreviewChanged(hasPreview) }

    Visibility(
        { preview != null },
        modifier = modifier,
    ) {
        val previewBitmap = preview
        val painter = remember(previewBitmap) {
            BitmapPainter(previewBitmap?.asImageBitmap() ?: ImageBitmap(1, 1))
        }

        Image(
            painter = painter,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
fun ChannelsChannelItemLogo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    placeholder: @Composable () -> Unit = {},
) {
    if (!Configs.uiShowChannelLogo){
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            placeholder()
        }
        return
    }
    val channel = channelProvider()
    var shouldLoadImage by remember(channel) { mutableStateOf(false) }
    val isScrollingProvider = LocalListScrolling.current

    LaunchedEffect(channel) {
        // 等到外层列表停止滚动再触发加载。snapshotFlow 读取 provider 闭包持有的滚动状态，
        // 仅影响这里的 LaunchedEffect，不会让本 Composable 因滚动状态变化而重组。
        // 没有 LocalListScrolling 包裹的调用方拿到默认 { false }，行为等同立即加载。
        awaitImageLoadGate(isScrollingProvider)
        shouldLoadImage = true
    }

    if (!shouldLoadImage) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            placeholder()
        }
        return
    }

    val primaryLogo = if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
        Configs.resolveChannelLogoUrl(channel.standardName)
    } else Configs.loadableChannelLogo(channel.logo)

    val fallbackLogo = Configs.loadableChannelLogo(channel.logo)

    // 之前嵌套 SubcomposeAsyncImage 实现 primary -> fallback 兜底，子组合会叠加。
    // 改成同一个 AsyncImage：onState 拿到 Error 时切换到 fallback URL；
    // 占位层放在 AsyncImage 之下，成功后被覆盖，避免再多一层子组合。
    var useFallback by remember(primaryLogo) { mutableStateOf(false) }
    val activeLogo = if (useFallback) fallbackLogo else primaryLogo
    val activeModel = activeLogo?.let { if (it.startsWith("file://")) Uri.parse(it) else it }

    var imageState by remember(activeLogo) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (imageState !is AsyncImagePainter.State.Success) {
            placeholder()
        }
        if (activeModel != null) {
            AsyncImage(
                model = activeModel,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                onState = { state ->
                    imageState = state
                    if (state is AsyncImagePainter.State.Error
                        && !useFallback
                        && !fallbackLogo.isNullOrBlank()
                        && fallbackLogo != primaryLogo
                    ) {
                        useFallback = true
                    }
                },
            )
        }
    }
}
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelsChannelItemNo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
) {
    val channel = channelProvider()
    if (channel.index <= -1) return

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.onSurface.copy(0.1f),
        shape = MaterialTheme.shapes.extraLargeIncreased,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                channel.no,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun ChannelsChannelItemContent(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isFocusedProvider: () -> Boolean = { false },
    isCurrentPlaying: Boolean = false,
    showProgress: Boolean = false,
    // 不为空时代替节目单那一行（频道融合的选择模式、失效原因），进度条也不画
    subtitle: String? = null,
) {
    val isFocused = isFocusedProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    val channel = channelProvider()
    val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)
    val nowProgramme = recentEpgProgramme?.now

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                channel.name,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium.copy(lineHeightStyle = FixedLineHeight),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .ifElse(isFocused, Modifier.basicMarquee()),
            )
            // 正在播放：台名后的静态三竖条
            if (isCurrentPlaying) {
                PlayingIndicator(
                    color = if (isFocused) dynamicCinema.focus.accent else MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(
            subtitle ?: nowProgramme?.title ?: stringResource(R.string.ui_dashboard_featured_no_program),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium.copy(lineHeightStyle = FixedLineHeight),
            color = if (isFocused) dynamicCinema.focus.content.copy(alpha = 0.74f)
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
        )
        if (showProgress) {
            // 进度条位置常驻，卡片高度不随有无节目单变化
            Box(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .height(3.dp),
            ) {
                if (nowProgramme != null && subtitle == null && Configs.uiShowEpgProgrammeProgress) {
                    ProgressBar(
                        progress = nowProgramme.progress(),
                        modifier = Modifier.fillMaxSize(),
                        colors = if (isFocused) {
                            ProgressBarColors(
                                barColor = dynamicCinema.focus.content.copy(alpha = 0.22f),
                                progressColor = dynamicCinema.focus.accent,
                            )
                        } else {
                            ProgressBarDefaults.colors()
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun BoxScope.ChannelsChannelItemProgress(
    modifier: Modifier = Modifier,
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    indicatorColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
    useBar: Boolean = false,
) {
    val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)

    recentEpgProgramme?.now?.let { nowProgramme ->
        if (Configs.uiShowEpgProgrammeProgress) {
            if (useBar) {
                ProgressBar(
                    progress = nowProgramme.progress(),
                    modifier = modifier.align(Alignment.BottomStart).height(7.dp),
                    colors = ProgressBarColors(
                        barColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                        progressColor = LocalContentColor.current.copy(0.8f),
                    ),
                )
            }else{
                Box(modifier = Modifier.matchParentSize()) {
                    Box(
                        modifier = modifier
                            .fillMaxWidth(nowProgramme.progress())
                            .fillMaxHeight()
                            .background(indicatorColor)
                    )
                }
            }
        }
    }
}

@Composable
fun rememberEpgProgrammeRecent(
    provider: () -> EpgProgrammeRecent? = { null },
    enabled: Boolean = true,
    workerDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
): EpgProgrammeRecent? {
    var recentEpgProgramme by remember { mutableStateOf<EpgProgrammeRecent?>(null) }
    val currentProvider by rememberUpdatedState(provider)
    val epgEnabled = enabled && Configs.epgEnable
    LaunchedEffect(epgEnabled, workerDispatcher) {
        recentEpgProgramme = null
        if (!epgEnabled) return@LaunchedEffect
        // Observe the actual snapshot inputs read by the provider. Empty data waits for a
        // data change instead of polling every card; expensive matching stays off main.
        snapshotFlow { currentProvider() }
            .flowOn(workerDispatcher)
            .collectLatest { initial ->
                var recent = initial
                while (isActive) {
                    recentEpgProgramme = recent
                    val boundary = nextEpgProgrammeBoundary(recent, System.currentTimeMillis()) ?: break
                    delay((boundary - System.currentTimeMillis()).coerceAtLeast(1L))
                    recent = kotlinx.coroutines.withContext(workerDispatcher) { currentProvider() }
                }
            }
    }
    return recentEpgProgramme
}

/** 角标：半透明黑底小标签，压在台标底板角上，不随焦点变色 */
@Composable
private fun ChannelsChannelItemTag(
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(20.dp)
            .background(Color.Black.copy(alpha = 0.55f), LocalDynamicCinemaTokens.current.shapes.tag)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            content()
        }
    }
}

@Composable
private fun ChannelsChannelItemTag(text: String) {
    ChannelsChannelItemTag {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

/** 图标 + 文字的角标（收藏页「失效」「移动中」） */
@Composable
private fun ChannelsChannelItemTag(icon: ImageVector, text: String) {
    ChannelsChannelItemTag {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ChannelsChannelItemTagList(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isFavorite: Boolean = false,
    isStale: Boolean = false,
    isHeld: Boolean = false,
    // 融合频道：「融合」角标，失效时让给「失效」
    isFusion: Boolean = false,
) {
    val channel = channelProvider()

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 移动中只留「移动中」一个角标
        if (isHeld) {
            ChannelsChannelItemTag(
                icon = Outlined.ControlCamera,
                text = stringResource(R.string.ui_favorites_tag_moving),
            )
        } else {
            if (isFusion && !isStale) {
                ChannelsChannelItemTag(text = stringResource(R.string.ui_player_view_tag_fusion))
            }

            if (isStale) {
                ChannelsChannelItemTag(
                    icon = Outlined.Warning,
                    text = stringResource(R.string.ui_favorites_tag_stale),
                )
            }

            if (isFavorite) {
                ChannelsChannelItemTag {
                    Icon(
                        Filled.Favorite,
                        contentDescription = "Favorite",
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            if (channel.lineList.size > 1) {
                ChannelsChannelItemTag(text = "${channel.lineList.size}")
            }

            if (channel.lineList.all { it.url.isIPv6() }) {
                ChannelsChannelItemTag(text = "IPv6")
            }
        }
    }
}

@Preview
@Composable
private fun ChannelsChannelItemPreview() {
    MyTvTheme {
        ChannelsChannelItem(
            modifier = Modifier.padding(16.dp),
            channelProvider = { Channel.EXAMPLE.copy(index = 9999) },
            recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
        )
    }
}
