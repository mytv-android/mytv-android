@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.R

/** 某个节目相对「现在」的状态，决定尾部标签与点按动作 */
enum class ProgrammeState { PAST_PLAYABLE, PAST, LIVE, FUTURE, FUTURE_RESERVED }

fun programmeState(
    programme: EpgProgramme,
    now: Long,
    supportPlayback: Boolean,
    isReserved: Boolean,
): ProgrammeState = when {
    now >= programme.startAt && now < programme.endAt -> ProgrammeState.LIVE
    programme.endAt <= now -> if (supportPlayback) ProgrammeState.PAST_PLAYABLE else ProgrammeState.PAST
    isReserved -> ProgrammeState.FUTURE_RESERVED
    else -> ProgrammeState.FUTURE
}

/**
 * 节目分段列表。播放页节目单 Tab 与节目指南共用。
 * 选中态（secondaryContainer + 16dp 圆角）给「正在看的那个节目」：回看中是回看节目，否则是直播节目。
 * 尾部是只读标签，点击整行交给 [onClick]，由调用方按 [ProgrammeState] 决定动作。
 */
@Composable
fun PortraitProgrammeList(
    modifier: Modifier = Modifier,
    programmes: List<EpgProgramme>,
    supportPlayback: Boolean,
    isReserved: (EpgProgramme) -> Boolean,
    isWatching: (EpgProgramme) -> Boolean,
    onClick: (EpgProgramme, ProgrammeState) -> Unit,
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val listState = rememberLazyListState()
    LaunchedEffect(programmes) {
        val index = programmes.indexOfFirst(isWatching)
        listState.scrollToItem((index - 1).coerceAtLeast(0))
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        itemsIndexed(programmes) { index, programme ->
            val now = System.currentTimeMillis()
            val state = programmeState(programme, now, supportPlayback, isReserved(programme))
            val selected = isWatching(programme)
            val colors = MaterialTheme.colorScheme
            PortraitPressable(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                corners = if (selected) SegmentedSelectedCorners else segmentedCorners(index, programmes.size),
                pressedCorners = SegmentedSelectedCorners,
                color = if (selected) colors.secondaryContainer else portraitContainerColor(),
                contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
                onClick = { onClick(programme, state) },
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = timeFormat.format(programme.startAt),
                        modifier = Modifier.width(44.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = programme.title,
                        modifier = Modifier.weight(1f),
                        style = if (selected) MaterialTheme.typography.bodyLarge.emphasized()
                        else MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ProgrammeStateLabel(state)
                }
            }
        }
    }
}

@Composable
private fun ProgrammeStateLabel(state: ProgrammeState) {
    val colors = MaterialTheme.colorScheme
    val labelModifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
    when (state) {
        ProgrammeState.LIVE -> Text(
            text = stringResource(R.string.ui_portrait_on_air),
            style = MaterialTheme.typography.labelMedium.emphasized(),
            color = colors.onPrimary,
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.primary)
                .then(labelModifier),
        )
        ProgrammeState.PAST_PLAYABLE -> Text(
            text = stringResource(R.string.ui_epg_guide_playback),
            style = MaterialTheme.typography.labelLarge,
            color = colors.primary,
        )
        ProgrammeState.FUTURE -> Text(
            text = stringResource(R.string.ui_channel_info_reserve),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier
                .border(BorderStroke(1.dp, colors.outline), CircleShape)
                .then(labelModifier),
        )
        ProgrammeState.FUTURE_RESERVED -> Text(
            text = stringResource(R.string.ui_channel_info_reserved),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onTertiaryContainer,
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.tertiaryContainer)
                .then(labelModifier),
        )
        ProgrammeState.PAST -> Unit
    }
}
