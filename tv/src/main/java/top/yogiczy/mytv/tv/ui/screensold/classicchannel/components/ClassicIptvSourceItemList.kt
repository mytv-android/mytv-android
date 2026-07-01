package top.yogiczy.mytv.tv.ui.screensold.classicchannel.components

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.DenseListItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.tv.ui.material.rememberDebounceState
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunchedSaveable
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer
import top.yogiczy.mytv.tv.ui.utils.tryRequestFocus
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

    LazyColumn(
        modifier = modifier
            .width(140.dp)
            .fillMaxHeight()
            .ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer {
                    itemFocusRequesterList.getOrElse(iptvSourceList.indexOf(focusedIptvSource)) { FocusRequester.Default }
                },
            ),
        state = listState,
        contentPadding = PaddingValues(12.dp),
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

    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }

    DenseListItem(
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused || it.hasFocus
                if (isFocused) onFocused()
            }
            .handleKeyEvents(
                isFocused = { isFocused },
                focusRequester = focusRequester,
                onSelect = onSelected,
            ),
        shape = MaterialTheme.shapes.extraLarge,
        selectedShape = MaterialTheme.shapes.large,
        focusedShape = MaterialTheme.shapes.extraExtraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f),
        selectedContentColor = MaterialTheme.colorScheme.onSecondary,
        selected = isSelectedProvider(),
        headlineContent = {
            Text(
                text = iptvSource.name,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .ifElse(isFocused, Modifier.basicMarquee()),
            )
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
