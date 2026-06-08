package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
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
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val modules = dashboardModules(
        favoriteEnable = Configs.iptvChannelFavoriteEnable,
        toLiveScreen = toLiveScreen,
        toChannelsScreen = toChannelsScreen,
        toFavoritesScreen = toFavoritesScreen,
        toSearchScreen = toSearchScreen,
        toEPGScreen = toEPGScreen,
        toMultiViewScreen = toMultiViewScreen,
        toPushScreen = toPushScreen,
        toSettingsScreen = toSettingsScreen,
        toAboutScreen = toAboutScreen,
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(dynamicCinema.spacing.compact),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_list_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = childPadding.start),
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            modules.chunked(3).forEachIndexed { chunkIndex, chunk ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    chunk.forEachIndexed { indexInChunk, module ->
                        val globalIndex = chunkIndex * 3 + indexInChunk
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            DashboardModuleItem(
                                modifier = if (globalIndex == 0) Modifier.focusOnLaunched() else Modifier,
                                imageVector = module.imageVector,
                                title = stringResource(module.title),
                                tag = module.tag,
                                isPrimary = module.isPrimary,
                                compact = true,
                                onSelected = module.onSelected,
                            )
                        }
                    }
                    // Fill empty slots to maintain grid alignment
                    repeat(3 - chunk.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Immutable
private data class DashboardModuleSpec(
    val imageVector: ImageVector,
    val title: Int,
    val tag: String? = null,
    val isPrimary: Boolean,
    val onSelected: () -> Unit,
)

@Composable
private fun dashboardModules(
    favoriteEnable: Boolean,
    toLiveScreen: () -> Unit,
    toChannelsScreen: () -> Unit,
    toFavoritesScreen: () -> Unit,
    toSearchScreen: () -> Unit,
    toEPGScreen: () -> Unit,
    toMultiViewScreen: () -> Unit,
    toPushScreen: () -> Unit,
    toSettingsScreen: () -> Unit,
    toAboutScreen: () -> Unit,
): List<DashboardModuleSpec> = buildList {
    add(DashboardModuleSpec(
        imageVector = Outlined.LiveTv,
        title = R.string.ui_dashboard_module_live,
        isPrimary = true,
        onSelected = toLiveScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.GridView,
        title = R.string.ui_dashboard_module_all_channels,
        isPrimary = true,
        onSelected = toChannelsScreen,
    ))
    if (favoriteEnable) {
        add(DashboardModuleSpec(
            imageVector = Outlined.Favorite,
            title = R.string.ui_dashboard_module_favorites,
            isPrimary = true,
            onSelected = toFavoritesScreen,
        ))
    }
    add(DashboardModuleSpec(
        imageVector = Outlined.TvGuide,
        title = R.string.ui_dashboard_module_epg_guide,
        tag = "BETA",
        isPrimary = true,
        onSelected = toEPGScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Search,
        title = R.string.ui_dashboard_module_search,
        isPrimary = true,
        onSelected = toSearchScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Settings,
        title = R.string.ui_dashboard_module_settings,
        isPrimary = false,
        onSelected = toSettingsScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Cards,
        title = R.string.ui_dashboard_module_multi_view,
        isPrimary = false,
        onSelected = toMultiViewScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.CloudUpload,
        title = R.string.ui_dashboard_module_push,
        isPrimary = false,
        onSelected = toPushScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Info,
        title = R.string.ui_dashboard_module_about,
        isPrimary = false,
        onSelected = toAboutScreen,
    ))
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
    }
}
