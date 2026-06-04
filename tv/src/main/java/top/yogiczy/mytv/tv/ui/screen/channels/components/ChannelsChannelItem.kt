package top.yogiczy.mytv.tv.ui.screen.channels.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeRecent
import top.yogiczy.mytv.core.util.utils.M3u8AnalysisUtil
import top.yogiczy.mytv.core.util.utils.isIPv6
import top.yogiczy.mytv.core.util.utils.urlHost
import top.yogiczy.mytv.tv.ui.material.ProgressBar
import top.yogiczy.mytv.tv.ui.material.ProgressBarColors
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.LocalListScrolling
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.core.designsystem.Icon.Filled

private class ValueRef<T>(var value: T? = null)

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
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val coords = remember { ValueRef<LayoutCoordinates>() }

    val cardColor = if (isCurrentPlaying) dynamicCinema.surfaces.contentHigh
        else dynamicCinema.surfaces.content
    val cardContentColor = MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = modifier
            .width(3f.gridColumns())
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = onChannelFavoriteToggle,
            )
            .bringIntoViewRequester(bringIntoViewRequester)
            .onGloballyPositioned { coords.value = it }
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    scope.launch {
                        val c = coords.value
                        if (c != null) {
                            val w = c.size.width.toFloat()
                            val h = c.size.height.toFloat()
                            val extraX = w * 0.1f
                            val extraY = h * 0.1f
                            val rect = Rect(-extraX, -extraY, w + extraX, h + extraY)
                            bringIntoViewRequester.bringIntoView(rect)
                        } else {
                            bringIntoViewRequester.bringIntoView()
                        }
                    }
                    onChannelFocused()
                }
            },
        color = cardColor,
        focusedColor = dynamicCinema.focus.container,
        contentColor = cardContentColor,
        focusedContentColor = dynamicCinema.focus.content,
        shape = dynamicCinema.shapes.content,
        focusedShape = dynamicCinema.shapes.contentFocused,
        focusedBorder = dynamicCinema.focus.borderStroke,
        focusedScale = dynamicCinema.focus.scale,
        isFocusable = true,
        interactionSource = interactionSource,
    ) {
        Column {
            ChannelsChannelItemImage(
                modifier = Modifier.aspectRatio(16 / 9f),
                channelProvider = channelProvider,
                isShowPreviewProvider = { isFocused || isCurrentPlaying },
            )
            Box(modifier = Modifier.height(60.dp)) {
                ChannelsChannelItemProgress(
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    indicatorColor = if (isFocused) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                )
                ChannelsChannelItemContent(
                    channelProvider = channelProvider,
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    isFocusedProvider = { isFocused },
                    isCurrentPlaying = isCurrentPlaying,
                )
            }
        }
        ChannelsChannelItemTagList(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            channelProvider = channelProvider,
            isFocusedProvider = { isFocused },
            isFavorite = isFavorite,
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

    val channel = channelProvider()

    val showChannelPreview = isShowPreviewProvider() && Configs.uiShowChannelPreview

    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(channel, showChannelPreview) {
        preview = null

        if (showChannelPreview) {
            val line = channel.lineList.firstOrNull { line ->
                Configs.iptvChannelLinePlayableUrlList.contains(line.url) && line.hybridType == ChannelLine.HybridType.None
            } ?: channel.lineList.firstOrNull { line ->
                Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())  && line.hybridType == ChannelLine.HybridType.None
            } ?: channel.lineList.first()
            preview = withContext(Dispatchers.IO) {
                M3u8AnalysisUtil.getFirstFrame(line)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16 / 9f),
    ) {
        Visibility(
            { preview != null },
        ) {
            val emptyBitmap = ImageBitmap(1, 1)

            Image(
                painter = BitmapPainter(preview?.asImageBitmap() ?: emptyBitmap),
                contentDescription = null,
                contentScale = ContentScale.Crop,
            )
        }

        if (preview == null) {
            ChannelsChannelItemLogo(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxSize(0.8f),
                channelProvider = channelProvider,
            ) { ChannelsChannelItemNo(channelProvider = channelProvider) }
        }

        content()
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
        snapshotFlow { isScrollingProvider() }.first { !it }
        shouldLoadImage = true
    }

    if (!shouldLoadImage) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            placeholder()
        }
        return
    }

    val primaryLogo = if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
        Configs.iptvChannelLogoProvider
            .replace("{name}", channel.standardName)
            .replace("{name|lowercase}", channel.standardName.lowercase())
            .replace("{name|uppercase}", channel.standardName.uppercase())
    } else channel.logo

    val fallbackLogo = channel.logo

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
) {
    val isFocused = isFocusedProvider()

    val channel = channelProvider()
    val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isCurrentPlaying) {
                ChannelsChannelItemTag(
                    text = "LIVE",
                    isFocusedProvider = isFocusedProvider,
                )
            }
            Text(
                channel.name,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isCurrentPlaying) androidx.compose.ui.text.font.FontWeight.Bold
                        else androidx.compose.ui.text.font.FontWeight.Medium,
                ),
                modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
            )
        }
        recentEpgProgramme?.now?.title?.let {
            Text(
                it,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .alpha(0.8f)
                    .ifElse(isFocused, Modifier.basicMarquee()),
            )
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
): EpgProgrammeRecent? {
    var recentEpgProgramme by remember { mutableStateOf<EpgProgrammeRecent?>(null) }
    // provider 是调用方每次重组都新建的 lambda；用 rememberUpdatedState 持有最新引用，
    // 避免把它当 LaunchedEffect 的 key 导致每次重组重启轮询协程。
    val currentProvider by rememberUpdatedState(provider)
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (isActive && recentEpgProgramme == null) {
            recentEpgProgramme = EpgList.action(currentProvider)
            if (recentEpgProgramme == null) delay(300)
        }
    }

    return recentEpgProgramme
}

@Composable
private fun ChannelsChannelItemTag(
    modifier: Modifier = Modifier,
    text: String,
    isFocusedProvider: () -> Boolean = { false },
) {
    val isFocused = isFocusedProvider()

    Badge(
        containerColor = if (isFocused) MaterialTheme.colorScheme.inverseSurface
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (isFocused) MaterialTheme.colorScheme.inverseOnSurface
            else MaterialTheme.colorScheme.onSurface,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            lineHeight = TextUnit(12f, TextUnitType.Sp),
        )
    }
}

@Composable
fun ChannelsChannelItemTagList(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isFocusedProvider: () -> Boolean = { false },
    isFavorite: Boolean = false,
) {
    val channel = channelProvider()

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (isFavorite) {
            Icon(
                Filled.Favorite,
                contentDescription = "Favorite",
                modifier = Modifier.size(14.dp),
            )
        }

        if (channel.lineList.size > 1) {
            ChannelsChannelItemTag(
                text = "${channel.lineList.size}",
                isFocusedProvider = isFocusedProvider,
            )
        }

        if (channel.lineList.all { it.url.isIPv6() }) {
            ChannelsChannelItemTag(
                text = "IPV6",
                isFocusedProvider = isFocusedProvider,
            )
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
