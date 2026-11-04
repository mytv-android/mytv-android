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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.screen.components.portrait.PortraitConnectedButtonGroup
import com.github.mytv.android.ui.screen.components.portrait.PortraitSegment
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.portraitInsetColor
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout

/**
 * 行内单选（2~4 个短选项，连接式按钮组）。
 * - 竖屏：标题（+ 标签）、说明在上，下面一整行按钮组，点按即选。
 * - 横屏：不聚焦时与普通取值行一样，右侧取值胶囊显示当前项（[SettingsChoice.selectedIndex] = -1 时显示 [fallbackLabel]）；
 *   聚焦后展开说明全文、[detail] 和按钮组（反色焦点上：已选 focus.accent 实底，未选内容色 10% 底）。
 *   左右键直接改选项，第一项再按左 / 最后一项再按右不处理，焦点照常移出；确认键依次切到下一项；触屏点按钮也能选。
 */
@Composable
fun SettingsChoiceItem(
    title: String,
    choice: SettingsChoice,
    modifier: Modifier = Modifier,
    description: String? = null,
    detail: String? = null,
    tags: List<SettingsTag> = emptyList(),
    fallbackLabel: String = choice.valueLabel,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }

    val options = choice.options
    val selectedIndex = choice.selectedIndex
    val chipLabel = options.getOrNull(selectedIndex)?.label ?: fallbackLabel
    // 到头时为 null：按键不处理，焦点照常移出；当前值不在选项里（-1）时往后一项 = 第一项
    val previous: (() -> Unit)? = if (selectedIndex > 0) ({ choice.onSelect(selectedIndex - 1) }) else null
    val next: (() -> Unit)? = if (selectedIndex < options.lastIndex) ({ choice.onSelect(selectedIndex + 1) }) else null

    // 槽位 lambda 无条件创建，按状态传入或传 null
    val valueChip: @Composable () -> Unit = { SettingsValueChip(chipLabel, rowFocused = false) }

    ListItem(
        selected = false,
        headlineContent = { SettingsItemHeadline(title, tags, isFocused) },
        supportingContent = {
            Column {
                SettingsItemSupporting(
                    description = description,
                    valueLabel = null,
                    detail = detail,
                    rowFocused = isFocused,
                )
                if (isPortrait) {
                    PortraitConnectedButtonGroup(
                        segments = remember(options) { options.map { PortraitSegment(it.label) } },
                        selectedIndex = selectedIndex,
                        onSelect = choice.onSelect,
                        modifier = Modifier.padding(top = 10.dp),
                        unselectedColor = portraitInsetColor(),
                    )
                } else if (isFocused) {
                    SettingsChoiceSegments(
                        options = options,
                        selectedIndex = selectedIndex,
                        onSelect = choice.onSelect,
                    )
                }
            }
        },
        trailingContent = if (!isPortrait && !isFocused) valueChip else null,
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        shape = settingsItemShape(LocalSettingsItemPosition.current)
            ?: if (isPortrait) RoundedCornerShape(4.dp) else dynamicCinema.shapes.item,
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.hasFocus }
            // 竖屏只靠按钮组点选，整行不挂按键 / 点按
            .ifElse(
                !isPortrait,
                Modifier.handleKeyEvents(
                    onLeft = if (rtl) next else previous,
                    onRight = if (rtl) previous else next,
                    onSelect = {
                        if (!isFocused) {
                            // 触屏点行：先聚焦展开按钮组
                            focusRequester.requestFocus()
                        } else if (options.isNotEmpty()) {
                            choice.onSelect((selectedIndex + 1).mod(options.size))
                        }
                    },
                ),
            ),
    )
}

/** 横屏聚焦行里的按钮组：高 34dp、间距 2dp、外角全圆、内角 8dp、已选全圆；按钮不可聚焦，键盘由行处理，触屏可点 */
@Composable
private fun SettingsChoiceSegments(
    options: List<SettingsChoiceOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val focus = LocalDynamicCinemaTokens.current.focus
    val outer = 17.dp
    val inner = 8.dp

    Row(
        modifier = Modifier
            .padding(top = 8.dp, bottom = 2.dp)
            .fillMaxWidth()
            .height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            val start = if (selected || index == 0) outer else inner
            val end = if (selected || index == options.lastIndex) outer else inner
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(
                        color = if (selected) focus.accent else focus.content.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end),
                    )
                    .handleKeyEvents(onSelect = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    style = if (selected) MaterialTheme.typography.labelLargeEmphasized
                    else MaterialTheme.typography.labelLarge,
                    color = if (selected) focus.container else focus.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
