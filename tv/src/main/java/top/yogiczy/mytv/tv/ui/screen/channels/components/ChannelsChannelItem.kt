package top.yogiczy.mytv.tv.ui.screen.channels.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay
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
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse

@Composable
fun ChannelsChannelItem(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    onChannelFocused: () -> Unit = {},
    onChannelSelected: () -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        label = "scale"
    )
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Surface(
        modifier = modifier
            .width(2.4f.gridColumns())
            .scale(scale)
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = onChannelFavoriteToggle,
            )
            .bringIntoViewRequester(bringIntoViewRequester)
            .onGloballyPositioned { coords = it }
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    scope.launch {
                        val c = coords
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
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(0.9f),
        focusedColor = MaterialTheme.colorScheme.primary.copy(0.9f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        focusedBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
        isFocusable = true,
        interactionSource = interactionSource,
    ) {
        Column {
            ChannelsChannelItemLogoWithPreview(
                channelProvider = channelProvider,
                isFocusedProvider = { isFocused },
            )

            Box(modifier = Modifier.height(56.dp)) {
                ChannelsChannelItemContent(
                    channelProvider = channelProvider,
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    isFocusedProvider = { isFocused },
                )

                ChannelsChannelItemProgress(
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }

        ChannelsChannelItemTagList(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            channelProvider = channelProvider,
            isFocusedProvider = { isFocused },
        )
    }
}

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

    ChannelsChannelItemLogoWithPreview(
        modifier = modifier
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = onChannelFavoriteToggle,
            )
            .focusable(interactionSource = interactionSource)
            .clip(MaterialTheme.shapes.extraLarge)
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    onChannelFocused()
                }
            },
        channelProvider = channelProvider,
        isFocusedProvider = { isFocused },
    ){
        Box(modifier = Modifier.height(56.dp).align(Alignment.BottomStart)){
            ChannelsChannelItemContent(
                channelProvider = channelProvider,
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                isFocusedProvider = { isFocused },
            )
            ChannelsChannelItemProgress(
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
    }
}

@Composable
fun ChannelsChannelItemWithoutPreview(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    onChannelSelected: () -> Unit = {},
    onChannelFocused: (Channel) -> Unit = {},
    onChannelFavoriteToggle: () -> Unit = {},
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
) {
    var isFocused by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        label = "scale"
    )

    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Surface(
        modifier = modifier
            .onFocusChanged {
                isFocused = it.isFocused || it.hasFocus
                if (isFocused) onChannelFocused(channelProvider())
            }
            .width(2.4f.gridColumns())
            .scale(scale)
            .handleKeyEvents(
                onSelect = onChannelSelected,
                onLongSelect = onChannelFavoriteToggle,
            )
            .bringIntoViewRequester(bringIntoViewRequester)
            .onGloballyPositioned { coords = it }
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    scope.launch {
                        val c = coords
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
                }
            },
        color = MaterialTheme.colorScheme.onSurface.copy(0.1f),
        focusedBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
        isFocusable = true,
    ) {
        Column {
            ChannelsChannelItemLogoWithoutPreview(
                channelProvider = channelProvider,
                isFocusedProvider = { isFocused },
            )

            Box(modifier = Modifier.height(36.dp)) {
                ChannelsChannelItemContentWithoutEPG(
                    channelProvider = channelProvider,
                    isFocusedProvider = { isFocused },
                )

                ChannelsChannelItemProgress(
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }

        // ChannelsChannelItemTagList(
        //     modifier = Modifier
        //         .align(Alignment.TopEnd)
        //         .padding(8.dp),
        //     channelProvider = channelProvider,
        //     isFocusedProvider = { isFocused },
        // )
    }
}

@Composable
fun ChannelsChannelItemLogoWithPreview(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isFocusedProvider: () -> Boolean = { false },
    content: @Composable BoxScope.() -> Unit = { },
) {
    if (!settingsVM.uiShowChannelLogo) return

    val channel = channelProvider()
    val isFocused = isFocusedProvider()

    val showChannelPreview = settingsVM.uiShowChannelPreview

    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(channel) {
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
            .background(
                if (isFocused) MaterialTheme.colorScheme.surface.copy(0.9f)
                else MaterialTheme.colorScheme.surface.copy(0.5f)
            )
            .fillMaxWidth()
            .aspectRatio(16 / 9f),
    ) {
        AnimatedVisibility(
            preview != null,
            enter = fadeIn(),
            exit = fadeOut(),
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
                    .fillMaxSize(0.6f),
                channelProvider = channelProvider,
            ) { ChannelsChannelItemNo(channelProvider = channelProvider) }
        }

        content()
    }
}

@Composable
fun ChannelsChannelItemLogoWithoutPreview(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isFocusedProvider: () -> Boolean = { false },
    content: @Composable BoxScope.() -> Unit = { },
) {
    if (!settingsVM.uiShowChannelLogo) return

    val channel = channelProvider()
    val isFocused = isFocusedProvider()

    Box(
        modifier = modifier
            .background(
                if (isFocused) MaterialTheme.colorScheme.surface.copy(0.9f)
                else MaterialTheme.colorScheme.surface.copy(0.5f)
            )
            .fillMaxWidth()
            .aspectRatio(16 / 9f),
    ) {
        ChannelsChannelItemLogo(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxSize(0.9f),
            channelProvider = channelProvider,
        ) { ChannelsChannelItemNo(channelProvider = channelProvider) }

        content()
    }
}


@Composable
fun ChannelsChannelItemLogo(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    placeholder: @Composable () -> Unit = {},
) {
    val channel = channelProvider()

    val logo = if (settingsVM.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
        settingsVM.iptvChannelLogoProvider
            .replace("{name}", channel.standardName)
            .replace("{name|lowercase}", channel.standardName.lowercase())
            .replace("{name|uppercase}", channel.standardName.uppercase())
    } else channel.logo

    SubcomposeAsyncImage(
        modifier = modifier,
        model = logo?.let { if (it.startsWith("file://")) Uri.parse(it) else it },
        contentDescription = null,
        loading = { placeholder() },
        error = {
            if (channel.logo != null) {
                val fallbackLogo = channel.logo
                val fallbackModel = fallbackLogo?.let { if (it.startsWith("file://")) Uri.parse(it) else it }
                SubcomposeAsyncImage(
                    model = fallbackModel,
                    contentDescription = null,
                    loading = { placeholder() },
                    error = { placeholder() },
                )
            } else placeholder()
        },
    )
}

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
        shape = MaterialTheme.shapes.medium,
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
) {
    val isFocused = isFocusedProvider()

    val channel = channelProvider()
    val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceAround,
    ) {
        Text(
            channel.name,
            maxLines = 1,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
        )

        Text(
            recentEpgProgramme?.now?.title ?: "",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .alpha(0.8f)
                .ifElse(isFocused, Modifier.basicMarquee()),
        )
    }
}

@Composable
fun ChannelsChannelItemContentWithoutEPG(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isFocusedProvider: () -> Boolean = { false },
) {
    val isFocused = isFocusedProvider()

    val channel = channelProvider()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceAround,
    ) {
        Text(
            channel.name,
            maxLines = 1,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
        )
    }
}

@Composable
fun ChannelsChannelItemProgress(
    modifier: Modifier = Modifier,
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
) {
    val recentEpgProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)

    recentEpgProgramme?.now?.let { nowProgramme ->
        if (settingsVM.uiShowEpgProgrammeProgress) {
            Box(
                modifier = modifier
                    .fillMaxWidth(nowProgramme.progress())
                    .height(2.dp)
                    .background(LocalContentColor.current.copy(0.8f)),
            )
        }
    }
}

@Composable
fun rememberEpgProgrammeRecent(provider: () -> EpgProgrammeRecent? = { null }): EpgProgrammeRecent? {
    var recentEpgProgramme by remember { mutableStateOf<EpgProgrammeRecent?>(null) }
    LaunchedEffect(provider) {
        while (isActive && recentEpgProgramme == null) {
            recentEpgProgramme = EpgList.action(provider)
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

    Surface(
        modifier = modifier.height(20.dp),
        color = if (isFocused) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.surface.copy(0.5f),
        shape = MaterialTheme.shapes.extraSmall,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            lineHeight = TextUnit(12f, TextUnitType.Sp),
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .align(Alignment.Center),
        )
    }
}

@Composable
fun ChannelsChannelItemTagList(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    isFocusedProvider: () -> Boolean = { false },
) {
    if (!settingsVM.uiShowChannelLogo) return

    val channel = channelProvider()

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (channel.lineList.size > 1) {
            ChannelsChannelItemTag(
                text = "${channel.lineList.size}订阅源",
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