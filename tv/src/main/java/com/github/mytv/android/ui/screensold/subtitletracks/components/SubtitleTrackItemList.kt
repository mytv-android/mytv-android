package com.github.mytv.android.ui.screensold.subtitletracks.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import kotlin.math.max
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun SubtitleTrackItemList(
    modifier: Modifier = Modifier,
    trackListProvider: () -> List<VideoPlayer.Metadata.Subtitle> = { emptyList() },
    onSelected: (VideoPlayer.Metadata.Subtitle?) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val trackList = trackListProvider()

    val listState =
        rememberLazyListState(max(0, trackList.indexOfFirst { it.isSelected == true } - 2))

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }
    val closeText = stringResource(R.string.ui_video_player_track_closed)
    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyColumn(
            modifier = modifier.scrollFadingEdges(listState),
            state = listState,
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                val noTrackSelected = trackList.none { it.isSelected == true }
                // “关闭”行与其他行同规格：不复用列表的 modifier
                OverlayListItem(
                    modifier = Modifier
                        .ifElse(
                            noTrackSelected,
                            Modifier.focusOnLaunchedSaveable()
                        )
                        .handleKeyEvents(onSelect = { onSelected(null) }),
                    selected = noTrackSelected,
                    headline = closeText,
                )
            }

            items(trackList) { track ->
                SubtitleTrackItem(
                    trackProvider = { track },
                    onSelected = { onSelected(track) },
                )
            }
        }
    }
}

@Preview
@Composable
private fun SubtitleTrackItemListPreview() {
    MyTvTheme {
        SubtitleTrackItemList(
            trackListProvider = {
                listOf(
                    VideoPlayer.Metadata.Subtitle(
                        bitrate = 10000,
                        language = "zh",
                    ),
                    VideoPlayer.Metadata.Subtitle(
                        bitrate = 10000,
                        language = "en",
                        isSelected = true,
                    )
                )
            },
        )
    }
}