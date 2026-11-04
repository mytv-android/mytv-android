@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout

/** 操作行里的一个按钮：[loading] 时显示转圈且不响应；[danger] 用错误色（如「恢复初始设置」） */
@Immutable
data class SettingsAction(
    val label: String,
    val onSelect: () -> Unit,
    val loading: Boolean = false,
    val danger: Boolean = false,
)

/**
 * 操作行：标题、说明下面一组按钮（1~3 个短操作，如「上传到云端 / 从云端恢复」「清除」）。按钮按下即执行，不保留选中态。
 * - 竖屏：标题（+ 标签）、说明、取值在上，下面一行按钮，点按即执行；整行不挂按键 / 点按。
 * - 横屏：不聚焦时与普通取值行一样（有 [valueLabel] 时右侧取值胶囊）；聚焦后展开说明全文、[detail] 和按钮组。
 *   左右键只移动高亮、不执行，确认键执行高亮的那个；第一个再按左 / 最后一个再按右不处理，焦点照常移出；触屏点按钮直接执行。
 * [danger] 时标题用错误色（电视聚焦反色时仍用焦点内容色）。
 */
@Composable
fun SettingsActionItem(
    title: String,
    actions: List<SettingsAction>,
    modifier: Modifier = Modifier,
    description: String? = null,
    valueLabel: String? = null,
    detail: String? = null,
    tags: List<SettingsTag> = emptyList(),
    danger: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }
    var highlightedIndex by remember { mutableIntStateOf(0) }

    // 按钮个数会变（如换成不能上传的云同步方式），高亮下标按当前个数收拢
    val highlighted = highlightedIndex.coerceIn(0, maxOf(0, actions.lastIndex))
    // 到头时为 null：按键不处理，焦点照常移出
    val previous: (() -> Unit)? = if (highlighted > 0) ({ highlightedIndex = highlighted - 1 }) else null
    val next: (() -> Unit)? = if (highlighted < actions.lastIndex) ({ highlightedIndex = highlighted + 1 }) else null
    val runAction: (Int) -> Unit = { index ->
        highlightedIndex = index
        actions.getOrNull(index)?.takeIf { !it.loading }?.onSelect?.invoke()
    }

    // 槽位 lambda 无条件创建，按状态传入或传 null
    val valueChip: @Composable () -> Unit = { SettingsValueChip(valueLabel.orEmpty(), rowFocused = false) }

    ListItem(
        selected = false,
        headlineContent = {
            CompositionLocalProvider(
                LocalContentColor provides if (danger && !isFocused) MaterialTheme.colorScheme.error
                else LocalContentColor.current,
            ) {
                SettingsItemHeadline(title, tags, isFocused)
            }
        },
        supportingContent = {
            Column {
                SettingsItemSupporting(
                    description = description,
                    valueLabel = if (isPortrait) valueLabel else null,
                    detail = detail,
                    rowFocused = isFocused,
                )
                if (isPortrait) {
                    SettingsActionButtonsPortrait(actions = actions, onSelect = runAction)
                } else if (isFocused) {
                    SettingsActionButtons(actions = actions, highlighted = highlighted, onSelect = runAction)
                }
            }
        },
        trailingContent = if (!isPortrait && !isFocused && valueLabel != null) valueChip else null,
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        shape = settingsItemShape(LocalSettingsItemPosition.current)
            ?: if (isPortrait) RoundedCornerShape(4.dp) else dynamicCinema.shapes.item,
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.hasFocus }
            // 竖屏只靠按钮点按，整行不挂按键 / 点按
            .ifElse(
                !isPortrait,
                Modifier.handleKeyEvents(
                    onLeft = if (rtl) next else previous,
                    onRight = if (rtl) previous else next,
                    onSelect = {
                        if (!isFocused) {
                            // 触屏点行：先聚焦展开按钮组
                            focusRequester.requestFocus()
                        } else {
                            runAction(highlighted)
                        }
                    },
                ),
            ),
    )
}

/** 横屏聚焦行里的按钮组：高 34dp、间距 6dp、全圆；高亮的用 focus.accent 实底（危险操作用 errorContainer），其余内容色 10% 底 */
@Composable
private fun SettingsActionButtons(
    actions: List<SettingsAction>,
    highlighted: Int,
    onSelect: (Int) -> Unit,
) {
    val focus = LocalDynamicCinemaTokens.current.focus
    val colorScheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .padding(top = 8.dp, bottom = 2.dp)
            .height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        actions.forEachIndexed { index, action ->
            val isHighlighted = index == highlighted
            val (container, content) = when {
                isHighlighted && action.danger -> colorScheme.errorContainer to colorScheme.onErrorContainer
                isHighlighted -> focus.accent to focus.container
                else -> focus.content.copy(alpha = 0.1f) to focus.content
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .background(color = container, shape = RoundedCornerShape(17.dp))
                    .handleKeyEvents(onSelect = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                SettingsActionLabel(
                    action = action,
                    color = content,
                    emphasized = isHighlighted,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
        }
    }
}

/** 竖屏文字下面的一行按钮：高 40dp、全圆（按下收成 12dp）；tonal secondaryContainer，危险操作 errorContainer */
@Composable
private fun SettingsActionButtonsPortrait(
    actions: List<SettingsAction>,
    onSelect: (Int) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .padding(top = 10.dp)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.forEachIndexed { index, action ->
            PortraitPressable(
                modifier = Modifier.height(40.dp),
                corners = Corners.all(20.dp),
                pressedCorners = Corners.all(12.dp),
                color = if (action.danger) colorScheme.errorContainer else colorScheme.secondaryContainer,
                contentColor = if (action.danger) colorScheme.onErrorContainer else colorScheme.onSecondaryContainer,
                onClick = { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                SettingsActionLabel(
                    action = action,
                    color = LocalContentColor.current,
                    emphasized = false,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }
    }
}

/** 按钮文字；执行中前面加一个小转圈 */
@Composable
private fun SettingsActionLabel(
    action: SettingsAction,
    color: Color,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (action.loading) {
            ProgressIndicator(modifier = Modifier.size(18.dp), color = color)
        }
        Text(
            text = action.label,
            style = if (emphasized) MaterialTheme.typography.labelLargeEmphasized
            else MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
