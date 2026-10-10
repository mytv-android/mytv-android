package com.github.mytv.android.ui.screensold.classicchannel.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import kotlinx.collections.immutable.toPersistentList
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.android.ui.screensold.epg.components.EpgDayItemList
import com.github.mytv.android.ui.screensold.epg.components.EpgProgrammeItemList
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.gridColumns
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun ClassicEpgItemList(
    modifier: Modifier = Modifier,
    programmeListModifier: Modifier = Modifier,
    epgProvider: () -> Epg? = { null },
    epgProgrammeReserveListProvider: () -> EpgProgrammeReserveList = { EpgProgrammeReserveList() },
    supportPlaybackProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    onEpgProgrammePlayback: (EpgProgramme) -> Unit = {},
    onEpgProgrammeReserve: (EpgProgramme) -> Unit = {},
    onEpgProgrammeLive: () -> Unit = {},
    // 外部（右键呼出）的初始焦点请求：有日期列表时落在日期上，否则直接落到节目列表。
    shouldRequestInitialFocusProvider: () -> Boolean = { false },
    onInitialFocusRequested: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val epg = epgProvider() ?: return
    val dateFormat = remember { SimpleDateFormat("E MM-dd", Locale.getDefault()) }
    val programDayGroup by remember(epg) {
        derivedStateOf { epg.programmeList.groupBy { dateFormat.format(it.startAt) } }
    }
    // 回看时节目单应默认落在回看节目所在日期；虚拟节目(isVirtual)是直播seek的48h壳，不算回看，
    // 用它会落到两天前，因此排除。
    var currentDay by remember {
        val playback = currentPlaybackEpgProgrammeProvider()
        val anchorStart =
            if (playback != null && !playback.isVirtual) playback.startAt else System.currentTimeMillis()
        mutableStateOf(dateFormat.format(anchorStart))
    }
    var programmeInitialFocusPending by remember { mutableStateOf(false) }
    val showDayList = programDayGroup.size > 1


    Row(
        modifier = modifier
            .fillMaxHeight()
            // .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(0.7f))
            .padding(start = 12.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showDayList) {
            EpgDayItemList(
                modifier = Modifier.width(80.dp),
                dayListProvider = { programDayGroup.keys.toPersistentList() },
                currentDayProvider = { currentDay },
                onDaySelected = { currentDay = it },
                onDayConfirmed = {
                    currentDay = it
                    programmeInitialFocusPending = true
                },
                shouldRequestInitialFocusProvider = shouldRequestInitialFocusProvider,
                onInitialFocusRequested = onInitialFocusRequested,
                onUserAction = onUserAction,
            )
        }

        EpgProgrammeItemList(
            modifier = programmeListModifier,
            epgProgrammeListProvider = {
                EpgProgrammeList(programDayGroup.getOrElse(currentDay) { listOf(EpgProgramme.EMPTY) })
            },
            epgProgrammeReserveListProvider = epgProgrammeReserveListProvider,
            supportPlaybackProvider = supportPlaybackProvider,
            currentPlaybackProvider = currentPlaybackEpgProgrammeProvider,
            onPlayback = onEpgProgrammePlayback,
            onReserve = onEpgProgrammeReserve,
            onLive = onEpgProgrammeLive,
            // 无日期列表时外部请求直接落到节目列表；有日期列表时只有日期确认后的转移请求。
            shouldRequestInitialFocusProvider = {
                programmeInitialFocusPending || (!showDayList && shouldRequestInitialFocusProvider())
            },
            onInitialFocusRequested = {
                if (programmeInitialFocusPending) programmeInitialFocusPending = false
                else onInitialFocusRequested()
            },
            onUserAction = onUserAction,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ClassicEpgItemListPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ClassicEpgItemList(
                programmeListModifier = Modifier.width(6.gridColumns()),
                epgProvider = { Epg.example(Channel.EXAMPLE) },
            )
        }
    }
}
