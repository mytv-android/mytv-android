package com.github.mytv.android.ui.screensold.epg

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme

@Composable
fun EpgProgrammeProgressScreen(
    modifier: Modifier = Modifier,
    currentEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerCurrentPositionProvider: () -> Long = { -1L },
    refreshKeyProvider: () -> Any? = { null },
) {
    val videoPlayerCurrentPosition = videoPlayerCurrentPositionProvider()
    var realPosition by remember { mutableStateOf(videoPlayerCurrentPosition) }
    LaunchedEffect(videoPlayerCurrentPosition) {
        while (videoPlayerCurrentPosition == -1L) {
            delay(500)
            realPosition = System.currentTimeMillis()
        }
        realPosition = videoPlayerCurrentPosition
    }

    // 节目查询代价较高（EPG 匹配 + 二分），缓存上次查询结果，仅当播放位置跨过当前节目
    // 档期边界或 refreshKey（频道/回放）变化时才重新查询，而不是每次进度刷新都查。
    val currentEpgProgramme = remember { mutableStateOf(currentEpgProgrammeProvider()) }
    LaunchedEffect(currentEpgProgramme) {
        snapshotFlow { Triple(realPosition, currentEpgProgramme.value, refreshKeyProvider()) }
            .distinctUntilChanged { old, new ->
                val (oldPos, oldProgramme, oldKey) = old
                val (newPos, _, newKey) = new
                oldKey == newKey && oldProgramme != null &&
                    oldProgramme.startAt <= newPos &&
                    (oldProgramme.endAt < 0 || newPos < oldProgramme.endAt)
            }
            .collect { currentEpgProgramme.value = currentEpgProgrammeProvider() }
    }

    if (currentEpgProgramme.value == null) return

    val dynamicCinema = LocalDynamicCinemaTokens.current
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .height(3.dp)
                .fillMaxWidth()
                .background(dynamicCinema.surfaces.overlay),
        ) {
            Box(
                modifier = Modifier
                    .height(3.dp)
                    .fillMaxWidth(currentEpgProgramme.value!!.progress(realPosition))
                    .background(dynamicCinema.focus.container),
            ) {}
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun EpgProgrammeProgressScreenPreview() {
    MyTvTheme {
        EpgProgrammeProgressScreen(
            currentEpgProgrammeProvider = { EpgProgramme.EXAMPLE },
            refreshKeyProvider = { EpgProgramme.EXAMPLE.title },
        )
    }
}