package com.github.mytv.android.ui.screensold.epgreverse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserve
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.PopupContent
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents

@Composable
fun EpgReverseScreen(
    modifier: Modifier = Modifier,
    epgProgrammeReserveListProvider: () -> EpgProgrammeReserveList = { EpgProgrammeReserveList() },
    onDeleteReserve: (EpgProgrammeReserve) -> Unit = {},
    onConfirmReserve: (EpgProgrammeReserve) -> Unit = {},
) {
    var activeProgrammeReserve by remember { mutableStateOf<EpgProgrammeReserve?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            val epgProgrammeReserveList = epgProgrammeReserveListProvider()

            epgProgrammeReserveList.forEach {
                if (System.currentTimeMillis() > it.startAt) {
                    onDeleteReserve(it)
                    activeProgrammeReserve = it
                }
            }

            delay(60 * 1000)
        }
    }

    PopupContent(
        visibleProvider = { activeProgrammeReserve != null },
        onDismissRequest = { activeProgrammeReserve = null },
    ) {
        EpgReverseScreenContent(
            modifier = modifier,
            activeProgrammeReserveProvider = { activeProgrammeReserve!! },
            onIgnoreReserve = { activeProgrammeReserve = null },
            onConfirmReserve = {
                onConfirmReserve(activeProgrammeReserve!!)
                activeProgrammeReserve = null
            },
        )
    }
}

@Composable
private fun EpgReverseScreenContent(
    modifier: Modifier = Modifier,
    activeProgrammeReserveProvider: () -> EpgProgrammeReserve = { EpgProgrammeReserve() },
    onIgnoreReserve: () -> Unit = {},
    onConfirmReserve: () -> Unit = {},
) {
    rememberScreenAutoCloseState(onTimeout = onIgnoreReserve)
    val activeProgrammeReserve = activeProgrammeReserveProvider()

    Drawer(
        onDismissRequest = onIgnoreReserve,
        position = DrawerPosition.Bottom,
    ) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.sizeIn(maxWidth = 556.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("您所预约的节目即将开始", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${activeProgrammeReserve.channel} - ${activeProgrammeReserve.programme}",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    modifier = Modifier
                        .focusable()
                        .focusOnLaunched()
                        .handleKeyEvents(onSelect = onConfirmReserve),
                    onClick = onConfirmReserve,
                ) {
                    Text("立即前往")
                }

                Button(
                    modifier = Modifier.focusable().handleKeyEvents(onSelect = onIgnoreReserve),
                    onClick = onIgnoreReserve,
                ) {
                    Text("忽略")
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun EpgReverseScreenContentPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            EpgReverseScreenContent(
                activeProgrammeReserveProvider = {
                    EpgProgrammeReserve(
                        channel = "测试频道",
                        programme = "测试节目".repeat(10),
                        startAt = System.currentTimeMillis() + 100000,
                        endAt = System.currentTimeMillis() + 200000,
                    )
                },
            )
        }
    }
}