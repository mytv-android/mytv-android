package top.yogiczy.mytv.tv.ui.screen.search.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toShape
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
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
    LazyColumn(
        modifier = modifier
            .padding(top = 20.dp, bottom = childPadding.bottom),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        item{
            val deleteInteractionSource = remember { MutableInteractionSource() }
            val clearInteractionSource = remember { MutableInteractionSource() }
            val focusRestorerModifier = Modifier.ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer { firstItemFocusRequester },
            )
            ButtonGroup(
                overflowIndicator = {},
                modifier = Modifier.fillMaxWidth(),
            ) {
                val deleteModifier = Modifier.weight(1f)
                    .animateWidth(interactionSource = deleteInteractionSource)
                    .focusRequester(firstItemFocusRequester)
                    .then(focusRestorerModifier)
                customItem(
                    buttonGroupContent = {
                        SearchKeyboardKey(
                            modifier = deleteModifier,
                            imageVector = Outlined.Backspace,
                            interactionSource = deleteInteractionSource,
                            onSelected = onDelete,
                        )
                    },
                    menuContent = {},
                )
                val clearModifier = Modifier.weight(1f)
                    .animateWidth(interactionSource = clearInteractionSource)
                customItem(
                    buttonGroupContent = {
                        SearchKeyboardKey(
                            modifier = clearModifier,
                            imageVector = Outlined.ClearAll,
                            interactionSource = clearInteractionSource,
                            onSelected = onClear,
                        )
                    },
                    menuContent = {},
                )
            }
        }

        keyList.chunked(6).forEachIndexed { groupIndex, group ->
            item{
                val interactionSources = remember { List(group.size) { MutableInteractionSource() } }
                ButtonGroup(
                    overflowIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    group.forEachIndexed { index, key ->
                        val interactionSource = interactionSources[index]
                        val keyModifier = Modifier.weight(1f)
                            .animateWidth(interactionSource = interactionSource)
                        customItem(
                            buttonGroupContent = {
                                SearchKeyboardKey(
                                    modifier = keyModifier,
                                    text = key,
                                    interactionSource = interactionSource,
                                    onSelected = { onInput(key) },
                                )
                            },
                            menuContent = {},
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
    ) { Text(text, fontWeight = FontWeight.Bold) }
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
            modifier = Modifier.size(20.dp),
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
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = modifier
            .aspectRatio(1.2f)
            .handleKeyEvents(
                onSelect = onSelected,
                interactionSource = interactionSource,
                clickableNoIndication = false
            ),
        shape = MaterialShapes.Circle.toShape(),
        focusedShape = MaterialShapes.Square.toShape(),
        pressedShape = MaterialShapes.Square.toShape(),
        color = dynamicCinema.surfaces.content,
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