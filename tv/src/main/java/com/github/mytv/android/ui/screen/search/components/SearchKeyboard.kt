package com.github.mytv.android.ui.screen.search.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.R
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.core.designsystem.Icon.Outlined

private const val KEYS_PER_ROW = 6

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchKeyboard(
    modifier: Modifier = Modifier,
    focusRequesterProvider: () -> FocusRequester = { FocusRequester() },
    onInput: (String) -> Unit = {},
    onDelete: () -> Unit = {},
    onClear: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val firstItemFocusRequester = focusRequesterProvider()
    val keyList = remember {
        mutableListOf<String>().apply {
            addAll(('A'..'Z').map { it.toString() })
            addAll((0..9).map { it.toString() })
        }
    }
    LazyColumn(
        modifier = modifier
            .padding(top = 2.dp, bottom = childPadding.bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            val focusRestorerModifier = Modifier.ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer { firstItemFocusRequester },
            )
            // 退格、清空带文字（文字同时就是读屏描述）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchKeyboardAction(
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(firstItemFocusRequester)
                        .then(focusRestorerModifier),
                    imageVector = Outlined.Backspace,
                    text = stringResource(R.string.ui_password_dialog_delete),
                    onSelected = onDelete,
                )
                SearchKeyboardAction(
                    modifier = Modifier.weight(1f),
                    imageVector = Outlined.ClearAll,
                    text = stringResource(R.string.ui_password_dialog_clear),
                    onSelected = onClear,
                )
            }
        }

        keyList.chunked(KEYS_PER_ROW).forEach { group ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    group.forEach { key ->
                        SearchKeyboardKey(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                            onSelected = { onInput(key) },
                        ) {
                            Text(key, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchKeyboardAction(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    text: String,
    onSelected: () -> Unit = {},
) {
    SearchKeyboardKey(
        modifier = modifier.height(40.dp),
        shape = LocalDynamicCinemaTokens.current.shapes.item,
        onSelected = onSelected,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector, contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** 键盘按键：10dp 圆角方块（低性能 4dp），形状不随状态变；聚焦只反色 */
@Composable
private fun SearchKeyboardKey(
    modifier: Modifier = Modifier,
    shape: Shape = searchKeyShape(),
    onSelected: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .handleKeyEvents(
                onSelect = onSelected,
                interactionSource = interactionSource,
                clickableNoIndication = false
            ),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = dynamicCinema.alpha.page),
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        pressedColor = dynamicCinema.focus.container,
        interactionSource = interactionSource,
        isFocusable = true,
    ) {
        Box(modifier = Modifier.align(Alignment.Center)) {
            content()
        }
    }
}

@Composable
private fun searchKeyShape(): Shape =
    if (DevicePerformance.isLowPerformance) LocalDynamicCinemaTokens.current.shapes.item
    else RoundedCornerShape(10.dp)

@Preview
@Composable
private fun SearchKeyboardPreview() {
    MyTvTheme {
        Box(
            modifier = Modifier
                .padding(20.dp)
                .size(400.dp)
        ) {
            SearchKeyboard()
        }
    }
}
