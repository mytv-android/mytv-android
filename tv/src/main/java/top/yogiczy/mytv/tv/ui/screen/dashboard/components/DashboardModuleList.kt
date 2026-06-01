package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.LazyRow
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Outlined

@Composable
fun DashboardModuleList(
    modifier: Modifier = Modifier,
    toLiveScreen: () -> Unit = {},
    toChannelsScreen: () -> Unit = {},
    toFavoritesScreen: () -> Unit = {},
    toSearchScreen: () -> Unit = {},
    toEPGScreen: () -> Unit = {},
    toMultiViewScreen: () -> Unit = {},
    toPushScreen: () -> Unit = {},
    toSettingsScreen: () -> Unit = {},
    toAboutScreen: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val favoriteEnable = Configs.iptvChannelFavoriteEnable

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_list_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = childPadding.start),
        )
        LazyRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(15.dp),
            contentPadding = PaddingValues(start = childPadding.start, end = childPadding.end),
        ) { runtime ->
            // Primary destinations: visually stronger
            item {
                DashboardModuleItem(
                    modifier = Modifier
                        .focusRequester(runtime.firstItemFocusRequester)
                        .handleKeyEvents(onLeft = { runtime.scrollToLast() }),
                    imageVector = Outlined.LiveTv,
                    title = stringResource(R.string.ui_dashboard_module_live),
                    isPrimary = true,
                    onSelected = toLiveScreen,
                )
            }

            item {
                DashboardModuleItem(
                    imageVector = Outlined.TvGuide,
                    title = stringResource(R.string.ui_dashboard_module_epg_guide),
                    isPrimary = true,
                    onSelected = toEPGScreen,
                    tag = "BETA",
                )
            }

            item {
                DashboardModuleItem(
                    imageVector = Outlined.GridView,
                    title = stringResource(R.string.ui_dashboard_module_all_channels),
                    isPrimary = true,
                    onSelected = toChannelsScreen,
                )
            }

            if (favoriteEnable) {
                item {
                    DashboardModuleItem(
                        imageVector = Outlined.Favorite,
                        title = stringResource(R.string.ui_dashboard_module_favorites),
                        isPrimary = true,
                        onSelected = toFavoritesScreen,
                    )
                }
            }

            item {
                DashboardModuleItem(
                    imageVector = Outlined.Search,
                    title = stringResource(R.string.ui_dashboard_module_search),
                    isPrimary = true,
                    onSelected = toSearchScreen,
                )
            }

            item {
                DashboardModuleItem(
                    imageVector = Outlined.Cards,
                    title = stringResource(R.string.ui_dashboard_module_multi_view),
                    isPrimary = true,
                    onSelected = toMultiViewScreen,
                )
            }

            // Utility destinations: visually quieter
            item {
                DashboardModuleItem(
                    imageVector = Outlined.CloudUpload,
                    title = stringResource(R.string.ui_dashboard_module_push),
                    isPrimary = false,
                    onSelected = toPushScreen,
                )
            }

            item {
                DashboardModuleItem(
                    imageVector = Outlined.Settings,
                    title = stringResource(R.string.ui_dashboard_module_settings),
                    isPrimary = false,
                    onSelected = toSettingsScreen,
                )
            }

            item {
                DashboardModuleItem(
                    modifier = Modifier
                        .focusRequester(runtime.lastItemFocusRequester)
                        .handleKeyEvents(onRight = { runtime.scrollToFirst() }),
                    imageVector = Outlined.Info,
                    title = stringResource(R.string.ui_dashboard_module_about),
                    isPrimary = false,
                    onSelected = toAboutScreen,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardModuleListPreview() {
    MyTvTheme {
        AppScreen {
            DashboardModuleList(
                modifier = Modifier.padding(vertical = 20.dp),
            )
        }
        // PreviewWithLayoutGrids { }
    }
}
