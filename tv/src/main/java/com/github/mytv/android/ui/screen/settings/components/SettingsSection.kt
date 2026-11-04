@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.settings.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined

/** 一个分组里的行；由 [settingsSection] / [settingsAdvancedSection] 的构建块收集 */
class SettingsSectionScope internal constructor() {
    internal val rows = mutableListOf<SettingsSectionRow>()

    /** 加一行；行内用 [SettingsListItem] / [SettingsChoiceItem] / [SettingsPickerItem]，圆角按位置自动取 */
    fun item(key: Any? = null, content: @Composable () -> Unit) {
        rows += SettingsSectionRow(key, content)
    }
}

internal class SettingsSectionRow(val key: Any?, val content: @Composable () -> Unit)

/**
 * 一个分组：小标题 + 分段列表（组首上外角、组尾下外角、其余内角，行距 2dp）。
 * [title] 为空时只留组间距。构建块里条件不满足的行直接不加，首尾圆角按实际行数算；一行都没有时整组不出现。
 * [key] 只用于小标题项的 LazyList key；行的 key 由 [SettingsSectionScope.item] 传。
 */
fun LazyListScope.settingsSection(
    title: String?,
    key: String? = null,
    content: SettingsSectionScope.() -> Unit,
) {
    val rows = SettingsSectionScope().apply(content).rows
    if (rows.isEmpty()) return

    item(key = key?.let { "settings_section_header:$it" }, contentType = SectionHeaderContentType) {
        SettingsSectionHeader(title)
    }
    settingsSectionRows(rows, offset = 0, count = rows.size)
}

/** 同 [settingsSection]，小标题用字符串资源 */
fun LazyListScope.settingsSection(
    @StringRes titleRes: Int,
    key: String? = null,
    content: SettingsSectionScope.() -> Unit,
) {
    val rows = SettingsSectionScope().apply(content).rows
    if (rows.isEmpty()) return

    item(key = key?.let { "settings_section_header:$it" }, contentType = SectionHeaderContentType) {
        SettingsSectionHeader(stringResource(titleRes))
    }
    settingsSectionRows(rows, offset = 0, count = rows.size)
}

/** 高级设置的展开状态：按页面 [key] 存（rememberSaveable），默认收起；[key] 变了（换了分类）重新收起 */
@Composable
fun rememberSettingsAdvancedState(key: String): MutableState<Boolean> =
    rememberSaveable(key) { mutableStateOf(false) }

/**
 * 页面底部的「高级设置」：先留组间距，再是一个分段组——首行是展开行（圆形图标、「高级设置」、
 * 「N 项 · 出问题时再调整」、展开时箭头转 90°），展开后各行接在它下面、同组同圆角规则。
 * 构建块里一行都没有时整组不出现。展开状态用 [rememberSettingsAdvancedState]。
 * [titleRes] / [summaryRes] 换展开行的标题与摘要（摘要带一个 %1$d 行数参数）。
 */
fun LazyListScope.settingsAdvancedSection(
    expanded: MutableState<Boolean>,
    key: String? = null,
    @StringRes titleRes: Int = R.string.settings_advanced,
    @StringRes summaryRes: Int = R.string.settings_advanced_summary,
    content: SettingsSectionScope.() -> Unit,
) {
    val rows = SettingsSectionScope().apply(content).rows
    if (rows.isEmpty()) return

    // 在构建块里读：展开 / 收起时列表随之增删行
    val isExpanded = expanded.value
    val count = 1 + if (isExpanded) rows.size else 0

    item(key = key?.let { "settings_advanced_gap:$it" }, contentType = SectionHeaderContentType) {
        SettingsSectionHeader(null)
    }
    item(key = key?.let { "settings_advanced:$it" }, contentType = AdvancedContentType) {
        CompositionLocalProvider(LocalSettingsItemPosition provides SettingsItemPosition(0, count)) {
            SettingsAdvancedItem(
                titleRes = titleRes,
                summaryRes = summaryRes,
                itemCount = rows.size,
                expanded = isExpanded,
                onToggle = { expanded.value = !expanded.value },
            )
        }
    }
    if (isExpanded) {
        settingsSectionRows(rows, offset = 1, count = count)
    }
}

private fun LazyListScope.settingsSectionRows(rows: List<SettingsSectionRow>, offset: Int, count: Int) {
    rows.forEachIndexed { index, row ->
        val position = SettingsItemPosition(offset + index, count)
        item(key = row.key, contentType = RowContentType) {
            CompositionLocalProvider(LocalSettingsItemPosition provides position) {
                row.content()
            }
        }
    }
}

private const val SectionHeaderContentType = "settings_section_header"
private const val AdvancedContentType = "settings_advanced"
private const val RowContentType = "settings_row"

/**
 * 分组小标题。竖屏：14sp、600、主题色，左缩进 16dp（与行内文字对齐）；
 * 横屏：同字号字重、次要色。[title] 为空只留组间距。上下边距已扣掉列表 2dp 行距。
 */
@Composable
fun SettingsSectionHeader(title: String?, modifier: Modifier = Modifier) {
    val isPortrait = isPortraitLayout()
    if (title.isNullOrBlank()) {
        Spacer(modifier = modifier.height(if (isPortrait) 24.dp else 16.dp))
        return
    }
    Text(
        text = title,
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = if (isPortrait) 18.dp else 12.dp,
                bottom = if (isPortrait) 6.dp else 4.dp,
            ),
        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
        fontWeight = FontWeight.SemiBold,
        color = if (isPortrait) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 页面标题。竖屏：大标题（30sp、600）+ 一行摘要，放在列表第一项，随内容滚动；
 * 横屏：分类标题（titleLarge 加粗）+ 摘要，固定在列表上方。
 */
@Composable
internal fun SettingsPageHeader(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
) {
    val isPortrait = isPortraitLayout()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (isPortrait) 8.dp else 0.dp,
                end = if (isPortrait) 8.dp else 0.dp,
                top = 4.dp,
                bottom = if (isPortrait) 12.dp else 4.dp,
            ),
    ) {
        Text(
            text = title,
            style = if (isPortrait) {
                MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 38.sp)
            } else {
                MaterialTheme.typography.titleLargeEmphasized
            },
            fontWeight = if (isPortrait) FontWeight.SemiBold else null,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!summary.isNullOrBlank()) {
            Text(
                text = summary,
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 「高级设置」展开行；竖屏带 40dp 圆形图标（电视不带），箭头展开时转 90° */
@Composable
private fun SettingsAdvancedItem(
    @StringRes titleRes: Int,
    @StringRes summaryRes: Int,
    itemCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    val shape = settingsItemShape(LocalSettingsItemPosition.current) ?: dynamicCinema.shapes.item
    val rotationSpec: FiniteAnimationSpec<Float> =
        if (DevicePerformance.isLowPerformance) snap() else MaterialTheme.motionScheme.fastSpatialSpec()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = rotationSpec,
        label = "advancedChevron",
    )
    // 图标圆只在竖屏画；lambda 无条件创建，按形态传入或传 null（电视不留前置空位）
    val leadingIcon: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Outlined.Settings,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    ListItem(
        selected = false,
        modifier = Modifier.handleKeyEvents(onSelect = onToggle),
        headlineContent = { Text(stringResource(titleRes)) },
        supportingContent = { Text(stringResource(summaryRes, itemCount)) },
        leadingContent = if (isPortrait) leadingIcon else null,
        trailingContent = {
            Icon(
                Filled.ChevronRight,
                contentDescription = null,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(chevronRotation),
                tint = LocalContentColor.current,
            )
        },
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        shape = shape,
        index = null,
    )
}
