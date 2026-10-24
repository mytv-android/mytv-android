package com.github.mytv.android.ui.screen.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.SegmentedGap
import com.github.mytv.android.ui.screen.components.portrait.SegmentedSelectedCorners
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.segmentedCorners
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.requestFocusRestorer
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.designsystem.Icon.asImageVector
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsCategoriesScreen(
    modifier: Modifier = Modifier,
    toSettingsCategoryScreen: (category: SettingsCategories) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier
            .padding(top = 10.dp)
            .focusOnLaunched(),
        header = { Text(stringResource(R.string.ui_dashboard_module_settings)) },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        if (isPortraitLayout()) {
            PortraitSettingsCategoryList(onSelect = toSettingsCategoryScreen)
        } else {
            val firstItemFocusRequester = remember { FocusRequester() }

            LazyVerticalGrid(
                modifier = Modifier.ifElse(
                    Configs.uiFocusOptimize,
                    Modifier.requestFocusRestorer { firstItemFocusRequester },
                ),
                columns = GridCells.Fixed(6),
                contentPadding = childPadding.copy(top = 10.dp).paddingValues,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(SettingsCategories.entries) {
                    SettingsCategoryItem(
                        modifier = Modifier.ifElse(
                            it == SettingsCategories.entries.first(),
                            Modifier.focusRequester(firstItemFocusRequester)
                        ),
                        title = it.title,
                        imageVector = it.icon,
                        onSelected = { toSettingsCategoryScreen(it) },
                    )
                }
            }
        }
    }
}

private val PortraitSettingsGroups: List<Pair<Int, List<SettingsCategories>>> = listOf(
    R.string.ui_portrait_settings_group_common to listOf(
        SettingsCategories.APP, SettingsCategories.IPTV, SettingsCategories.SERVICE,
        SettingsCategories.EPG, SettingsCategories.UI, SettingsCategories.THEME,
    ),
    R.string.ui_portrait_settings_group_playback to listOf(
        SettingsCategories.VIDEO_PLAYER, SettingsCategories.CONTROL,
        SettingsCategories.WEBVIEW_PLAYER, SettingsCategories.COMPONENTS,
    ),
    R.string.ui_portrait_settings_group_system to listOf(
        SettingsCategories.NETWORK, SettingsCategories.CLOUD_SYNC, SettingsCategories.UPDATE,
        SettingsCategories.PERMISSIONS, SettingsCategories.DEBUG, SettingsCategories.LOG,
    ),
)

@Composable
private fun PortraitSettingsCategoryList(onSelect: (SettingsCategories) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // 图标圆统一中性色（onSurface 8%），分组标题用次要色，主题色只留给状态
    val iconContainer = colors.onSurface.copy(alpha = 0.08f)
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        PortraitSettingsGroups.forEachIndexed { groupIndex, (titleRes, categories) ->
            item {
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = if (groupIndex == 0) 8.dp else 24.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(categories) { index, category ->
                PortraitPressable(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp),
                    corners = segmentedCorners(index, categories.size),
                    pressedCorners = SegmentedSelectedCorners,
                    color = portraitContainerColor(),
                    contentColor = colors.onSurface,
                    onClick = { onSelect(category) },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(iconContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                category.icon.asImageVector(),
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = stringResource(category.title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Filled.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 设置分类磁贴：图标与标签都在磁贴里；静止 card 72%，聚焦反色 + 1.04 缩放，圆角固定 12 */
@Composable
private fun SettingsCategoryItem(
    modifier: Modifier = Modifier,
    title: Int,
    imageVector: Int,
    onSelected: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .handleKeyEvents(onSelect = onSelected),
        shape = dynamicCinema.shapes.item,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedScale = dynamicCinema.focus.scale,
        isFocusable = true,
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector.asImageVector(),
                contentDescription = null,
                modifier = Modifier.size(30.dp),
            )
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

enum class SettingsCategories(
    val icon: Int,
    val title: Int,
) {
    APP(Outlined.DevicesRes, R.string.ui_channel_view_general),
    IPTV(Outlined.SubscriptionsRes, R.string.ui_channel_view_source),
    SERVICE(Outlined.SettingsInputSvideoRes, R.string.ui_python_service),
    EPG(Outlined.TvGuideRes, R.string.ui_channel_view_epg),
    UI(Outlined.DisplaySettingsRes, R.string.ui_channel_view_interface),
    THEME(Outlined.PaletteRes, R.string.ui_channel_view_theme),
    CONTROL(Outlined.ControlCameraRes, R.string.ui_channel_view_control),
    VIDEO_PLAYER(Outlined.PlayCircleRes, R.string.ui_channel_view_player),
    COMPONENTS(Outlined.CloudDownloadRes, R.string.ui_settings_components),
    WEBVIEW_PLAYER(Outlined.WebRes, R.string.ui_channel_view_webview_player),
    UPDATE(Outlined.SystemUpdateRes, R.string.ui_channel_view_update),
    // FAVORITE(Outlined.FavoriteRes, "收藏"),
    // EPG_RESERVE(Outlined.BookmarkBorderRes, "预约"),
    NETWORK(Outlined.WifiRes, R.string.ui_channel_view_network),
    CLOUD_SYNC(Outlined.CloudSyncRes, R.string.ui_channel_view_cloud_sync),
    PERMISSIONS(Outlined.ShieldRes, R.string.ui_channel_view_permissions),
    DEBUG(Outlined.BugReportRes, R.string.ui_channel_view_debug),
    LOG(Outlined.FormatListBulletedRes, R.string.ui_channel_view_log),
}

enum class SettingsSubCategories {
    IPTV_SOURCE,
    APP_LANGUAGE,
    APP_STARTUP_PAGE,
    IPTV_SOURCE_CACHE_TIME,
    CHANNEL_GROUP_VISIBILITY,
    CHANNEL_HIDDEN_LIST,
    IPTV_HYBRID_MODE,
    EPG_SOURCE,
    EPG_REFRESH_TIME_THRESHOLD,
    UI_CONTROL_ACTION,
    UI_TIME_SHOW_MODE,
    UI_CHANNEL_PREVIEW_PARALLEL_COUNT,
    UI_LAZY_RENDER_PARALLEL_COUNT,
    UI_LAZY_RENDER_INTERVAL,
    UI_DENSITY_SCALE_RATIO,
    UI_FONT_SCALE_RATIO,
    UI_SCREEN_ORIENTATION,
    UI_VIDEO_PLAYER_SUBTITLE,
    VIDEO_PLAYER_CONFIG,
    VIDEO_PLAYER_CORE,
    VIDEO_PLAYER_VOLUME_BALANCE,
    WEBVIEW_CORE,
    WEBVIEW_PLAYER_LOAD_TIMEOUT,
    WEBVIEW_LOADING_STYLE,
    WEBVIEW_RESOLUTION,
    WEBVIEW_UA_PRESET,
    WEBVIEW_LAYER_ACCEL,
    VIDEO_PLAYER_RENDER_MODE,
    VIDEO_PLAYER_RTSP_TRANSPORT,
    VIDEO_PLAYER_DISPLAY_MODE,
    VIDEO_PLAYER_SEEKTO_MODE,
    VIDEO_PLAYER_FRAME_RATE_FALLBACK,
    VIDEO_PLAYER_ENHANCEMENT,
    VIDEO_PLAYER_LOAD_TIMEOUT,
    VIDEO_PLAYER_BUFFER_TIME,
    VIDEO_PLAYER_STALL_RETRY,
    VIDEO_PLAYER_ASR,
    VIDEO_PLAYER_TRANSLATION,
    VIDEO_PLAYER_TRANSLATION_ENGINE,
    VIDEO_PLAYER_TRANSLATION_TARGET_LANG,
    VIDEO_PLAYER_TRANSLATION_STYLE,
    UPDATE_CHANNEL,
    CLOUD_SYNC_PROVIDER,
    UI_SETTINGS_DECODER_INFO,
    NETWORK_RETRY_COUNT,
    NETWORK_RETRY_INTERVAL,
    VIDEO_PLAYER_DECODER_REGEX,
    VIDEO_PLAYER_PROXY_RULES,
    CAST_PANEL,
    APP_BACKUP,
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCategoriesScreenPreview() {
    MyTvTheme {
        SettingsCategoriesScreen()
        PreviewWithLayoutGrids { }
    }
}

@Preview
@Composable
private fun SettingsCategoryItemThemePreview() {
    MyTvTheme {
        SettingsCategoryItem(
            modifier = Modifier
                .width(140.dp)
                .focusOnLaunched()
                .padding(20.dp),
            title = SettingsCategories.THEME.title,
            imageVector = SettingsCategories.THEME.icon,
        )
    }
}
