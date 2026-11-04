package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.PopupManager
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.screensold.components.overlayItemBackground
import com.github.mytv.android.ui.screensold.components.overlayItemColors
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.designsystem.Icon.Filled
import kotlin.math.max

/** 选择面板的内容：标题、一行用途说明，下面是单选列表或自定义内容 */
@Immutable
sealed interface SettingsPickerSpec {
    val title: String
    val purpose: String?

    /** 单选列表：选中即应用并关闭；已选项打勾，电视打开时焦点落在已选项上 */
    data class Options(
        override val title: String,
        override val purpose: String? = null,
        val options: List<SettingsChoiceOption>,
        val selectedIndex: Int,
        val onSelect: (index: Int) -> Unit,
    ) : SettingsPickerSpec

    /** 自定义内容（如缓冲时长的预设 + 滑块）；在 [content] 里调用 dismiss 关闭面板 */
    data class Custom(
        override val title: String,
        override val purpose: String? = null,
        val content: @Composable (dismiss: () -> Unit) -> Unit,
    ) : SettingsPickerSpec
}

/** 把一个单选设置做成选择面板 */
fun SettingsChoice.pickerSpec(title: String, purpose: String? = null): SettingsPickerSpec =
    SettingsPickerSpec.Options(
        title = title,
        purpose = purpose,
        options = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
    )

/** 选择面板的开关；由 [SettingsPickerHost] 提供，经 [LocalSettingsPicker] 取用 */
@Stable
class SettingsPickerController internal constructor(private val popupManager: PopupManager?) {
    /** 正在显示的面板；null = 没有打开 */
    var spec by mutableStateOf<SettingsPickerSpec?>(null)
        private set

    /** 打开面板。[returnFocus] 是打开它的行：面板关闭后焦点回到这里 */
    fun open(spec: SettingsPickerSpec, returnFocus: FocusRequester? = null) {
        if (returnFocus != null) popupManager?.push(returnFocus, true)
        this.spec = spec
    }

    fun dismiss() {
        spec = null
    }
}

/** 没有 [SettingsPickerHost] 时（预览）打开面板不显示任何东西 */
val LocalSettingsPicker = compositionLocalOf { SettingsPickerController(null) }

/**
 * 设置页的选择面板宿主：给 [content] 提供 [LocalSettingsPicker]，并在打开时显示面板——
 * 横屏是右侧面板（内容宽 380dp），竖屏由 [Drawer] 自动画成底部弹层。返回键 / 点遮罩关闭，焦点回到打开它的行。
 */
@Composable
fun SettingsPickerHost(content: @Composable () -> Unit) {
    val popupManager = LocalPopupManager.current
    val controller = remember(popupManager) { SettingsPickerController(popupManager) }

    CompositionLocalProvider(LocalSettingsPicker provides controller) {
        content()
    }

    SimplePopup(
        visibleProvider = { controller.spec != null },
        onDismissRequest = { controller.dismiss() },
    ) {
        val spec = controller.spec ?: return@SimplePopup
        Drawer(
            position = DrawerPosition.End,
            contentWidth = 380.dp,
            onDismissRequest = { controller.dismiss() },
            header = { SettingsPickerHeader(spec.title, spec.purpose) },
        ) {
            when (spec) {
                is SettingsPickerSpec.Options -> SettingsPickerOptionList(spec, onDismiss = { controller.dismiss() })
                is SettingsPickerSpec.Custom -> spec.content { controller.dismiss() }
            }
        }
    }
}

@Composable
private fun SettingsPickerHeader(title: String, purpose: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title)
        if (!purpose.isNullOrBlank()) {
            Text(
                text = purpose,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsPickerOptionList(
    spec: SettingsPickerSpec.Options,
    onDismiss: () -> Unit,
) {
    val isPortrait = isPortraitLayout()
    val focusIndex = max(0, spec.selectedIndex)
    val listState = rememberLazyListState(max(0, spec.selectedIndex - 2))

    ProvideScrollFadingEdgesBringIntoViewSpec {
        LazyColumn(
            modifier = Modifier.scrollFadingEdges(listState),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(spec.options) { index, option ->
                SettingsPickerOptionRow(
                    option = option,
                    selected = index == spec.selectedIndex,
                    onSelect = {
                        spec.onSelect(index)
                        onDismiss()
                    },
                    // 电视打开时焦点落在已选项（没有已选项时第一项）；竖屏是触摸操作，不放焦点
                    modifier = Modifier.ifElse(!isPortrait && index == focusIndex, Modifier.focusOnLaunched()),
                )
            }
        }
    }
}

/**
 * 面板里的一个选项：示意图（可选）、名称、一行说明（电视聚焦 / 竖屏时显示全文），已选项名称用强调色加粗并打勾。
 * 配色与视频浮层选择面板一致（[overlayItemColors]：电视聚焦为反色焦点胶囊，竖屏用页面配色），形状 12dp。
 */
@Composable
private fun SettingsPickerOptionRow(
    option: SettingsChoiceOption,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPortrait = isPortraitLayout()
    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val typography = MaterialTheme.typography

    CompositionLocalProvider(LocalContentColor provides colors.content) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.hasFocus }
                .handleKeyEvents(onSelect = onSelect)
                .overlayItemBackground(colors, LocalDynamicCinemaTokens.current.shapes.item)
                .focusable()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            option.illustration?.invoke(colors.accent)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = option.label,
                    style = typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else null,
                    color = if (selected) colors.accent else colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!option.description.isNullOrBlank()) {
                    Text(
                        text = option.description,
                        style = typography.bodySmall,
                        color = colors.variant,
                        maxLines = if (isPortrait || isFocused) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (selected) {
                Icon(
                    imageVector = Filled.CheckCircle,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * 取值行，点按 / 确认键打开选择面板（5 个以上选项、或自定义面板）。
 * 竖屏：取值在第三行、右侧箭头；横屏：右侧取值胶囊。面板关闭后焦点回到本行。
 * [purpose] 是面板标题下的一行用途说明，默认与行说明相同。
 */
@Composable
fun SettingsPickerItem(
    title: String,
    choice: SettingsChoice,
    modifier: Modifier = Modifier,
    description: String? = null,
    detail: String? = null,
    tags: List<SettingsTag> = emptyList(),
    purpose: String? = description,
) {
    SettingsPickerItem(
        title = title,
        valueLabel = choice.valueLabel,
        spec = choice.pickerSpec(title, purpose),
        modifier = modifier,
        description = description,
        detail = detail,
        tags = tags,
    )
}

/** 同上，面板内容由调用方给（如 [SettingsPickerSpec.Custom]） */
@Composable
fun SettingsPickerItem(
    title: String,
    valueLabel: String,
    spec: SettingsPickerSpec,
    modifier: Modifier = Modifier,
    description: String? = null,
    detail: String? = null,
    tags: List<SettingsTag> = emptyList(),
) {
    val picker = LocalSettingsPicker.current
    val isPortrait = isPortraitLayout()
    val focusRequester = remember { FocusRequester() }

    SettingsListItem(
        modifier = modifier.focusRequester(focusRequester),
        headlineContent = title,
        supportingContent = description,
        valueLabel = valueLabel,
        link = isPortrait,
        tags = tags,
        detail = detail,
        // 竖屏是触摸操作，关闭后不把焦点放回行上（否则行会一直显示成聚焦色）
        onSelect = { picker.open(spec, if (isPortrait) null else focusRequester) },
    )
}
