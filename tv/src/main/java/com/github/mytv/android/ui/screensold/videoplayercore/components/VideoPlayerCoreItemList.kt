package com.github.mytv.android.ui.screensold.videoplayercore.components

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
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import kotlin.math.max

@Composable
fun VideoPlayerCoreItemList(
    modifier: Modifier = Modifier,
    coreListProvider: () -> ImmutableList<Configs.VideoPlayerCore> = { persistentListOf() },
    currentCoreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.IJK },
    onSelected: (Configs.VideoPlayerCore) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val coreList = coreListProvider()

    val listState =
        rememberLazyListState(max(0, coreList.indexOf(currentCoreProvider()) - 2))

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyColumn(
            modifier = modifier.scrollFadingEdges(listState),
            state = listState,
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(coreList) { core ->
                VideoPlayerCoreItem(
                    coreProvider = { core },
                    isSelectedProvider = { core == currentCoreProvider() },
                    onSelected = { onSelected(core) },
                )
            }
        }
    }
}

@Preview
@Composable
private fun VideoPlayerCoreItemListPreview() {
    MyTvTheme {
        VideoPlayerCoreItemList(
            coreListProvider = {
                Configs.VideoPlayerCore.entries.toPersistentList()
            },
            currentCoreProvider = { Configs.VideoPlayerCore.IJK },
        )
    }
}
