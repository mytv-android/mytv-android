package top.yogiczy.mytv.tv.ui.screen.epgguide.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import top.yogiczy.mytv.tv.ui.material.Tag
import top.yogiczy.mytv.tv.ui.material.TagDefaults
import top.yogiczy.mytv.tv.ui.material.TagSize
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpgGuideProgramDetail(
    modifier: Modifier = Modifier,
    channel: Channel? = null,
    program: EpgProgramme?,
    onDismissRequest: () -> Unit = {}
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val isLive = remember(program) { program?.isLive() == true }
    val now = System.currentTimeMillis()
    val isPast = remember(program) { program != null && program.endAt < now }
    val isFuture = remember(program) { program != null && program.startAt > now }
    
    val canPlayback = remember(channel, isPast) {
        // Simple heuristic: if it's past and the channel has playback lines
        isPast && channel?.lineList?.any { it.playbackType != null } == true
    }
    val dynamicCinema = LocalDynamicCinemaTokens.current

    MaterialSurface(
        modifier = modifier
            .fillMaxWidth(0.85f)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        shape = RoundedCornerShape(32.dp),
        color = dynamicCinema.surfaces.overlay,
        tonalElevation = 0.dp,
        shadowElevation = 18.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (program != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    channel?.name?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (isLive) {
                        // Live uses focus container role — current/active signal
                        Tag(
                            text = stringResource(R.string.ui_epg_guide_live),
                            size = TagSize.Large,
                            colors = TagDefaults.colors(
                                containerColor = dynamicCinema.focus.container,
                                contentColor = dynamicCinema.focus.content,
                            ),
                        )
                    } else if (isFuture) {
                        Tag(
                            text = stringResource(R.string.ui_epg_guide_reserve),
                            size = TagSize.Large,
                            colors = TagDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                        )
                    } else {
                        Tag(
                            text = stringResource(R.string.ui_epg_guide_playback),
                            size = TagSize.Large,
                            colors = TagDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                        )
                    }
                }

                Text(
                    text = program.title,
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DetailMetaChip(text = "${timeFormat.format(program.startAt)} - ${timeFormat.format(program.endAt)}")
                    if (isPast) {
                        DetailMetaChip(
                            text = if (canPlayback) {
                                stringResource(R.string.ui_epg_guide_playback)
                            } else {
                                stringResource(R.string.ui_epg_guide_playback_unsupported)
                            },
                        )
                    }
                }

                if (!program.description.isNullOrBlank()) {
                    // Description uses content surface role for tonal grouping
                    MaterialSurface(
                        shape = RoundedCornerShape(24.dp),
                        color = dynamicCinema.surfaces.content,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f),
                        ),
                    ) {
                        Text(
                            text = program.description!!,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (isLive) {
                        MenuButton(
                            text = stringResource(R.string.ui_epg_guide_play_now),
                            icon = Filled.PlayArrow,
                            onClick = { /* TODO */ onDismissRequest() },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else if (isFuture) {
                        MenuButton(
                            text = stringResource(R.string.ui_epg_guide_reserve),
                            icon = Filled.Add,
                            onClick = { /* TODO */ onDismissRequest() },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    } else if (isPast) {
                        if (canPlayback) {
                            MenuButton(
                                text = stringResource(R.string.ui_epg_guide_playback),
                                icon = Filled.RestartAlt,
                                onClick = { /* TODO */ onDismissRequest() },
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        } else {
                            DetailMetaChip(text = stringResource(R.string.ui_epg_guide_playback_unsupported))
                        }
                    }

                    MenuButton(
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

@Composable
private fun DetailMetaChip(
    text: String,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    MaterialSurface(
        shape = RoundedCornerShape(18.dp),
        color = dynamicCinema.surfaces.content,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun MenuButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = Modifier.handleKeyEvents(onSelect = onClick),
        isFocusable = true,
        color = containerColor,
        contentColor = contentColor,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = RoundedCornerShape(20.dp),
        focusedShape = RoundedCornerShape(24.dp),
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = 0.dp,
        focusedShadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MaterialIcon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Preview
@Composable
private fun EpgGuideProgramDetailPreview() {
    MyTvTheme {
        EpgGuideProgramDetail(
            program = EpgProgramme(
                title = "Chicago Fire",
                startAt = System.currentTimeMillis() - 3600000,
                endAt = System.currentTimeMillis() + 3600000,
                description = "As the firefighters, rescue squad and paramedics of Chicago Firehouse 51 run to danger, their choices mean the difference between life and death."
            )
        )
    }
}
