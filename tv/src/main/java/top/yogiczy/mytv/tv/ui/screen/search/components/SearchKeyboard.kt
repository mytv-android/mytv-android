package top.yogiczy.mytv.tv.ui.screen.search.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toShape
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer
import top.yogiczy.mytv.core.designsystem.Icon.Outlined

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalComposeUiApi::class)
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
    val eleWidth = (4.gridColumns() - 10.dp * 5) / 6
    // LazyVerticalGrid(
    //     modifier = modifier
    //         .ifElse(
    //             settingsVM.uiFocusOptimize,
    //             Modifier.saveFocusRestorer { firstItemFocusRequester },
    //         ),
    //     columns = GridCells.Fixed(6),
    //     contentPadding = PaddingValues(top = 20.dp, bottom = childPadding.bottom),
    //     horizontalArrangement = Arrangement.spacedBy(10.dp),
    //     verticalArrangement = Arrangement.spacedBy(10.dp),
    // ) {
    //     item {
    //         SearchKeyboardKey(
    //             modifier = Modifier.focusRequester(firstItemFocusRequester),
    //             imageVector = Outlined.Backspace,
    //             onSelected = onDelete,
    //         )
    //     }

    //     items(('A'..'Z').toList()) {
    //         SearchKeyboardKey(
    //             text = it.toString(),
    //             onSelected = { onInput(it.toString()) },
    //         )
    //     }
    //     items((0..9).toList()) {
    //         SearchKeyboardKey(
    //             text = it.toString(),
    //             onSelected = { onInput(it.toString()) },
    //         )
    //     }
    // }
    LazyColumn(
        modifier = modifier
            .padding(top = 20.dp, bottom = childPadding.bottom),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item{
            ButtonGroup {
                val deleteInteractionSource = remember { MutableInteractionSource() }
                val deleteModifier = Modifier.width(eleWidth).animateWidth(interactionSource = deleteInteractionSource)
                SearchKeyboardKey(
                    modifier = deleteModifier.
                        focusRequester(firstItemFocusRequester)
                        .ifElse(
                            settingsVM.uiFocusOptimize,
                            Modifier.saveFocusRestorer { firstItemFocusRequester },
                        ),
                    imageVector = Outlined.Backspace,
                    interactionSource = deleteInteractionSource,
                    onSelected = onDelete,
                )
                val clearInteractionSource = remember { MutableInteractionSource() }
                val clearModifier = Modifier.width(eleWidth).animateWidth(interactionSource = clearInteractionSource)
                SearchKeyboardKey(
                    modifier = clearModifier,
                    imageVector = Outlined.ClearAll,
                    interactionSource = clearInteractionSource,
                    onSelected = onClear,
                )
            }
        }

        keyList.chunked(6).forEachIndexed { groupIndex, group ->
            item{
                ButtonGroup {
                    group.forEachIndexed { index, key ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val keyModifier = Modifier.width(eleWidth).animateWidth(interactionSource = interactionSource)
                        SearchKeyboardKey(
                            modifier = keyModifier,
                            text = key,
                            interactionSource = interactionSource,
                            onSelected = { onInput(key) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchKeyboardKey(
    modifier: Modifier = Modifier,
    text: String,
    interactionSource: MutableInteractionSource,
    onSelected: () -> Unit = {},
) {
    SearchKeyboardKey(
        modifier = modifier,
        interactionSource = interactionSource,
        onSelected = onSelected,
    ) { Text(text) }
}

@Composable
private fun SearchKeyboardKey(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    interactionSource: MutableInteractionSource,
    onSelected: () -> Unit = {},
) {
    SearchKeyboardKey(
        modifier = modifier,
        interactionSource = interactionSource,
        onSelected = onSelected,
    ) {
        Icon(
            imageVector, contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchKeyboardKey(
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource,
    onSelected: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .handleKeyEvents(
                onSelect = onSelected, 
                interactionSource = interactionSource,
                clickableNoIndication = false
            ),
        shape = MaterialShapes.Circle.toShape(),
        focusedShape = MaterialShapes.Square.toShape(),
        pressedShape = MaterialShapes.Square.toShape(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = MaterialTheme.colorScheme.primary,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        pressedColor = MaterialTheme.colorScheme.primary,
        interactionSource = interactionSource,
        isFocusable = true,
    ) {
        Box(modifier = Modifier.align(Alignment.Center)) {
            content()
        }
    }
}
// @Composable
// private fun SearchKeyboardKey(
//     modifier: Modifier = Modifier,
//     onSelected: () -> Unit = {},
//     content: @Composable () -> Unit,
// ) {
//     Surface(
//         modifier = modifier
//             .aspectRatio(1f)
//             .handleKeyEvents(onSelect = onSelected),
//         shape = MaterialTheme.shapes.small,
//         color = MaterialTheme.colorScheme.surfaceContainer,
//         contentColor = MaterialTheme.colorScheme.onSurface,
//         focusedColor = MaterialTheme.colorScheme.primary,
//         focusedContentColor = MaterialTheme.colorScheme.onPrimary,
//         isFocusable = true,
//     ) {
//         Box(modifier = Modifier.align(Alignment.Center)) {
//             content()
//         }
//     }
// }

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