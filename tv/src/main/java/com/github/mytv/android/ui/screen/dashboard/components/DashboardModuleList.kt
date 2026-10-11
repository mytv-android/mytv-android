package com.github.mytv.android.ui.screen.dashboard.components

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
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Outlined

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

    // 导航磁贴：3 列、12dp 间距，图标与文字都放进磁贴
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_list_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
internal data class DashboardModuleSpec(
    val imageVector: ImageVector,
    val title: Int,
    val tag: String? = null,
    val onSelected: () -> Unit,
)

@Composable
internal fun dashboardModules(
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
        onSelected = toLiveScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.GridView,
        title = R.string.ui_dashboard_module_all_channels,
        onSelected = toChannelsScreen,
    ))
    if (favoriteEnable) {
        add(DashboardModuleSpec(
            imageVector = Outlined.Favorite,
            title = R.string.ui_dashboard_module_favorites,
            onSelected = toFavoritesScreen,
        ))
    }
    add(DashboardModuleSpec(
        imageVector = Outlined.TvGuide,
        title = R.string.ui_dashboard_module_epg_guide,
        tag = "BETA",
        onSelected = toEPGScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Search,
        title = R.string.ui_dashboard_module_search,
        onSelected = toSearchScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Settings,
        title = R.string.ui_dashboard_module_settings,
        onSelected = toSettingsScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Cards,
        title = R.string.ui_dashboard_module_multi_view,
        onSelected = toMultiViewScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.CloudUpload,
        title = R.string.ui_dashboard_module_push,
        onSelected = toPushScreen,
    ))
    add(DashboardModuleSpec(
        imageVector = Outlined.Info,
        title = R.string.ui_dashboard_module_about,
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
