package com.github.mytv.android.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.ImageProvider
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import com.github.mytv.android.MyTVApplication
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

private fun formatEndTime(timestamp: Long): String = if (timestamp == -1L) "--:--" else formatTime(timestamp)

private fun EpgProgramme.timeRange(): String = "${formatTime(startAt)}–${formatEndTime(endAt)}"

private fun programmeAction(context: Context, channel: Channel, programme: EpgProgramme): Action {
    val now = System.currentTimeMillis()
    if (now >= programme.startAt && (programme.endAt == -1L || now < programme.endAt)) {
        return actionStartActivity(HomeWidgetIntents.playChannel(context, channel))
    }
    return actionRunCallback<ToggleProgrammeReserveAction>(
        actionParametersOf(
            ReserveParameters.channel to channel.name,
            ReserveParameters.title to programme.title,
            ReserveParameters.startAt to programme.startAt,
            ReserveParameters.endAt to programme.endAt,
        )
    )
}

abstract class BaseHomeWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // DE 上下文里 WorkManager 无法初始化，Glance 的更新链路一并跳过
        if (MyTVApplication.isDeviceProtectedContext) return
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        HomeWidgetUpdater.scheduleSoon(context)
    }
}

class ContinueWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val channel = Configs.iptvChannelLastPlay.takeIf { it.name.isNotBlank() }
        val snapshot = HomeWidgetRepository.readSnapshot(context)
        val recent = channel?.let { HomeWidgetRepository.recentProgrammes(snapshot, it) }
        val logos = channel?.let { HomeWidgetImages.loadLogos(context, listOf(it)) }.orEmpty()
        val colors = homeWidgetColors(context)
        provideContent {
            val action = actionStartActivity(
                if (channel == null) HomeWidgetIntents.openApp(context)
                else HomeWidgetIntents.continueWatching(context)
            )
            HomeWidgetSurface(colors = colors, onClick = action) {
                if (channel == null) {
                    HomeWidgetEmpty(
                        title = context.getString(R.string.widget_continue_empty_title),
                        description = context.getString(R.string.widget_continue_empty_description),
                        actionLabel = context.getString(R.string.widget_open_app),
                        action = action,
                        colors = colors,
                    )
                } else if (LocalSize.current.width < 300.dp) {
                    ContinueCompact(channel, recent, logos[channel.hash], colors, action)
                } else {
                    ContinueWide(context, channel, recent, logos[channel.hash], colors, action)
                }
            }
        }
    }

    companion object {
        private val SMALL = DpSize(178.dp, 196.dp)
        private val WIDE = DpSize(368.dp, 196.dp)
    }
}

@Composable
private fun ContinueWide(
    context: Context,
    channel: Channel,
    recent: EpgProgrammeRecent?,
    logo: Bitmap?,
    colors: HomeWidgetColors,
    action: Action,
) {
    val now = recent?.now
    Column(modifier = GlanceModifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeWidgetLogo(channel, logo, 80.dp, colors, cornerRadius = 12.dp)
            Column(modifier = GlanceModifier.defaultWeight().padding(start = 14.dp)) {
                HomeWidgetText(
                    text = "${context.getString(R.string.ui_portrait_continue_watching)} · ${channel.name}",
                    color = colors.muted,
                )
                HomeWidgetText(
                    text = now?.title ?: channel.name,
                    modifier = GlanceModifier.padding(top = 2.dp),
                    color = colors.foreground,
                    size = 22.sp,
                    weight = FontWeight.Bold,
                )
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        if (now != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HomeWidgetText(formatTime(now.startAt), color = colors.muted, size = 12.sp)
                HomeWidgetProgress(
                    progress = now.progress(),
                    colors = colors,
                    modifier = GlanceModifier.defaultWeight().padding(horizontal = 10.dp),
                )
                HomeWidgetText(formatEndTime(now.endAt), color = colors.muted, size = 12.sp)
            }
            Spacer(GlanceModifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeWidgetPill(
                label = context.getString(R.string.ui_portrait_continue_play),
                icon = R.drawable.ic_widget_play,
                colors = colors,
                onClick = action,
            )
            recent?.next?.let { next ->
                HomeWidgetText(
                    text = "${context.getString(R.string.ui_dashboard_featured_up_next)} · ${next.title}",
                    modifier = GlanceModifier.defaultWeight().padding(start = 12.dp),
                    color = colors.muted,
                )
            }
        }
    }
}

@Composable
private fun ContinueCompact(
    channel: Channel,
    recent: EpgProgrammeRecent?,
    logo: Bitmap?,
    colors: HomeWidgetColors,
    action: Action,
) {
    val now = recent?.now
    Column(modifier = GlanceModifier.fillMaxSize().padding(16.dp)) {
        Row {
            HomeWidgetLogo(channel, logo, 64.dp, colors)
            Spacer(GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier.size(48.dp)
                    .background(colors.primary.provider())
                    .cornerRadius(24.dp)
                    .clickable(action),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(
                        HomeWidgetImages.icon(
                            androidx.glance.LocalContext.current,
                            R.drawable.ic_widget_play,
                            colors.onPrimary,
                        )
                    ),
                    contentDescription = null,
                    modifier = GlanceModifier.size(24.dp),
                )
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        HomeWidgetText(
            text = now?.title ?: channel.name,
            color = colors.foreground,
            size = 16.sp,
            weight = FontWeight.Bold,
            maxLines = 2,
        )
        if (now != null) {
            HomeWidgetText(
                text = now.timeRange(),
                modifier = GlanceModifier.padding(top = 2.dp, bottom = 10.dp),
                color = colors.muted,
                size = 12.sp,
            )
            HomeWidgetProgress(now.progress(), colors)
        }
    }
}

class ContinueWidgetReceiver : BaseHomeWidgetReceiver() {
    override val glanceAppWidget = ContinueWidget()
}

class FavoritesWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(368.dp, 196.dp),
            DpSize(368.dp, 300.dp),
            DpSize(368.dp, 404.dp),
            DpSize(368.dp, 508.dp),
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val favorites = if (Configs.iptvChannelFavoriteEnable) Configs.iptvChannelFavoriteList else emptyList()
        val snapshot = HomeWidgetRepository.readSnapshot(context)
        val logos = HomeWidgetImages.loadLogos(context, favorites.map { it.channel })
        val colors = homeWidgetColors(context)
        provideContent {
            HomeWidgetSurface(colors = colors) {
                Column(modifier = GlanceModifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    ListHeader(
                        title = context.getString(R.string.ui_dashboard_module_favorites),
                        actionLabel = context.getString(R.string.ui_portrait_view_all),
                        action = actionStartActivity(HomeWidgetIntents.openScreen(context, Screens.Favorites)),
                        colors = colors,
                    )
                    if (favorites.isEmpty()) {
                        HomeWidgetText(
                            text = context.getString(R.string.ui_portrait_favorites_empty_hint),
                            modifier = GlanceModifier.padding(12.dp),
                            color = colors.muted,
                            maxLines = 3,
                        )
                    } else {
                        LazyColumn(modifier = GlanceModifier.defaultWeight()) {
                            itemsIndexed(
                                items = favorites,
                                itemId = { _, item ->
                                    "${item.iptvSourceName}/${item.groupName}/${item.channel.name}"
                                        .hashCode().toLong()
                                },
                            ) { index, favorite ->
                                FavoriteRow(
                                    context = context,
                                    favorite = favorite,
                                    recent = HomeWidgetRepository.recentProgrammes(snapshot, favorite.channel),
                                    logo = logos[favorite.channel.hash],
                                    index = index,
                                    count = favorites.size,
                                    colors = colors,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListHeader(
    title: String,
    actionLabel: String,
    action: Action,
    colors: HomeWidgetColors,
    logo: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth()
            .height(if (logo == null) 48.dp else 56.dp)
            .padding(start = if (logo == null) 12.dp else 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        logo?.invoke()
        HomeWidgetText(
            text = title,
            modifier = GlanceModifier.defaultWeight().padding(start = if (logo == null) 0.dp else 12.dp),
            color = colors.foreground,
            size = 16.sp,
            weight = FontWeight.Medium,
        )
        HomeWidgetText(
            text = actionLabel,
            modifier = GlanceModifier.clickable(action).padding(horizontal = 12.dp, vertical = 8.dp),
            color = colors.primary,
        )
    }
}

@Composable
private fun FavoriteRow(
    context: Context,
    favorite: ChannelFavorite,
    recent: EpgProgrammeRecent,
    logo: Bitmap?,
    index: Int,
    count: Int,
    colors: HomeWidgetColors,
) {
    val channel = favorite.channel
    Column {
        HomeWidgetSegment(
            colors = colors,
            index = index,
            count = count,
            onClick = actionStartActivity(HomeWidgetIntents.playChannel(context, channel)),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeWidgetLogo(channel, logo, 64.dp, colors)
                Column(modifier = GlanceModifier.defaultWeight().padding(start = 16.dp)) {
                    HomeWidgetText(channel.name, color = colors.foreground, size = 16.sp, weight = FontWeight.Medium)
                    HomeWidgetText(
                        text = recent.now?.title ?: context.getString(R.string.ui_portrait_no_programme),
                        modifier = GlanceModifier.padding(top = 2.dp),
                        color = colors.muted,
                    )
                    recent.now?.let { now ->
                        if (Configs.uiShowEpgProgrammeProgress) {
                            HomeWidgetProgress(
                                progress = now.progress(),
                                colors = colors,
                                modifier = GlanceModifier.padding(top = 4.dp),
                                height = 3.dp,
                            )
                        }
                    }
                }
            }
        }
        if (index < count - 1) Spacer(GlanceModifier.height(2.dp))
    }
}

class FavoritesWidgetReceiver : BaseHomeWidgetReceiver() {
    override val glanceAppWidget = FavoritesWidget()
}

class GuideWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(
        setOf(DpSize(368.dp, 196.dp), DpSize(368.dp, 300.dp))
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val channel = HomeWidgetRepository.readGuideChannel(context, id)
        val snapshot = HomeWidgetRepository.readSnapshot(context)
        val programmes = channel?.let { HomeWidgetRepository.visibleProgrammes(snapshot, it) }.orEmpty()
        val logos = channel?.let { HomeWidgetImages.loadLogos(context, listOf(it)) }.orEmpty()
        val colors = homeWidgetColors(context)
        provideContent {
            HomeWidgetSurface(colors = colors) {
                if (channel == null) {
                    HomeWidgetEmpty(
                        title = context.getString(R.string.ui_dashboard_module_epg_guide),
                        description = context.getString(R.string.ui_portrait_no_channel),
                        actionLabel = context.getString(R.string.widget_open_app),
                        action = actionStartActivity(HomeWidgetIntents.openApp(context)),
                        colors = colors,
                    )
                } else {
                    Column(modifier = GlanceModifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                        ListHeader(
                            title = channel.name,
                            actionLabel = context.getString(R.string.ui_dashboard_module_epg_guide),
                            action = actionStartActivity(HomeWidgetIntents.openGuide(context, channel)),
                            colors = colors,
                            logo = { HomeWidgetLogo(channel, logos[channel.hash], 56.dp, colors) },
                        )
                        if (programmes.isEmpty()) {
                            HomeWidgetText(
                                text = context.getString(R.string.ui_portrait_epg_empty),
                                modifier = GlanceModifier.padding(16.dp),
                                color = colors.muted,
                            )
                        } else {
                            LazyColumn(modifier = GlanceModifier.defaultWeight()) {
                                itemsIndexed(
                                    items = programmes,
                                    itemId = { _, programme -> programme.startAt },
                                ) { index, programme ->
                                    GuideRow(
                                        context = context,
                                        channel = channel,
                                        programme = programme,
                                        index = index,
                                        count = programmes.size,
                                        colors = colors,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideRow(
    context: Context,
    channel: Channel,
    programme: EpgProgramme,
    index: Int,
    count: Int,
    colors: HomeWidgetColors,
) {
    val now = System.currentTimeMillis()
    val live = now >= programme.startAt && (programme.endAt == -1L || now < programme.endAt)
    val reserved = Configs.epgChannelReserveList.any { it.test(channel, programme) }
    Column {
        HomeWidgetSegment(
            colors = colors,
            index = index,
            count = count,
            onClick = programmeAction(context, channel, programme),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeWidgetText(formatTime(programme.startAt), color = colors.foreground)
                HomeWidgetText(
                    text = programme.title,
                    modifier = GlanceModifier.defaultWeight().padding(horizontal = 12.dp),
                    color = colors.foreground,
                    size = 16.sp,
                )
                HomeWidgetText(
                    text = context.getString(
                        when {
                            live -> R.string.ui_portrait_on_air
                            reserved -> R.string.ui_channel_info_reserved
                            else -> R.string.ui_channel_info_reserve
                        }
                    ),
                    color = if (live || reserved) colors.primary else colors.muted,
                    weight = if (live) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
        if (index < count - 1) Spacer(GlanceModifier.height(2.dp))
    }
}

class GuideWidgetReceiver : BaseHomeWidgetReceiver() {
    override val glanceAppWidget = GuideWidget()
}

class RecentWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(
        setOf(DpSize(368.dp, 92.dp), DpSize(463.dp, 92.dp))
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val historyEnabled = Configs.iptvChannelHistoryEnable
        val history = if (historyEnabled) Configs.iptvChannelHistoryList else emptyList()
        val logos = HomeWidgetImages.loadLogos(context, history.take(5))
        val colors = homeWidgetColors(context)
        provideContent {
            val emptyAction = if (historyEnabled) HomeWidgetIntents.openApp(context)
            else HomeWidgetIntents.openSettings(context)
            HomeWidgetSurface(colors = colors, onClick = actionStartActivity(emptyAction)) {
                if (history.isEmpty()) {
                    Box(modifier = GlanceModifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.CenterStart) {
                        HomeWidgetText(
                            text = context.getString(
                                if (historyEnabled) R.string.widget_recent_empty
                                else R.string.widget_recent_history_disabled
                            ),
                            color = colors.muted,
                            maxLines = 2,
                        )
                    }
                } else {
                    val count = if (LocalSize.current.width >= 420.dp) 5 else 4
                    val channels = history.take(count)
                    Row(modifier = GlanceModifier.fillMaxSize().padding(8.dp)) {
                        channels.forEachIndexed { index, channel ->
                            RecentTile(
                                context = context,
                                channel = channel,
                                logo = logos[channel.hash],
                                colors = colors,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                            if (index < count - 1) Spacer(GlanceModifier.width(8.dp))
                        }
                        repeat(count - channels.size) {
                            Spacer(GlanceModifier.defaultWeight())
                            if (it < count - channels.size - 1) Spacer(GlanceModifier.width(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTile(
    context: Context,
    channel: Channel,
    logo: Bitmap?,
    colors: HomeWidgetColors,
    modifier: GlanceModifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.inset.provider())
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(HomeWidgetIntents.playChannel(context, channel)))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(GlanceModifier.defaultWeight())
        HomeWidgetLogo(channel, logo, 64.dp, colors)
        HomeWidgetText(
            text = channel.name,
            modifier = GlanceModifier.padding(top = 6.dp),
            color = colors.foreground,
            size = 12.sp,
        )
        Spacer(GlanceModifier.defaultWeight())
    }
}

class RecentWidgetReceiver : BaseHomeWidgetReceiver() {
    override val glanceAppWidget = RecentWidget()
}

class ShortcutsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val colors = homeWidgetColors(context)
        provideContent {
            HomeWidgetSurface(colors = colors) {
                Row(modifier = GlanceModifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Shortcut(
                        label = context.getString(R.string.ui_dashboard_module_live),
                        icon = R.drawable.ic_widget_live,
                        colors = colors,
                        emphasized = true,
                        action = actionStartActivity(HomeWidgetIntents.continueWatching(context)),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Shortcut(
                        label = context.getString(R.string.ui_dashboard_module_all_channels),
                        icon = R.drawable.ic_widget_grid,
                        colors = colors,
                        emphasized = false,
                        action = actionStartActivity(HomeWidgetIntents.openScreen(context, Screens.Channels)),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Shortcut(
                        label = context.getString(R.string.ui_dashboard_module_epg_guide),
                        icon = R.drawable.ic_widget_guide,
                        colors = colors,
                        emphasized = false,
                        action = actionStartActivity(HomeWidgetIntents.openGuide(context)),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Shortcut(
                        label = context.getString(R.string.ui_dashboard_module_search),
                        icon = R.drawable.ic_widget_search,
                        colors = colors,
                        emphasized = false,
                        action = actionStartActivity(HomeWidgetIntents.openScreen(context, Screens.Search)),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Shortcut(
    label: String,
    icon: Int,
    colors: HomeWidgetColors,
    emphasized: Boolean,
    action: Action,
    modifier: GlanceModifier,
) {
    val context = androidx.glance.LocalContext.current
    Column(
        modifier = modifier.fillMaxSize().clickable(action),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = GlanceModifier.size(56.dp)
                .background(colors.inset.provider())
                .cornerRadius(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(
                    HomeWidgetImages.icon(context, icon, if (emphasized) colors.primary else colors.foreground)
                ),
                contentDescription = null,
                modifier = GlanceModifier.size(24.dp),
            )
        }
        HomeWidgetText(
            text = label,
            modifier = GlanceModifier.padding(top = 4.dp),
            color = colors.muted,
            size = 12.sp,
            maxLines = 2,
        )
    }
}

class ShortcutsWidgetReceiver : BaseHomeWidgetReceiver() {
    override val glanceAppWidget = ShortcutsWidget()
}
