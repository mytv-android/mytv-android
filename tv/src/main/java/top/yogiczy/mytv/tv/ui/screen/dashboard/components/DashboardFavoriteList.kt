package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeRecent
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItemImage
import top.yogiczy.mytv.tv.ui.screen.channels.components.rememberEpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardFavoriteList(
    modifier: Modifier = Modifier,
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelUnFavorite: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    autoSwitchIntervalMillis: Long = 4000L,
) {
    val channelFavoriteList = channelFavoriteListProvider()
    val count = channelFavoriteList.count()

    // Calm empty state when favorites feature is enabled but list is empty
    if (count == 0) {
        Column(modifier = modifier) {
            Text(
                text = stringResource(R.string.ui_dashboard_module_favorites),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "还没有收藏的频道，浏览频道列表后可添加收藏",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    var currentItem by remember(channelFavoriteList) { mutableIntStateOf(0) }
    var direction by remember { mutableIntStateOf(1) }
    var isCtaFocused by remember { mutableStateOf(false) }

    LaunchedEffect(channelFavoriteList) {
        if (count <= 1) return@LaunchedEffect
        while (isActive) {
            delay(autoSwitchIntervalMillis)
            if (isCtaFocused) continue
            direction = 1
            currentItem = (currentItem + 1) % count
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_favorites),
            style = MaterialTheme.typography.titleLarge,
        )

        Box(modifier = Modifier.fillMaxWidth()) {
            if (DevicePerformance.isLowPerformance) {
                val safeIdx = currentItem.coerceIn(0, count - 1)
                val favorite = channelFavoriteList[safeIdx]
                FeaturedHeroCard(
                    channel = favorite.channel,
                    groupName = favorite.groupName,
                    epgListProvider = epgListProvider,
                    onPlay = { onChannelSelected(favorite.channel.copy(index = -1)) },
                    onUnFavorite = { onChannelUnFavorite(favorite.channel.copy(index = -1)) },
                    onLeft = if (count > 1) {
                        {
                            direction = -1
                            currentItem = (currentItem - 1 + count) % count
                        }
                    } else null,
                    onRight = if (count > 1) {
                        {
                            direction = 1
                            currentItem = (currentItem + 1) % count
                        }
                    } else null,
                    onCtaFocusChanged = { isCtaFocused = it },
                )
            } else {
                AnimatedContent(
                    targetState = currentItem,
                    transitionSpec = {
                        val dir = direction
                        (slideInHorizontally(animationSpec = tween(360)) { full -> full * dir } +
                                fadeIn(tween(360))) togetherWith
                                (slideOutHorizontally(animationSpec = tween(360)) { full -> -full * dir } +
                                        fadeOut(tween(360)))
                    },
                    label = "dashboard-featured-hero",
                ) { idx ->
                    val safeIdx = idx.coerceIn(0, count - 1)
                    val favorite = channelFavoriteList[safeIdx]
                    FeaturedHeroCard(
                        channel = favorite.channel,
                        groupName = favorite.groupName,
                        epgListProvider = epgListProvider,
                        onPlay = { onChannelSelected(favorite.channel.copy(index = -1)) },
                        onUnFavorite = { onChannelUnFavorite(favorite.channel.copy(index = -1)) },
                        onLeft = if (count > 1) {
                            {
                                direction = -1
                                currentItem = (currentItem - 1 + count) % count
                            }
                        } else null,
                        onRight = if (count > 1) {
                            {
                                direction = 1
                                currentItem = (currentItem + 1) % count
                            }
                        } else null,
                        onCtaFocusChanged = { isCtaFocused = it },
                    )
                }
            }

            if (count > 1) {
                FeaturedPageIndicator(
                    count = count,
                    current = currentItem,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 24.dp, bottom = 20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeaturedHeroCard(
    channel: Channel,
    groupName: String,
    epgListProvider: () -> EpgList,
    onPlay: () -> Unit,
    onUnFavorite: () -> Unit,
    onLeft: (() -> Unit)?,
    onRight: (() -> Unit)?,
    onCtaFocusChanged: (Boolean) -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val recent = rememberEpgProgrammeRecent(
        provider = {
            epgListProvider().recentProgramme(channel, epgSourceFollowIptv)
        }
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .handleKeyEvents(
                onLeft = onLeft,
                onRight = onRight,
            ),
        shape = dynamicCinema.shapes.content,
        focusedShape = dynamicCinema.shapes.contentFocused,
        color = dynamicCinema.surfaces.content,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .padding(start = 32.dp, end = 24.dp, top = 28.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = buildMetaLine(groupName, channel.no, recent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildDescription(
                        recent = recent,
                        nowLabel = stringResource(R.string.ui_dashboard_featured_now_playing),
                        nextLabel = stringResource(R.string.ui_dashboard_featured_up_next),
                        empty = stringResource(R.string.ui_dashboard_featured_no_program),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                FeaturedCtaButton(
                    onPlay = onPlay,
                    onUnFavorite = onUnFavorite,
                    onLeft = onLeft,
                    onRight = onRight,
                    onFocusChanged = onCtaFocusChanged,
                )
            }

            Box(
                modifier = Modifier
                    .weight(0.45f)
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                ChannelsChannelItemImage(
                    modifier = Modifier.fillMaxSize(),
                    channelProvider = { channel },
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to MaterialTheme.colorScheme.surfaceContainer,
                                0.55f to Color.Transparent,
                            ),
                        ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeaturedCtaButton(
    onPlay: () -> Unit,
    onUnFavorite: () -> Unit,
    onLeft: (() -> Unit)?,
    onRight: (() -> Unit)?,
    onFocusChanged: (Boolean) -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(isFocused) { onFocusChanged(isFocused) }

    Surface(
        modifier = Modifier
            .height(48.dp)
            .handleKeyEvents(
                onLeft = onLeft,
                onRight = onRight,
            ),
        onSelect = onPlay,
        onLongSelect = onUnFavorite,
        shape = dynamicCinema.shapes.utility,
        focusedShape = dynamicCinema.shapes.utilityFocused,
        color = dynamicCinema.surfaces.contentHigh,
        focusedColor = dynamicCinema.focus.container,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContentColor = dynamicCinema.focus.content,
        focusedShadowElevation = 8.dp,
        focusedScale = dynamicCinema.focus.scale,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.ui_dashboard_featured_watch_now),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}

@Composable
private fun FeaturedPageIndicator(
    count: Int,
    current: Int,
    modifier: Modifier = Modifier,
) {
    val maxVisible = 7
    val window = remember(count, current) {
        if (count <= maxVisible) 0 until count
        else {
            val half = maxVisible / 2
            val start = (current - half).coerceIn(0, count - maxVisible)
            start until (start + maxVisible)
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (i in window) {
            val active = i == current
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(if (active) 20.dp else 8.dp)
                    .background(
                        color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}

private val TIME_FORMATTER = SimpleDateFormat("HH:mm", Locale.getDefault())

private fun buildMetaLine(groupName: String, no: String, recent: EpgProgrammeRecent?): String {
    val parts = mutableListOf<String>()
    if (groupName.isNotBlank()) parts += groupName
    if (no.isNotBlank()) parts += no
    val now = recent?.now
    if (now != null) {
        parts += "${TIME_FORMATTER.format(Date(now.startAt))}–${TIME_FORMATTER.format(Date(now.endAt))}"
    }
    return parts.joinToString(" · ")
}

private fun buildDescription(
    recent: EpgProgrammeRecent?,
    nowLabel: String,
    nextLabel: String,
    empty: String,
): String {
    val now = recent?.now ?: return empty
    val next = recent.next
    val nowText = "$nowLabel：${now.title}"
    return if (next != null) "$nowText　$nextLabel：${next.title}" else nowText
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardFavoriteListPreview() {
    MyTvTheme {
        AppScreen {
            DashboardFavoriteList(
                modifier = Modifier.padding(20.dp),
                channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
                epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
            )
        }
        PreviewWithLayoutGrids { }
    }
}
