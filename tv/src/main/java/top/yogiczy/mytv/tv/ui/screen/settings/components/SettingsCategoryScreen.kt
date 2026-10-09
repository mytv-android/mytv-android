package top.yogiczy.mytv.tv.ui.screen.settings.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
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
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.components.portrait.SegmentedGap
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.isPortraitLayout
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsCategoryScreen(
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
    headerExtra: @Composable (() -> Unit)? = null,
    onBackPressed: () -> Unit = {},
    content: LazyListScope.(FocusRequester) -> Unit,
) {
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    AppScreen(
        modifier = modifier
            .padding(top = 10.dp)
            // 竖屏是触摸操作，进页面就把焦点放到第一项会让它一直显示成高亮的「选中」样子
            .ifElse(!isPortraitLayout(), Modifier.focusOnLaunched()),
        header = header,
        headerExtra = headerExtra,
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        val firstItemFocusRequester = remember { FocusRequester() }
        val listState = rememberLazyListState()

        val isPortrait = isPortraitLayout()
        LazyColumn(
            modifier = Modifier
                .ifElse(
                    Configs.uiFocusOptimize,
                    Modifier.saveFocusRestorer {
                        if (listState.firstVisibleItemIndex == 0) firstItemFocusRequester
                        else FocusRequester.Default
                    },
                )
                // 竖屏：整组裁成 16dp 圆角，配合下面 4dp 的项形状，得到分段列表外观
                .ifElse(
                    isPortrait,
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                        .clip(RoundedCornerShape(16.dp)),
                ),
            state = listState,
            contentPadding = if (isPortrait) PaddingValues(0.dp) else childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(if (isPortrait) SegmentedGap else dynamicCinema.spacing.compact),
        ) {
            content(firstItemFocusRequester)
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCategoryScreenPreview() {
    MyTvTheme {
        SettingsCategoryScreen {}
    }
}
