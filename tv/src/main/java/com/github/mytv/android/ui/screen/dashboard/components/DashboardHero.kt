package com.github.mytv.android.ui.screen.dashboard.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/**
 * Dashboard hero surface -- the single Transformative moment in the app.
 *
 * Shows the most relevant next watching opportunity using existing channel,
 * favorite, history, and EPG data. No poster asset dependency.
 */
@Composable
fun DashboardHero(
    modifier: Modifier = Modifier,
    channel: Channel?,
    currentProgramme: EpgProgrammeRecent? = null,
    onPlay: (Channel) -> Unit,
    onFavoriteToggle: (Channel) -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        onSelect = { channel?.let(onPlay) },
        onLongSelect = { channel?.let(onFavoriteToggle) },
        color = dynamicCinema.surfaces.hero,
        contentColor = dynamicCinema.surfaces.heroContent,
        shape = dynamicCinema.shapes.hero,
        focusedShape = dynamicCinema.shapes.heroFocused,
        focusedScale = dynamicCinema.focus.scale,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        0f to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                        0.6f to Color.Transparent,
                        1f to MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.22f),
                    )
                )
        ) {
            Column(modifier = Modifier.padding(30.dp)) {
                Text(
                    text = channel?.name.ifNullOrBlank("选择一个频道开始观看"),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = currentProgramme?.now?.title.ifNullOrBlank("打开直播、节目单或频道列表继续"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (channel == null) "浏览频道" else "播放",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}

private fun String?.ifNullOrBlank(fallback: String): String =
    if (this.isNullOrBlank()) fallback else this
