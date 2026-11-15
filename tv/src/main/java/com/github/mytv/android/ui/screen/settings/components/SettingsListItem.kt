package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagColors
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.push.PushContent
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.designsystem.Icon.Filled

/**
 * 设置行。
 * - 竖屏：标题（+ 标签）/ 说明 / 取值（[valueLabel]，主题色加粗）/ 技术细节（[detail]）逐行排列，右侧只放开关、箭头等控件。
 * - 横屏：取值画成右侧取值胶囊；说明不聚焦时只显示一行，聚焦后展开全文并显示 [detail]。
 * - 形状：放在 [settingsSection] 里时按行在分组中的位置取分段圆角（组首尾外角、其余内角）；否则沿用 [index]（1 首 / 0 中 / -1 尾）。
 */
@Composable
fun SettingsListItem(
    modifier: Modifier = Modifier,
    headlineContent: String,
    index: Int = 0,
    supportingContent: String? = null,
    trailingContent: @Composable () -> Unit = {},
    trailingIcon: ImageVector? = null,
    onSelect: (() -> Unit)? = null,
    onLongSelect: () -> Unit = {},
    locK: Boolean = false,
    remoteConfig: Boolean = false,
    link: Boolean = false,
    beta: Boolean = false,
    tags: List<SettingsTag> = emptyList(),
    detail: String? = null,
    valueLabel: String? = null,
) {
    val popupManager = LocalPopupManager.current
    val focusRequester = remember { FocusRequester() }
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    val positionShape = settingsItemShape(LocalSettingsItemPosition.current)
    val allTags = if (beta) listOf(SettingsTag.beta()) + tags else tags

    var showPush by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    ListItem(
        selected = false,
        headlineContent = { SettingsItemHeadline(headlineContent, allTags, isFocused) },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 竖屏的取值在文字列里（第三行），横屏才画取值胶囊
                if (valueLabel != null && !isPortrait) {
                    SettingsValueChip(valueLabel, isFocused)
                }

                trailingContent()
                trailingIcon?.let {
                    Icon(it, contentDescription = null, modifier = Modifier.size(16.dp))
                }

                if (locK) {
                    Icon(
                        Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }

                if (remoteConfig) {
                    Icon(
                        Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }

                if (link) {
                    Icon(
                        Filled.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        // 竖屏 card 不透明；电视 card 72% 透出主题背景。聚焦反色，形状按分组位置（16 / 4）
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        supportingContent = {
            SettingsItemSupporting(
                description = supportingContent,
                valueLabel = if (isPortrait) valueLabel else null,
                detail = detail,
                rowFocused = isFocused,
            )
        },
        shape = positionShape ?: if (isPortrait) RoundedCornerShape(4.dp) else dynamicCinema.shapes.item,
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.hasFocus }
            .handleKeyEvents(
                onSelect = {
                    if (onSelect != null) {
                        if (!isPortrait) focusRequester.requestFocus()
                        onSelect()
                    }
                    else if (remoteConfig) {
                        popupManager.push(focusRequester, true)
                        showPush = true
                    }
                },
                onLongSelect = { onLongSelect() },
            ),
        index = if (positionShape != null) null else index,
    )

    SimplePopup(
        visibleProvider = { showPush },
        onDismissRequest = { showPush = false },
    ) {
        PushContent()
    }
}

@Composable
fun SettingsListItem(
    modifier: Modifier = Modifier,
    headlineContent: String,
    index: Int = 0,
    supportingContent: String? = null,
    trailingContent: String,
    trailingIcon: ImageVector? = null,
    onSelect: (() -> Unit)? = null,
    onLongSelected: () -> Unit = {},
    locK: Boolean = false,
    remoteConfig: Boolean = false,
    link: Boolean = false,
    beta: Boolean = false,
    tags: List<SettingsTag> = emptyList(),
    detail: String? = null,
) {
    SettingsListItem(
        modifier = modifier,
        headlineContent = headlineContent,
        index = index,
        supportingContent = supportingContent,
        trailingIcon = trailingIcon,
        onSelect = onSelect,
        onLongSelect = onLongSelected,
        locK = locK,
        remoteConfig = remoteConfig,
        link = link,
        beta = beta,
        tags = tags,
        detail = detail,
        valueLabel = trailingContent,
    )
}

/**
 * 设置项标题后的小标签：推荐（primaryContainer）、Beta / 实验性（tertiaryContainer）、条件（1dp 描边，如「仅 Media3」）。
 * 高 20dp、6dp 圆角（[TagSize.Small]）。
 */
@Immutable
data class SettingsTag(
    val kind: Kind,
    val label: String,
) {
    enum class Kind { Recommend, Beta, Condition }

    companion object {
        /** 推荐；[label] 可写成「推荐 Media3」这类带对象的文字 */
        @Composable
        fun recommend(label: String = stringResource(R.string.settings_tag_recommend)) =
            SettingsTag(Kind.Recommend, label)

        @Composable
        fun beta() = SettingsTag(Kind.Beta, stringResource(R.string.settings_tag_beta))

        /** 实验性：与 Beta 同色 */
        @Composable
        fun experimental() = SettingsTag(Kind.Beta, stringResource(R.string.settings_tag_experimental))

        /** 条件，如「仅 Media3」「需 SurfaceView」「经典样式」 */
        fun condition(label: String) = SettingsTag(Kind.Condition, label)
    }
}

/** 行在所在分组里的位置；由 [settingsSection] / [settingsAdvancedSection] 提供，行据此取分段圆角 */
@Immutable
data class SettingsItemPosition(val index: Int, val count: Int)

val LocalSettingsItemPosition = compositionLocalOf<SettingsItemPosition?> { null }

/** 分段圆角：组首上外角、组尾下外角、单行四角外角，其余内角；取共享令牌（低性能统一收成 4） */
@Composable
internal fun settingsItemShape(position: SettingsItemPosition?): Shape? {
    if (position == null) return null
    val shapes = LocalDynamicCinemaTokens.current.shapes
    val outer = shapes.segOuter
    val inner = shapes.segInner
    return remember(position, outer, inner) {
        val top = if (position.index == 0) outer else inner
        val bottom = if (position.index == position.count - 1) outer else inner
        RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
    }
}

/** 标题 + 标签；标签跟在标题后，放不下时换行 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsItemHeadline(
    title: String,
    tags: List<SettingsTag>,
    rowFocused: Boolean,
) {
    if (tags.isEmpty()) {
        Text(text = title)
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title)
            tags.forEach { SettingsTagView(it, rowFocused) }
        }
    }
}

@Composable
internal fun SettingsTagView(tag: SettingsTag, rowFocused: Boolean) {
    val colorScheme = MaterialTheme.colorScheme
    when (tag.kind) {
        SettingsTag.Kind.Recommend -> Tag(
            text = tag.label,
            size = TagSize.Small,
            colors = TagColors(colorScheme.primaryContainer, colorScheme.onPrimaryContainer),
        )

        SettingsTag.Kind.Beta -> Tag(
            text = tag.label,
            size = TagSize.Small,
            colors = TagColors(colorScheme.tertiaryContainer, colorScheme.onTertiaryContainer),
        )

        // 条件标签透明底、1dp 描边；聚焦行上描边与文字改用焦点内容色
        SettingsTag.Kind.Condition -> {
            val focusContent = LocalDynamicCinemaTokens.current.focus.content
            Tag(
                text = tag.label,
                size = TagSize.Small,
                outline = true,
                colors = if (rowFocused) {
                    TagColors(focusContent.copy(alpha = 0.4f), focusContent)
                } else {
                    TagColors(colorScheme.outline, colorScheme.onSurfaceVariant)
                },
            )
        }
    }
}

/**
 * 标题下的文字列：说明 / 取值（仅竖屏，主题色加粗）/ 技术细节。空的行不画。
 * 横屏不聚焦时说明只显示一行、不显示细节；聚焦后展开全文并显示细节。
 */
@Composable
internal fun SettingsItemSupporting(
    description: String?,
    valueLabel: String?,
    detail: String?,
    rowFocused: Boolean,
) {
    val isPortrait = isPortraitLayout()
    val showDetail = !detail.isNullOrBlank() && (isPortrait || rowFocused)
    if (description.isNullOrBlank() && valueLabel.isNullOrBlank() && !showDetail) return

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (!description.isNullOrBlank()) {
            val collapsed = !isPortrait && !rowFocused
            Text(
                text = description,
                maxLines = if (collapsed) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!valueLabel.isNullOrBlank()) {
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (showDetail) {
            Text(
                text = detail.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (isPortrait) MaterialTheme.colorScheme.onSurfaceVariant
                else LocalContentColor.current.copy(alpha = 0.78f),
            )
        }
    }
}

/** 取值胶囊：8dp、已选色；所在行聚焦时换成反色同族色（内容色 14% 底），长值单行省略 */
@Composable
internal fun SettingsValueChip(label: String, rowFocused: Boolean) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = Modifier.widthIn(max = 240.dp),
        shape = dynamicCinema.shapes.chip,
        color = if (rowFocused) dynamicCinema.focus.content.copy(alpha = 0.14f) else dynamicCinema.state.selected,
        contentColor = if (rowFocused) dynamicCinema.focus.content else dynamicCinema.state.onSelected,
    ) {
        Text(
            label,
            textAlign = TextAlign.Right,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Preview
@Composable
private fun SettingsListItemPreview() {
    MyTvTheme {
        SettingsListItem(
            headlineContent = "关于",
            supportingContent = "版本号",
            trailingContent = "1.0.0",
            trailingIcon = Filled.Circle,
            remoteConfig = true,
            locK = true,
            link = true,
        )
    }
}
