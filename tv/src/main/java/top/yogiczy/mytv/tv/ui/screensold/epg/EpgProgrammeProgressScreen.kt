package top.yogiczy.mytv.tv.ui.screensold.epg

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

@Composable
fun EpgProgrammeProgressScreen(
    modifier: Modifier = Modifier,
    currentEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerCurrentPositionProvider: () -> Long = { -1L },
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

    val currentEpgProgramme = remember(realPosition) { currentEpgProgrammeProvider() } ?: return

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .height(3.dp)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(0.8f)),
        ) {
            Box(
                modifier = Modifier
                    .height(3.dp)
                    .fillMaxWidth(currentEpgProgramme.progress(realPosition))
                    .background(MaterialTheme.colorScheme.inverseSurface),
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
        )
    }
}