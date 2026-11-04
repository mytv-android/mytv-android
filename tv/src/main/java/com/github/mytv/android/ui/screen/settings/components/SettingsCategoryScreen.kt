package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.SegmentedGap
import com.github.mytv.android.ui.screen.settings.LocalSettingsNavRail
import com.github.mytv.android.ui.screen.settings.SettingsNavPaneGap
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.saveFocusRestorer

/**
 * 设置分类页。
 * - 传 [title]：新版页面。顶栏只留返回；竖屏大标题 + 摘要作为列表第一项随内容滚动，横屏标题 + 摘要固定在列表上方。
 *   内容用 [settingsSection] / [settingsAdvancedSection] 分组，每组各自成一个分段组。
 * - 不传 [title]：旧版页面，[header] 照旧画在顶栏，竖屏整列表裁成一个 16dp 圆角组（行形状靠各行的 index）。
 * - 在电视设置左侧导航的右栏里（[LocalSettingsNavRail]）：不画返回按钮（返回键回到导航），新版页面不要顶栏，
 *   进页面不抢焦点（由导航决定焦点在哪一侧），列表左边距收窄到 [SettingsNavPaneGap]。
 * - [pinnedContent]（新版页面用，如字幕预览）：不随列表滚动、不与列表重叠的内容。竖屏放在标题下、列表上方
 *   （此时标题也固定，不再作为列表第一项）；横屏放在列表右侧，占 40% 宽。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsCategoryScreen(
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    header: @Composable () -> Unit = {},
    headerExtra: @Composable (() -> Unit)? = null,
    pinnedContent: (@Composable () -> Unit)? = null,
    onBackPressed: () -> Unit = {},
    content: LazyListScope.(FocusRequester) -> Unit,
) {
    val isPortrait = isPortraitLayout()
    val inNavPane = LocalSettingsNavRail.current != null && !isPortrait
    val childPadding = rememberChildPadding().let {
        if (inNavPane) it.copy(start = SettingsNavPaneGap) else it
    }

    AppScreen(
        modifier = modifier
            .padding(top = 10.dp)
            // 竖屏是触摸操作，进页面就把焦点放到第一项会让它一直显示成高亮的「选中」样子
            .ifElse(!isPortrait && !inNavPane, Modifier.focusOnLaunched()),
        // 新版页面的标题在内容区，顶栏只留返回按钮；导航右栏里连返回按钮也不要
        header = when {
            title == null -> header
            inNavPane -> null
            else -> EmptyHeader
        },
        headerExtra = headerExtra,
        canBack = !inNavPane,
        onBackPressed = onBackPressed,
    ) {
        val firstItemFocusRequester = remember { FocusRequester() }
        val listState = rememberLazyListState()
        // 竖屏有固定内容时标题一起固定在列表上方；横屏固定内容放在列表右侧
        val pinnedAbove = pinnedContent != null && isPortrait
        val pinnedBeside = pinnedContent != null && !isPortrait

        Column {
            if (title != null && (!isPortrait || pinnedAbove)) {
                SettingsPageHeader(
                    title = title,
                    summary = summary,
                    modifier = Modifier.padding(start = childPadding.start, end = childPadding.end),
                )
            }

            if (pinnedAbove) {
                Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                    pinnedContent?.invoke()
                }
            }

            Row {
                LazyColumn(
                    modifier = Modifier
                        .ifElse(pinnedBeside, Modifier.weight(1f))
                        .ifElse(
                            Configs.uiFocusOptimize,
                            Modifier.saveFocusRestorer {
                                if (listState.firstVisibleItemIndex == 0) firstItemFocusRequester
                                else FocusRequester.Default
                            },
                        )
                        // 旧版竖屏：整组裁成 16dp 圆角，配合下面 4dp 的项形状，得到分段列表外观
                        .ifElse(
                            isPortrait && title == null,
                            Modifier
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                                .clip(RoundedCornerShape(16.dp)),
                        ),
                    state = listState,
                    contentPadding = when {
                        pinnedBeside -> childPadding.copy(top = 8.dp, end = 20.dp).paddingValues
                        !isPortrait && title != null -> childPadding.copy(top = 8.dp).paddingValues
                        !isPortrait -> childPadding.copy(top = 10.dp).paddingValues
                        title != null -> PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)
                        else -> PaddingValues(0.dp)
                    },
                    // 分组列表：行距 2dp（组首尾 16、中间 4 由行在分组里的位置决定），与手机、网页面板同一规格
                    verticalArrangement = Arrangement.spacedBy(if (isPortrait) SegmentedGap else 2.dp),
                ) {
                    if (title != null && isPortrait && !pinnedAbove) {
                        item(contentType = "settings_page_header") {
                            SettingsPageHeader(title = title, summary = summary)
                        }
                    }
                    content(firstItemFocusRequester)
                }

                if (pinnedBeside) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.4f)
                            .padding(top = 8.dp, end = childPadding.end),
                    ) {
                        pinnedContent?.invoke()
                    }
                }
            }
        }
    }
}

private val EmptyHeader: @Composable () -> Unit = {}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCategoryScreenPreview() {
    MyTvTheme {
        SettingsCategoryScreen {}
    }
}
