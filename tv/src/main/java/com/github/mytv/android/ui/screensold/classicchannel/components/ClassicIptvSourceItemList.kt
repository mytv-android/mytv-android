package com.github.mytv.android.ui.screensold.classicchannel.components

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.DenseListItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.android.ui.material.rememberDebounceState
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus
import kotlin.math.max

@Composable
fun ClassicIptvSourceItemList(
    modifier: Modifier = Modifier,
    iptvSourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    onIptvSourceFocused: (IptvSource) -> Unit = {},
    onIptvSourceSelected: (IptvSource) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val iptvSourceList = iptvSourceListProvider()
    val currentIptvSource = currentIptvSourceProvider()
    val itemFocusRequesterList = remember(iptvSourceList) { List(iptvSourceList.size) { FocusRequester() } }

    var focusedIptvSource by remember { mutableStateOf(currentIptvSource) }
    
    val listState = rememberLazyListState(max(0, iptvSourceList.indexOf(currentIptvSource)))
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ ->
                onUserAction()
            }
    }

    val coroutineScope = rememberCoroutineScope()
    val firstFocusRequester = remember(itemFocusRequesterList) { itemFocusRequesterList.firstOrNull() ?: FocusRequester.Default }
    val lastFocusRequester = remember(itemFocusRequesterList) { itemFocusRequesterList.lastOrNull() ?: FocusRequester.Default }
    val baseFlingBehavior = ScrollableDefaults.flingBehavior()
    val flingBehavior = remember {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                return if (initialVelocity.isFinite()) {
                    baseFlingBehavior.run { 
                        this@performFling.performFling(initialVelocity * 0.5f) 
                    }
                } else {
                    0f
                }
            }
        }
    }
    fun scrollToFirst() {
        coroutineScope.launch {
            listState.scrollToItem(0)
            firstFocusRequester.tryRequestFocus()
        }
    }
    fun scrollToLast() {
        coroutineScope.launch {
            listState.scrollToItem(iptvSourceList.lastIndex)
            lastFocusRequester.tryRequestFocus()
        }
    }

    val listWidth = rememberClassicListWidth(remember(iptvSourceList) { iptvSourceList.map { it.name } })

    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyColumn(
            modifier = modifier
                .width(listWidth)
                .fillMaxHeight()
                .ifElse(
                    Configs.uiFocusOptimize,
                    Modifier.saveFocusRestorer {
                        itemFocusRequesterList.getOrElse(iptvSourceList.indexOf(focusedIptvSource)) { FocusRequester.Default }
                    },
                )
                .scrollFadingEdges(listState),
            state = listState,
            contentPadding = PaddingValues(horizontal = ClassicListHorizontalPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(iptvSourceList, key = { index, source -> source.hashCode() * 31 + index }) { index, iptvSource ->
                val isSelected by remember { derivedStateOf { iptvSource == focusedIptvSource } }

                ClassicIptvSourceItem(
                    modifier = Modifier
                        .ifElse(iptvSource == currentIptvSource, Modifier.focusOnLaunchedSaveable())
                        .focusRequester(itemFocusRequesterList[index])
                        .ifElse(
                            index == 0,
                            Modifier
                                .handleKeyEvents(onUp = { scrollToLast() })
                        )
                        .ifElse(
                            index == iptvSourceList.lastIndex,
                            Modifier
                                .handleKeyEvents(onDown = { scrollToFirst() })
                        ),
                    iptvSourceProvider = { iptvSource },
                    isSelectedProvider = { isSelected },
                    onFocused = {
                        focusedIptvSource = iptvSource
                        onIptvSourceFocused(iptvSource)
                    },
                    onSelected = { onIptvSourceSelected(iptvSource) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClassicIptvSourceItem(
    modifier: Modifier = Modifier,
    iptvSourceProvider: () -> IptvSource = { IptvSource() },
    isSelectedProvider: () -> Boolean = { false },
    onFocused: () -> Unit = {},
    onSelected: () -> Unit = {},
) {
    val iptvSource = iptvSourceProvider()
    val isSelected = isSelectedProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val videoOverlay = dynamicCinema.videoOverlay

    var isFocused by remember { mutableStateOf(false) }

    // 视频浮层上的行：不画框，焦点是焦点胶囊；已选 = 主题色加粗 + ✓，不填色块
    DenseListItem(
        modifier = modifier
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .handleKeyEvents(
                onSelect = {
                    onFocused()
                    onSelected()
                },
                onLongSelect = onFocused,
            ),
        shape = dynamicCinema.shapes.pill,
        color = Color.Transparent,
        contentColor = videoOverlay.contentVariant,
        focusedContainerColor = videoOverlay.focus.container,
        focusedContentColor = if (isSelected) videoOverlay.focus.accent else videoOverlay.focus.content,
        selectedContainerColor = Color.Transparent,
        selectedContentColor = videoOverlay.accent,
        selected = isSelected,
        headlineContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = iptvSource.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else null,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        // 触屏点选不聚焦，已选订阅源同样要跑马灯，名字才看得全
                        .ifElse(isFocused || isSelected, Modifier.basicMarquee()),
                )

                if (isSelected) {
                    Icon(
                        painter = painterResource(Filled.CheckRes),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
        isFocused = isFocused,
    )
}

@Preview
@Composable
private fun ClassicIptvSourceItemListPreview() {
    MyTvTheme {
        ClassicIptvSourceItemList(
            iptvSourceListProvider = { IptvSourceList.EXAMPLE },
            currentIptvSourceProvider = { IptvSourceList.EXAMPLE.first() },
        )
    }
} 
