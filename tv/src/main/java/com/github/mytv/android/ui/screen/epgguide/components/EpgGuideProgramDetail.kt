package com.github.mytv.android.ui.screen.epgguide.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screen.epgguide.EpgGuideFocus
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.isPortraitLayout
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpgGuideProgramDetail(
    modifier: Modifier = Modifier,
    channel: Channel? = null,
    program: EpgProgramme?,
    isReserved: Boolean = false,
    onPlayback: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onReserve: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onWatchLive: (Channel) -> Unit = {},
    onDismissRequest: () -> Unit = {}
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val isLive = remember(program) { program?.isLive() == true }
    val now = System.currentTimeMillis()
    val isPast = remember(program) { program != null && program.endAt < now }
    val isFuture = remember(program) { program != null && program.startAt > now }

    val canPlayback = remember(channel, isPast) {
        isPast && channel?.lineList?.any { it.playbackType != null } == true
    }
    val dynamicCinema = LocalDynamicCinemaTokens.current

    MaterialSurface(
        modifier = modifier
            // 手机上固定 720dp 会顶满甚至溢出屏幕；改为屏宽 1/3 居中，窄屏也有余量。
            .fillMaxWidth(if (isPortraitLayout()) 0.92f else 1f / 3f)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        shape = RoundedCornerShape(28.dp),
        color = dynamicCinema.surfaces.overlay.copy(alpha = 0.78f),
        tonalElevation = 0.dp,
        shadowElevation = 18.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (program != null) {
                // ── Header: channel avatar + channel name + status badge ──
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChannelAvatar(channelName = channel?.name.orEmpty())

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = channel?.name.orEmpty().ifBlank { "—" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${timeFormat.format(program.startAt)} – ${timeFormat.format(program.endAt)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    StatusBadge(
                        isLive = isLive,
                        isFuture = isFuture,
                        canPlayback = canPlayback,
                        dynamicCinema = dynamicCinema,
                    )
                }

                // ── Programme title (hero text) ──
                Text(
                    text = program.title,
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // ── Description panel ──
                if (!program.description.isNullOrBlank()) {
                    MaterialSurface(
                        shape = RoundedCornerShape(18.dp),
                        color = dynamicCinema.surfaces.content.copy(alpha = 0.6f),
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        ),
                    ) {
                        Text(
                            text = program.description!!,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // ── Action row ──
                // 1/3 屏宽下并排放不下两个按钮，改为纵向堆叠、各自占满宽度。
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when {
                        isLive -> {
                            if (channel != null) {
                                PrimaryActionButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = stringResource(R.string.ui_epg_guide_play_now),
                                    icon = Filled.PlayArrow,
                                    onClick = {
                                        onWatchLive(channel)
                                        onDismissRequest()
                                    },
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        isFuture -> {
                            if (channel != null) {
                                PrimaryActionButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = if (isReserved) {
                                        stringResource(R.string.ui_epg_guide_reserve_cancel)
                                    } else {
                                        stringResource(R.string.ui_epg_guide_reserve)
                                    },
                                    icon = if (isReserved) Filled.Close else Filled.Add,
                                    onClick = {
                                        onReserve(channel, program)
                                        onDismissRequest()
                                    },
                                    containerColor = if (isReserved) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    contentColor = if (isReserved) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                )
                            }
                        }
                        isPast && canPlayback -> {
                            if (channel != null) {
                                PrimaryActionButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = stringResource(R.string.ui_epg_guide_playback),
                                    icon = Filled.RestartAlt,
                                    onClick = {
                                        onPlayback(channel, program)
                                        onDismissRequest()
                                    },
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                        isPast && !canPlayback -> {
                            DisabledHint(
                                modifier = Modifier.fillMaxWidth(),
                                text = stringResource(R.string.ui_epg_guide_playback_unsupported),
                            )
                        }
                    }

                    SecondaryActionButton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusOnLaunched(),
                        text = stringResource(R.string.ui_epg_guide_close),
                        icon = Filled.Close,
                        onClick = onDismissRequest,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.ui_epg_guide_select_program),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
        }
    }
}

/** Channel avatar — colored disc with the first character of the channel name. */
@Composable
private fun ChannelAvatar(channelName: String) {
    val initial = channelName.firstOrNull()?.uppercaseChar()?.toString() ?: "·"
    // Pick a stable color from the name hash so different channels get different hues.
    val palette = listOf(
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer,
    )
    val (bg, fg) = palette[(channelName.hashCode().and(Int.MAX_VALUE)) % palette.size]

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
    }
}

/** Right-aligned status badge for the programme state. */
@Composable
private fun StatusBadge(
    isLive: Boolean,
    isFuture: Boolean,
    canPlayback: Boolean,
    dynamicCinema: com.github.mytv.android.ui.theme.DynamicCinemaTokens,
) {
    when {
        // 徽标不可聚焦，因此不占用 focus 配色（见 EpgGuideFocus 契约）：
        // 弹窗里唯一该长得像焦点的是当前聚焦的按钮。
        isLive -> Tag(
            text = stringResource(R.string.ui_epg_guide_live),
            size = TagSize.Large,
            colors = TagDefaults.colors(
                containerColor = dynamicCinema.surfaces.contentHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        )
        isFuture -> Tag(
            text = stringResource(R.string.ui_epg_guide_reserve),
            size = TagSize.Large,
            colors = TagDefaults.colors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        )
        canPlayback -> Tag(
            text = stringResource(R.string.ui_epg_guide_playback),
            size = TagSize.Large,
            colors = TagDefaults.colors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
        )
    }
}

/** Full-width primary action with stronger color and larger tap target. */
@Composable
private fun PrimaryActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = modifier,
        onSelect = onClick,
        isFocusable = true,
        color = containerColor,
        contentColor = contentColor,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        border = EpgGuideFocus.selectedBorder,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = EpgGuideFocus.restShape,
        focusedShape = EpgGuideFocus.focusedShape,
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = EpgGuideFocus.restShadow,
        focusedShadowElevation = EpgGuideFocus.focusedShadow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            MaterialIcon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = text,
                modifier = Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Tonal secondary button (Close). */
@Composable
private fun SecondaryActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = modifier,
        onSelect = onClick,
        isFocusable = true,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        border = EpgGuideFocus.restBorder,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = EpgGuideFocus.restShape,
        focusedShape = EpgGuideFocus.focusedShape,
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = EpgGuideFocus.restShadow,
        focusedShadowElevation = EpgGuideFocus.focusedShadow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MaterialIcon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Grey hint pill shown when playback is unsupported — replaces the disabled action button. */
@Composable
private fun DisabledHint(
    text: String,
    modifier: Modifier = Modifier,
) {
    MaterialSurface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview
@Composable
private fun EpgGuideProgramDetailPreview() {
    MyTvTheme {
        EpgGuideProgramDetail(
            channel = Channel.EXAMPLE,
            program = EpgProgramme(
                title = "Chicago Fire",
                startAt = System.currentTimeMillis() - 3600000,
                endAt = System.currentTimeMillis() + 3600000,
                description = "As the firefighters, rescue squad and paramedics of Chicago Firehouse 51 run to danger, their choices mean the difference between life and death."
            )
        )
    }
}
