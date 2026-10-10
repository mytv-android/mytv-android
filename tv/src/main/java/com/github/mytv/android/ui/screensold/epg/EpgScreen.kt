package com.github.mytv.android.ui.screensold.epg

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Text
import kotlinx.collections.immutable.toPersistentList
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.epg.components.EpgDayItemList
import com.github.mytv.android.ui.screensold.epg.components.EpgProgrammeItemList
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun EpgScreen(
    modifier: Modifier = Modifier,
    epgProvider: () -> Epg = { Epg() },
    epgProgrammeReserveListProvider: () -> EpgProgrammeReserveList = { EpgProgrammeReserveList() },
    supportPlaybackProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    onEpgProgrammePlayback: (EpgProgramme) -> Unit = {},
    onEpgProgrammeReserve: (EpgProgramme) -> Unit = {},
    onEpgProgrammeLive: () -> Unit = {},
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    val dateFormat = remember { SimpleDateFormat("E MM-dd", Locale.getDefault()) }
    val epg = epgProvider()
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

    Drawer(
        modifier = modifier
            .backHandler { onClose() }
            .focusOnLaunched(),
        onDismissRequest = onClose,
        position = DrawerPosition.Start,
        header = { Text(stringResource(R.string.ui_channel_view_epg)) },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (programDayGroup.size > 1) {
                EpgDayItemList(
                    modifier = Modifier.width(80.dp),
                    dayListProvider = { programDayGroup.keys.toPersistentList() },
                    currentDayProvider = { currentDay },
                    onDaySelected = { currentDay = it },
                    // onUserAction = { screenAutoCloseState.active() },
                )
            }

            EpgProgrammeItemList(
                modifier = Modifier.width(5.gridColumns()),
                epgProgrammeListProvider = {
                    EpgProgrammeList(programDayGroup.getOrElse(currentDay) { listOf(EpgProgramme.EMPTY) })
                },
                epgProgrammeReserveListProvider = epgProgrammeReserveListProvider,
                supportPlaybackProvider = supportPlaybackProvider,
                currentPlaybackProvider = currentPlaybackEpgProgrammeProvider,
                onPlayback = onEpgProgrammePlayback,
                onReserve = onEpgProgrammeReserve,
                onLive = onEpgProgrammeLive,
                shouldRefocusOnListFocusProvider = { true },
                onUserAction = { screenAutoCloseState.active() },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun EpgScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            EpgScreen(
                epgProvider = { Epg.example(Channel.EXAMPLE) },
            )
        }
    }
}