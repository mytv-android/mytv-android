package com.github.mytv.android.ui.screen.epgguide.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.github.mytv.android.ui.utils.rememberProgrammeClock
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.ProgrammeImage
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
    val context = LocalContext.current
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val now by rememberProgrammeClock(program?.startAt, program?.endAt)
    val isLive = program != null && now >= program.startAt && now < program.endAt
    val isPast = program != null && program.endAt <= now
    val isFuture = program != null && program.startAt > now

    val canPlayback = remember(channel, isPast) {
        isPast && channel?.lineList?.any { it.supportPlayback } == true
    }
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val portrait = isPortraitLayout()
    // 节目图：没图或加载失败时不占位，弹窗布局同原来
    val programIcon = program?.icon
    var programIconFailed by remember(programIcon) { mutableStateOf(false) }
    val showProgramImage = programIcon != null && !programIconFailed

    MaterialSurface(
        modifier = modifier
            // 手机上固定 720dp 会顶满甚至溢出屏幕；改为屏宽 1/3 居中，窄屏也有余量。
            // 横屏有节目图时再加 216dp（192 图栏 + 24 间距），右列仍是原宽（960dp 屏上 216）。
            .then(
                if (showProgramImage && !portrait) {
                    Modifier.width((LocalConfiguration.current.screenWidthDp / 3f).dp + 216.dp)
                } else {
                    Modifier.fillMaxWidth(if (portrait) 0.92f else 1f / 3f)
                }
            )
            .padding(horizontal = 24.dp, vertical = 16.dp),
        shape = dynamicCinema.shapes.panel,
        color = dynamicCinema.state.card.copy(alpha = dynamicCinema.alpha.panel),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 18.dp,
    ) {
        // 横屏有节目图时左侧加 192×108 图栏，与右列间距 24、顶端对齐，右列保持原宽；无图时只有右列，布局同原来
        Row(
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (showProgramImage && !portrait && programIcon != null) {
                ProgrammeImage(
                    url = programIcon,
                    shape = dynamicCinema.shapes.item,
                    modifier = Modifier.size(width = 192.dp, height = 108.dp),
                    onError = { programIconFailed = true },
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (program != null) {
                    // 竖屏：节目图放在内容列最上方，占满宽度、16:9
                    if (showProgramImage && portrait && programIcon != null) {
                        ProgrammeImage(
                            url = programIcon,
                            shape = dynamicCinema.shapes.item,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f),
                            onError = { programIconFailed = true },
                        )
                    }

                    // ── Header: channel avatar + channel name + status badge ──
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (channel != null) {
                            ChannelLogo(
                                channelProvider = { channel },
                                modifier = Modifier.width(64.dp),
                            )
                        }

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
                                text = "${timeFormat.format(program.startAt)}–${timeFormat.format(program.endAt)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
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
                            shape = dynamicCinema.shapes.item,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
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
                                            if (program.isLive()) onWatchLive(channel)
                                            onDismissRequest()
                                        },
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
                                            if (program.startAt > System.currentTimeMillis()) onReserve(channel, program)
                                            onDismissRequest()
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
                                            if (program.endAt <= System.currentTimeMillis()) onPlayback(channel, program)
                                            onDismissRequest()
                                        },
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

                        if (isFuture && channel != null) {
                            SecondaryActionButton(
                                modifier = Modifier.fillMaxWidth(),
                                text = stringResource(R.string.ui_epg_guide_add_to_calendar),
                                icon = Filled.Add,
                                onClick = {
                                    val intent = Intent(
                                        Intent.ACTION_INSERT,
                                        CalendarContract.Events.CONTENT_URI,
                                    ).apply {
                                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, program.startAt)
                                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, program.endAt)
                                        putExtra(
                                            CalendarContract.Events.TITLE,
                                            "${channel.name} - ${program.title}",
                                        )
                                        putExtra(
                                            CalendarContract.Events.DESCRIPTION,
                                            program.description.orEmpty(),
                                        )
                                    }
                                    try {
                                        context.startActivity(intent)
                                        onDismissRequest()
                                    } catch (_: ActivityNotFoundException) {
                                        Snackbar.show(
                                            context.getString(R.string.ui_epg_guide_calendar_unavailable)
                                        )
                                    }
                                },
                            )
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
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 节目状态标签：直播 primary；可预约 已选色；可回看 中性底 */
@Composable
private fun StatusBadge(
    isLive: Boolean,
    isFuture: Boolean,
    canPlayback: Boolean,
    dynamicCinema: com.github.mytv.android.ui.theme.DynamicCinemaTokens,
) {
    when {
        // 徽标不可聚焦，因此不占用 focus 配色：弹窗里唯一该长得像焦点的是当前聚焦的按钮。
        isLive -> Tag(
            text = stringResource(R.string.ui_epg_guide_live),
            size = TagSize.Large,
            colors = TagDefaults.colors(
                containerColor = dynamicCinema.state.live,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        )
        isFuture -> Tag(
            text = stringResource(R.string.ui_epg_guide_reserve),
            size = TagSize.Large,
            colors = TagDefaults.colors(
                containerColor = dynamicCinema.state.selected,
                contentColor = dynamicCinema.state.onSelected,
            ),
        )
        canPlayback -> Tag(
            text = stringResource(R.string.ui_epg_guide_playback),
            size = TagSize.Large,
        )
    }
}

/** 主操作：filled primary，聚焦反色；全圆，不缩放、不描边 */
@Composable
private fun PrimaryActionButton(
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
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.pill,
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
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

/** 次操作：tonal secondaryContainer，聚焦反色 */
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
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.pill,
    ) {
        // 与主按钮、不支持回看提示一样整行居中
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            MaterialIcon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** 不支持回看时的说明胶囊，代替不可用的按钮 */
@Composable
private fun DisabledHint(
    text: String,
    modifier: Modifier = Modifier,
) {
    MaterialSurface(
        modifier = modifier,
        shape = LocalDynamicCinemaTokens.current.shapes.pill,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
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
