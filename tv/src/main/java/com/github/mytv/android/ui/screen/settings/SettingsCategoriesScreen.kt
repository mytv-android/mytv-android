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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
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
    toSettingsSubCategoryScreen: (subCategory: SettingsSubCategories) -> Unit = {},
    onOpenSearch: () -> Unit = {},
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
            var keyword by rememberSaveable { mutableStateOf("") }
            // 就地切换开关后触发重组，刷新结果里的取值
            var revision by remember { mutableIntStateOf(0) }
            val entries = rememberSettingsSearchEntries()
            val categoryNames = SettingsCategories.entries.associateWith { stringResource(it.title) }
            val entriesSignature = entries.joinToString("|") { "${it.title}\u0001${it.value}\u0001${it.switchOn}" }
            val categorySignature = categoryNames.values.joinToString("|")
            val index = remember(entriesSignature, categorySignature) { SettingsSearchIndex(entries, categoryNames) }
            val results = remember(index, keyword, revision) { index.search(keyword) }
            val onSelectResult: (SettingsSearchEntry) -> Unit = { entry ->
                val subCategory = entry.subCategory
                val toggle = entry.onToggle
                when {
                    subCategory != null -> toSettingsSubCategoryScreen(subCategory)
                    entry.isSwitch && toggle != null -> {
                        toggle.invoke()
                        revision++
                    }
                    else -> toSettingsCategoryScreen(entry.category)
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                TextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = { Text(stringResource(R.string.ui_settings_search_hint)) },
                    leadingIcon = { Icon(Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = portraitContainerColor(),
                        unfocusedContainerColor = portraitContainerColor(),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                when {
                    keyword.isBlank() -> PortraitSettingsCategoryList(onSelect = toSettingsCategoryScreen)

                    results.isEmpty() -> Text(
                        text = stringResource(R.string.ui_settings_search_no_result) + "\n" +
                            stringResource(R.string.ui_settings_search_no_result_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )

                    else -> SettingsSearchResults(
                        results = results,
                        onSelect = onSelectResult,
                        grouped = true,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    )
                }
            }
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
                item {
                    SettingsCategoryItem(
                        modifier = Modifier.focusRequester(firstItemFocusRequester),
                        title = R.string.ui_settings_search,
                        imageVector = Outlined.SearchRes,
                        onSelected = onOpenSearch,
                    )
                }
                items(SettingsCategories.entries) {
                    SettingsCategoryItem(
                        title = it.title,
                        imageVector = it.icon,
                        onSelected = { toSettingsCategoryScreen(it) },
                    )
                }
            }
        }
    }
}

/** 竖屏分类列表的分组与顺序；大屏分栏时右栏默认显示其中第一项（见 SettingsScreen） */
internal val PortraitSettingsGroups: List<Pair<Int, List<SettingsCategories>>> = listOf(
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
    UI_GESTURE_ZONES,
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
