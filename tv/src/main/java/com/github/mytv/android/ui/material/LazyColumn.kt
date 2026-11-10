package com.github.mytv.android.ui.material

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.ProvideListScrolling
import com.github.mytv.android.ui.utils.dpadSpeedLimit
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical =
        if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    backHandler: Boolean = false,
    initialFocusRequester: FocusRequester? = null,
    // 非空时替换默认的电视焦点滚动规则（见 ProvideTvBringIntoViewSpec）
    bringIntoViewSpec: BringIntoViewSpec? = null,
    content: LazyListScope.(LazyListRuntime) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val firstItemFocusRequester = remember { FocusRequester() }
    val lastItemFocusRequester = remember { FocusRequester() }
    var isFirstItemFocused by remember { mutableStateOf(false) }
    var hasListFocus by remember { mutableStateOf(false) }

    fun scrollToFirst() {
        coroutineScope.launch {
            state.scrollToItem(0)
            firstItemFocusRequester.requestFocus()
        }
    }

    fun scrollToLast() {
        coroutineScope.launch {
            state.scrollToItem(state.layoutInfo.totalItemsCount - 1)
            lastItemFocusRequester.requestFocus()
        }
    }

    ProvideListScrolling({ state.isScrollInProgress }) {
    ProvideTvBringIntoViewSpec(bringIntoViewSpec) {
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = modifier
                .onFocusChanged { hasListFocus = it.hasFocus }
                .dpadSpeedLimit()
                .focusGroup()
                .saveFocusRestorer { initialFocusRequester ?: firstItemFocusRequester }
                .backHandler({ backHandler && hasListFocus && !isFirstItemFocused }) {
                    coroutineScope.launch {
                        scrollToFirst()
                        firstItemFocusRequester.tryRequestFocus()
                    }
                },
            state = state,
            contentPadding = contentPadding,
            reverseLayout = reverseLayout,
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            flingBehavior = flingBehavior,
            userScrollEnabled = userScrollEnabled,
            content = {
                content(
                    LazyListRuntime(
                        LazyListDirection.Vertical,
                        firstItemFocusRequester,
                        lastItemFocusRequester,
                        { isFirstItemFocused = it },
                        { scrollToFirst() },
                        { scrollToLast() },
                    )
                )
            },
        )
    }
    }
}