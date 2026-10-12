package com.github.mytv.android.ui.screensold.iptvsource.components

import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import kotlin.math.max
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.android.ui.screen.settings.subcategories.IptvSourceDetail
@Composable
fun IptvSourceItemList(
    modifier: Modifier = Modifier,
    iptvSourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    iptvSourceDetailsProvider: () -> Map<Int, IptvSourceDetail> = { emptyMap() },
    onSelected: (IptvSource) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val iptvSourceList = IptvSourceList(iptvSourceListProvider())

    val listState = rememberLazyListState(max(0, iptvSourceList.indexOf(currentIptvSourceProvider())))
    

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
            itemsIndexed(iptvSourceList) { index, iptvSource ->
                IptvSourceItem(
                    lineProvider = { iptvSource },
                    lineIdxProvider = { index },
                    isSelectedProvider = { iptvSource == currentIptvSourceProvider() },
                    iptvSourceDetailProvider = {
                        iptvSourceDetailsProvider()[iptvSource.hashCode()] ?: IptvSourceDetail.None
                    },
                    onSelected = { onSelected(iptvSource) },
                )
            }
        }
    }
}

@Preview
@Composable
private fun IptvSourceItemListPreview() {
    MyTvTheme {
        IptvSourceItemList(
            iptvSourceListProvider = { IptvSourceList.EXAMPLE },
            currentIptvSourceProvider = { IptvSource.EXAMPLE },
        )
    }
}