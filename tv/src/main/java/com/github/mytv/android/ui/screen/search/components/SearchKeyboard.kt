package com.github.mytv.android.ui.screen.search.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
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
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined

private const val KEYS_PER_ROW = 6

/** 键间距：ButtonGroup 横向间距与行距同值 */
private val KeySpacing = 8.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalComposeUiApi::class)
@Composable
fun SearchKeyboard(
    modifier: Modifier = Modifier,
    focusRequesterProvider: () -> FocusRequester = { FocusRequester() },
    onInput: (String) -> Unit = {},
    onDelete: () -> Unit = {},
    onClear: () -> Unit = {},
    onVoice: (() -> Unit)? = null,
) {
    val childPadding = rememberChildPadding()
    val firstItemFocusRequester = focusRequesterProvider()
    val keyList = remember {
        mutableListOf<String>().apply {
            addAll(('A'..'Z').map { it.toString() })
            addAll((0..9).map { it.toString() })
        }
    }
    // 按下时按键变宽、邻键让位；低性能不做这段宽度动画
    val expandedRatio = if (DevicePerformance.isLowPerformance) 0f else ButtonGroupDefaults.ExpandedRatio
    val keyArrangement = Arrangement.spacedBy(KeySpacing)
    LazyColumn(
        modifier = modifier
            // material3 的 ButtonGroup 放不下各键间距时走「溢出」分支，那里 copy(maxWidth = 剩余宽度) 却保留了
            // fillMaxWidth 带来的 minWidth，直接抛 IllegalArgumentException。手机竖屏转横屏时会有一帧按旧的竖屏窗口宽度
            // 测量横屏布局（手势导航下更容易出现），键盘只剩五十多 dp，比一行 6 个键之间的 5 个间距还窄。
            // 这里保证键盘至少有这么宽：过渡帧里多出的部分只是溢出一帧，正常尺寸（两百多 dp）不受影响。
            .requiredWidthIn(min = KeySpacing * KEYS_PER_ROW)
            .padding(top = 2.dp, bottom = childPadding.bottom),
        verticalArrangement = keyArrangement,
    ) {
        item {
            val deleteInteractionSource = remember { MutableInteractionSource() }
            val clearInteractionSource = remember { MutableInteractionSource() }
            val voiceInteractionSource = remember { MutableInteractionSource() }
            val focusRestorerModifier = Modifier.ifElse(
                Configs.uiFocusOptimize,
                Modifier.saveFocusRestorer { firstItemFocusRequester },
            )
            // 退格、清空带文字（文字同时就是读屏描述）
            ButtonGroup(
                overflowIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                expandedRatio = expandedRatio,
                horizontalArrangement = keyArrangement,
            ) {
                val deleteModifier = Modifier.weight(1f)
                    .animateWidth(interactionSource = deleteInteractionSource)
                    .focusRequester(firstItemFocusRequester)
                    .then(focusRestorerModifier)
                customItem(
                    buttonGroupContent = {
                        SearchKeyboardAction(
                            modifier = deleteModifier,
                            imageVector = Outlined.Backspace,
                            text = stringResource(R.string.ui_password_dialog_delete),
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
                        SearchKeyboardAction(
                            modifier = clearModifier,
                            imageVector = Outlined.ClearAll,
                            text = stringResource(R.string.ui_password_dialog_clear),
                            interactionSource = clearInteractionSource,
                            onSelected = onClear,
                        )
                    },
                    menuContent = {},
                )
                onVoice?.let { voice ->
                    customItem(
                        buttonGroupContent = {
                            SearchKeyboardAction(
                                modifier = Modifier.weight(1f)
                                    .animateWidth(interactionSource = voiceInteractionSource),
                                imageVector = Filled.Mic,
                                text = stringResource(R.string.ui_search_voice),
                                interactionSource = voiceInteractionSource,
                                onSelected = voice,
                            )
                        },
                        menuContent = {},
                    )
                }
            }
        }

        keyList.chunked(KEYS_PER_ROW).forEach { group ->
            item {
                val interactionSources = remember { List(group.size) { MutableInteractionSource() } }
                ButtonGroup(
                    overflowIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                    expandedRatio = expandedRatio,
                    horizontalArrangement = keyArrangement,
                ) {
                    group.forEachIndexed { index, key ->
                        val interactionSource = interactionSources[index]
                        val keyModifier = Modifier.weight(1f)
                            .animateWidth(interactionSource = interactionSource)
                        customItem(
                            buttonGroupContent = {
                                SearchKeyboardKey(
                                    modifier = keyModifier.aspectRatio(1f),
                                    interactionSource = interactionSource,
                                    onSelected = { onInput(key) },
                                ) {
                                    Text(key, style = MaterialTheme.typography.titleSmall)
                                }
                            },
                            menuContent = {},
                        )
                    }
                }
            }
        }
    }
}

/** 退格 / 清空：宽按键，静止全圆胶囊，聚焦 / 按下变成 12dp 方圆（与字母键的圆 → 方圆同一套形变） */
@Composable
private fun SearchKeyboardAction(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    text: String,
    interactionSource: MutableInteractionSource,
    onSelected: () -> Unit = {},
) {
    val shapes = LocalDynamicCinemaTokens.current.shapes
    SearchKeyboardKey(
        modifier = modifier.height(40.dp),
        interactionSource = interactionSource,
        shape = shapes.pill,
        focusedShape = shapes.item,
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

/**
 * 键盘按键：静止是圆（MaterialShapes.Circle），聚焦 / 按下变成方圆（MaterialShapes.Square）；聚焦同时反色。
 * 低性能固定小圆角，不随状态变形。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchKeyboardKey(
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource,
    shape: Shape = MaterialShapes.Circle.toShape(),
    focusedShape: Shape = MaterialShapes.Square.toShape(),
    onSelected: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val lowPerf = DevicePerformance.isLowPerformance
    val restShape = if (lowPerf) dynamicCinema.shapes.item else shape
    val activeShape = if (lowPerf) restShape else focusedShape
    Surface(
        modifier = modifier
            .handleKeyEvents(
                onSelect = onSelected,
                interactionSource = interactionSource,
                clickableNoIndication = false
            ),
        shape = restShape,
        focusedShape = activeShape,
        pressedShape = activeShape,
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
