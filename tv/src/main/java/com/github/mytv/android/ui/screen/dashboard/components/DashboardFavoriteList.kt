package com.github.mytv.android.ui.screen.dashboard.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemPreview
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.handleKeyEvents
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
    toLiveScreen: () -> Unit = {},
    autoSwitchIntervalMillis: Long = 4000L,
) {
    val channelFavoriteList = channelFavoriteListProvider()
    val count = channelFavoriteList.count()

    // 没有收藏：英雄卡位置换成引导卡，按钮复用首页「直播」导航
    if (count == 0) {
        DashboardEmptyHero(
            modifier = modifier,
            onEnterLive = toLiveScreen,
        )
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

    Box(modifier = modifier.fillMaxWidth()) {
        if (DevicePerformance.isLowPerformance) {
            val safeIdx = currentItem.coerceIn(0, count - 1)
            val favorite = channelFavoriteList[safeIdx]
            FeaturedHeroCard(
                channel = favorite.channel,
                groupName = favorite.groupName,
                positionLabel = "${safeIdx + 1} / $count",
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
                    positionLabel = "${safeIdx + 1} / $count",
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
                    .padding(end = 24.dp, bottom = 28.dp),
            )
        }
    }
}

/**
 * 英雄卡：中性容器压住画面（开启频道预览时铺预览帧），圆角 20；
 * 主题色只落在时间、进度和主按钮上，台标放右上角的深色底板（有预览帧时不垫底板）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeaturedHeroCard(
    channel: Channel,
    groupName: String,
    positionLabel: String,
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
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    var hasPreview by remember(channel) { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .handleKeyEvents(
                onLeft = onLeft,
                onRight = onRight,
            ),
        shape = dynamicCinema.shapes.hero,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        // 预览帧与台标开关保持原来的联动：关闭台标时不取预览
        ChannelsChannelItemPreview(
            modifier = Modifier.fillMaxSize(),
            channelProvider = { channel },
            isShowPreviewProvider = { Configs.uiShowChannelLogo },
            onPreviewChanged = { hasPreview = it },
        )

        // 中性容器渐变压住画面左侧；透明端用同色 alpha=0，避免和 Color.Transparent 插值出灰边
        val scrimColor = dynamicCinema.state.card
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to scrimColor.copy(alpha = 0.97f),
                        0.5f to scrimColor.copy(alpha = 0.9f),
                        0.82f to scrimColor.copy(alpha = 0f),
                    ),
                ),
        )

        // 有预览帧时台标直接压在画面上，不垫深色底板
        ChannelLogo(
            channelProvider = { channel },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(20.dp)
                .width(120.dp),
            plate = !hasPreview,
        )

        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(0.64f)
                .padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 22.dp),
        ) {
            Text(
                text = buildMetaLine(
                    favoritesLabel = stringResource(R.string.ui_dashboard_module_favorites),
                    positionLabel = positionLabel,
                    groupName = groupName,
                ),
                style = MaterialTheme.typography.labelLarge,
                color = secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = channel.name,
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.headlineMediumEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val now = recent?.now
            if (now != null) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "${TIME_FORMATTER.format(Date(now.startAt))}–${TIME_FORMATTER.format(Date(now.endAt))}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = now.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (Configs.uiShowEpgProgrammeProgress) {
                    ProgressBar(
                        progress = now.progress(),
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .width(180.dp)
                            .height(4.dp),
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.ui_dashboard_featured_no_program),
                    modifier = Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryColor,
                )
            }

            recent?.next?.let { next ->
                Text(
                    text = "${stringResource(R.string.ui_dashboard_featured_up_next)}：${next.title}",
                    modifier = Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            FeaturedCtaButton(
                text = stringResource(R.string.ui_dashboard_featured_watch_now),
                onPlay = onPlay,
                onUnFavorite = onUnFavorite,
                onLeft = onLeft,
                onRight = onRight,
                onFocusChanged = onCtaFocusChanged,
            )
        }
    }
}

/** 没有收藏时的引导卡：中性 12dp 方块里的图标 + 标题 + 说明 + 「进入直播」 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DashboardEmptyHero(
    modifier: Modifier = Modifier,
    onEnterLive: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f),
        shape = dynamicCinema.shapes.hero,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f),
                        dynamicCinema.shapes.item,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Outlined.LiveTv,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.ui_dashboard_empty_title),
                modifier = Modifier.padding(top = 18.dp),
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            Text(
                text = stringResource(R.string.ui_dashboard_empty_desc),
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.weight(1f))

            FeaturedCtaButton(
                text = stringResource(R.string.ui_dashboard_empty_action),
                onPlay = onEnterLive,
                onUnFavorite = {},
                onLeft = null,
                onRight = null,
                onFocusChanged = {},
            )
        }
    }
}

/** 首页唯一的实心主按钮：静止 primary，聚焦反色，不缩放 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeaturedCtaButton(
    text: String,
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
        shape = dynamicCinema.shapes.pill,
        color = MaterialTheme.colorScheme.primary,
        focusedColor = dynamicCinema.focus.container,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        focusedContentColor = dynamicCinema.focus.content,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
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
                text = text,
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

/** 页码点：6dp 小圆点，当前页用前景色 */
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
                    .size(6.dp)
                    .background(
                        color = if (active) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}

private val TIME_FORMATTER = SimpleDateFormat("HH:mm", Locale.getDefault())

private fun buildMetaLine(favoritesLabel: String, positionLabel: String, groupName: String): String {
    val parts = mutableListOf("$favoritesLabel $positionLabel")
    if (groupName.isNotBlank()) parts += groupName
    return parts.joinToString(" · ")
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
