package com.github.mytv.android.widget

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.ImageProvider
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.github.mytv.core.data.entities.channel.Channel

@Composable
internal fun HomeWidgetSurface(
    colors: HomeWidgetColors,
    modifier: GlanceModifier = GlanceModifier,
    onClick: Action? = null,
    content: @Composable () -> Unit,
) {
    var surfaceModifier = modifier
        .fillMaxSize()
        .background(colors.card.provider())
        .cornerRadius(homeWidgetCornerRadius(LocalContext.current))
    if (onClick != null) surfaceModifier = surfaceModifier.clickable(onClick)
    Box(modifier = surfaceModifier) { content() }
}

@Composable
internal fun HomeWidgetText(
    text: String,
    modifier: GlanceModifier = GlanceModifier,
    color: Color,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier,
        style = TextStyle(color = color.provider(), fontSize = size, fontWeight = weight),
        maxLines = maxLines,
    )
}

@Composable
internal fun HomeWidgetLogo(
    channel: Channel,
    bitmap: Bitmap?,
    width: Dp,
    colors: HomeWidgetColors,
    modifier: GlanceModifier = GlanceModifier,
    cornerRadius: Dp = 8.dp,
) {
    Box(
        modifier = modifier
            .width(width)
            .height(width * 9f / 16f)
            .background(colors.plate.provider())
            .cornerRadius(cornerRadius)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = channel.name,
                modifier = GlanceModifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            HomeWidgetText(
                text = channel.no,
                color = colors.onPlate,
                size = 16.sp,
                weight = FontWeight.Bold,
            )
        }
    }
}

@Composable
internal fun HomeWidgetProgress(
    progress: Float,
    colors: HomeWidgetColors,
    modifier: GlanceModifier = GlanceModifier,
    height: Dp = 4.dp,
) {
    LinearProgressIndicator(
        progress = progress.coerceIn(0f, 1f),
        modifier = modifier.fillMaxWidth().height(height).cornerRadius(height / 2f),
        color = colors.primary.provider(),
        backgroundColor = colors.track.provider(),
    )
}

@Composable
internal fun HomeWidgetPill(
    label: String,
    icon: Int?,
    colors: HomeWidgetColors,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
) {
    val context = LocalContext.current
    Row(
        modifier = modifier
            .height(40.dp)
            .background(colors.primary.provider())
            .cornerRadius(20.dp)
            .clickable(onClick)
            .padding(horizontal = if (icon == null) 20.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(
                provider = ImageProvider(HomeWidgetImages.icon(context, icon, colors.onPrimary)),
                contentDescription = null,
                modifier = GlanceModifier.size(18.dp),
            )
            Box(GlanceModifier.width(8.dp)) {}
        }
        HomeWidgetText(
            text = label,
            color = colors.onPrimary,
            weight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun HomeWidgetSegment(
    colors: HomeWidgetColors,
    index: Int,
    count: Int,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    content: @Composable () -> Unit,
) {
    val radius = if (index == 0 || index == count - 1) 16.dp else 4.dp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.inset.provider())
            .cornerRadius(radius)
            .clickable(onClick),
    ) {
        content()
    }
}

@Composable
internal fun HomeWidgetEmpty(
    title: String,
    description: String,
    actionLabel: String? = null,
    action: Action? = null,
    colors: HomeWidgetColors,
) {
    Column(modifier = GlanceModifier.fillMaxSize().padding(16.dp)) {
        HomeWidgetText(title, color = colors.foreground, size = 16.sp, weight = FontWeight.Medium)
        HomeWidgetText(
            description,
            modifier = GlanceModifier.padding(top = 4.dp),
            color = colors.muted,
            maxLines = 2,
        )
        if (actionLabel != null && action != null) {
            Column(modifier = GlanceModifier.fillMaxSize().padding(top = 12.dp)) {
                HomeWidgetPill(actionLabel, null, colors, action)
            }
        }
    }
}
