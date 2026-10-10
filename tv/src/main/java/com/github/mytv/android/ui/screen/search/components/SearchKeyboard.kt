package com.github.mytv.android.ui.screen.search.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidthIn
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
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toShape
import com.github.mytv.android.ui.utils.Configs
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
            // material3 的 ButtonGroup 放不下各键间距时走「溢出」分支，那里 copy(maxWidth = 剩余宽度) 却保留了
            // fillMaxWidth 带来的 minWidth，直接抛 IllegalArgumentException。手机竖屏转横屏时会有一帧按旧的竖屏窗口宽度
            // 测量横屏布局（手势导航下更容易出现），键盘只剩五十多 dp，比一行 6 个键之间的 5 个间距还窄。
            // 这里保证键盘至少有这么宽：过渡帧里多出的部分只是溢出一帧，正常尺寸（两百多 dp）不受影响。
            .requiredWidthIn(min = ButtonGroupDefaults.HorizontalArrangement.spacing * KEYS_PER_ROW)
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

        keyList.chunked(KEYS_PER_ROW).forEachIndexed { groupIndex, group ->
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