package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.push.PushContent
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.designsystem.Icon.Filled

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
) {
    val popupManager = LocalPopupManager.current
    val focusRequester = remember { FocusRequester() }
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()

    var showPush by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    ListItem(
        selected = false,
        headlineContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(text = headlineContent)
                if (beta) {
                    Tag("Beta")
                }
            }
        },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                CompositionLocalProvider(LocalSettingsListItemFocused provides isFocused) {
                    trailingContent()
                }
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
        // 竖屏 card 不透明；电视 card 72% 透出主题背景。聚焦反色，形状按 index 分组（16 / 4）
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        supportingContent = { supportingContent?.let { Text(it) } },
        shape = if (isPortrait) RoundedCornerShape(4.dp) else dynamicCinema.shapes.item,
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
        index = index,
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
) {
    SettingsListItem(
        modifier = modifier,
        headlineContent = headlineContent,
        index = index,
        supportingContent = supportingContent,
        trailingContent = {
            // 取值胶囊：8dp、已选色；所在行聚焦时换成反色同族色（内容色 14% 底）
            val dynamicCinema = LocalDynamicCinemaTokens.current
            val rowFocused = LocalSettingsListItemFocused.current
            Surface(
                shape = dynamicCinema.shapes.chip,
                color = if (rowFocused) dynamicCinema.focus.content.copy(alpha = 0.14f) else dynamicCinema.state.selected,
                contentColor = if (rowFocused) dynamicCinema.focus.content else dynamicCinema.state.onSelected,
            ) {
                Text(
                    trailingContent,
                    textAlign = TextAlign.Right,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        },
        trailingIcon = trailingIcon,
        onSelect = onSelect,
        onLongSelect = onLongSelected,
        locK = locK,
        remoteConfig = remoteConfig,
        link = link,
        beta = beta,
    )
}

/** 设置行是否聚焦，供尾部的取值胶囊切换配色 */
private val LocalSettingsListItemFocused = compositionLocalOf { false }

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