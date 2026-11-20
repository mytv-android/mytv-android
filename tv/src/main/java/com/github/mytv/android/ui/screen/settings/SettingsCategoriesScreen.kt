package com.github.mytv.android.ui.screen.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.SegmentedGap
import com.github.mytv.android.ui.screen.components.portrait.SegmentedSelectedCorners
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.segmentedCorners
import com.github.mytv.android.ui.screen.settings.components.SettingsPageHeader
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.designsystem.Icon.asImageVector

/**
 * 设置首页（竖屏；大屏左右两栏时是左栏）。电视 / 横屏不用它，见 [SettingsNavRail]。
 * 大标题「设置」、搜索框；没输入时是订阅源英雄卡 + 四组分类，输入后就地显示搜索结果。
 */
@Composable
fun SettingsCategoriesScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    toSettingsCategoryScreen: (category: SettingsCategories) -> Unit = {},
    toSettingsSubCategoryScreen: (subCategory: SettingsSubCategories) -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    var keyword by rememberSaveable { mutableStateOf("") }
    // 就地切换开关后触发重组，刷新结果里的取值
    var revision by remember { mutableIntStateOf(0) }
    val entries = rememberSettingsSearchEntries(onCheckUpdate = onCheckUpdate)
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

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        // 顶栏只留返回按钮，大标题在列表第一项随内容滚动
        header = EmptyHeader,
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "settings_home_title") {
                SettingsPageHeader(
                    title = stringResource(R.string.ui_dashboard_module_settings),
                    summary = null,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            item(key = "settings_home_search") {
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
            }

            when {
                keyword.isBlank() -> {
                    item(key = "settings_home_hero") {
                        val channelGroupList = channelGroupListProvider()
                        val channelCount = remember(channelGroupList) { channelGroupList.sumOf { it.channelList.size } }
                        SettingsSourceHeroCard(
                            sourceCount = settingsViewModel.iptvSourceList.size,
                            currentSourceName = settingsViewModel.iptvSourceCurrent.name,
                            channelCount = channelCount,
                            onAdd = { toSettingsSubCategoryScreen(SettingsSubCategories.IPTV_SOURCE) },
                            onManage = { toSettingsCategoryScreen(SettingsCategories.SOURCE) },
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        )
                    }
                    portraitSettingsCategoryGroups(onSelect = toSettingsCategoryScreen)
                }

                results.isEmpty() -> item(key = "settings_home_no_result") {
                    Text(
                        text = stringResource(R.string.ui_settings_search_no_result) + "\n" +
                            stringResource(R.string.ui_settings_search_no_result_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )
                }

                else -> settingsSearchResultGroups(results = results, onSelect = onSelectResult)
            }
        }
    }
}

private val EmptyHeader: @Composable () -> Unit = {}

/** 四组分类：组标题 + 分段列表（40dp 图标圆、标题、一行摘要、箭头） */
private fun LazyListScope.portraitSettingsCategoryGroups(
    onSelect: (SettingsCategories) -> Unit,
) {
    PortraitSettingsGroups.forEachIndexed { groupIndex, (titleRes, categories) ->
        item(key = "settings_home_group_$titleRes") {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = 32.dp,
                    top = if (groupIndex == 0) 16.dp else 24.dp,
                    bottom = 8.dp,
                ),
            )
        }
        itemsIndexed(categories, key = { _, category -> "settings_home_category_${category.name}" }) { index, category ->
            PortraitSettingsCategoryRow(
                category = category,
                corners = segmentedCorners(index, categories.size),
                onClick = { onSelect(category) },
                modifier = Modifier.padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (index < categories.lastIndex) SegmentedGap else 0.dp,
                ),
            )
        }
    }
}

@Composable
private fun PortraitSettingsCategoryRow(
    category: SettingsCategories,
    corners: Corners,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    PortraitPressable(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        corners = corners,
        pressedCorners = SegmentedSelectedCorners,
        color = portraitContainerColor(),
        contentColor = colors.onSurface,
        onClick = onClick,
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 图标圆统一中性色（onSurface 8%），主题色只留给状态
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    category.icon.asImageVector(),
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(category.title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(category.summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Filled.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

/**
 * 订阅源英雄卡：与首页「继续观看」卡同一套语言——中性容器、20dp 圆角（shapes.hero），主题色只给「添加订阅源」主按钮。
 * 首行订阅源图标 + 「订阅源 · 正在用「名称」」，大号频道数 + 小字单位，一行订阅源个数，底部主按钮「添加订阅源」+ 文字按钮「管理」。
 * 没有订阅源时只留「还没有订阅源」和添加按钮。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSourceHeroCard(
    sourceCount: Int,
    currentSourceName: String,
    channelCount: Int,
    onAdd: () -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val isEmpty = sourceCount == 0

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(LocalDynamicCinemaTokens.current.shapes.hero)
            .background(portraitContainerColor())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Outlined.Subscriptions,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = if (isEmpty) stringResource(R.string.settings_section_source_iptv)
                else stringResource(R.string.settings_hero_current, currentSourceName),
                style = typography.labelLarge,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isEmpty) {
            Text(
                text = stringResource(R.string.settings_hero_empty),
                style = typography.titleLarge,
                color = colors.onSurface,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "$channelCount",
                        modifier = Modifier.alignByBaseline(),
                        style = typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_hero_channels_unit),
                        modifier = Modifier.alignByBaseline(),
                        style = typography.titleMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(R.string.settings_hero_source_count, sourceCount),
                    style = typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PortraitPressable(
                modifier = Modifier.height(40.dp),
                corners = Corners.all(20.dp),
                pressedCorners = Corners.all(12.dp),
                color = colors.primary,
                contentColor = colors.onPrimary,
                onClick = onAdd,
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.settings_hero_add),
                        style = typography.labelLargeEmphasized,
                    )
                }
            }
            if (!isEmpty) {
                PortraitPressable(
                    modifier = Modifier.height(40.dp),
                    corners = Corners.all(20.dp),
                    pressedCorners = Corners.all(12.dp),
                    color = Color.Transparent,
                    contentColor = colors.primary,
                    onClick = onManage,
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.settings_hero_manage),
                        modifier = Modifier.padding(horizontal = 16.dp),
                        style = typography.labelLargeEmphasized,
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

/** 分类所在的组：竖屏首页按组列出，电视导航按组留间距 */
enum class SettingsCategoryGroup(@StringRes val title: Int) {
    WATCH(R.string.settings_group_watch),
    PERSONALIZE(R.string.settings_group_personalize),
    CONNECT(R.string.settings_group_connect),
    SYSTEM(R.string.settings_group_system),
}

enum class SettingsCategories(
    val icon: Int,
    /** 已选时的实心图标（电视导航的当前分类） */
    val selectedIcon: Int,
    @StringRes val title: Int,
    @StringRes val summary: Int,
    val group: SettingsCategoryGroup,
) {
    SOURCE(
        Outlined.SubscriptionsRes,
        Filled.SubscriptionsRes,
        R.string.settings_category_source,
        R.string.settings_category_source_summary,
        SettingsCategoryGroup.WATCH,
    ),
    PLAYER(
        Outlined.PlayCircleRes,
        Filled.PlayCircleRes,
        R.string.settings_category_player,
        R.string.settings_category_player_summary,
        SettingsCategoryGroup.WATCH,
    ),
    ENHANCE(
        Outlined.SubtitlesRes,
        Filled.SubtitlesRes,
        R.string.settings_category_enhance,
        R.string.settings_category_enhance_summary,
        SettingsCategoryGroup.WATCH,
    ),
    CHANNELS(
        Outlined.FormatListBulletedRes,
        Filled.FormatListBulletedRes,
        R.string.settings_category_channels,
        R.string.settings_category_channels_summary,
        SettingsCategoryGroup.WATCH,
    ),
    LOOK(
        Outlined.PaletteRes,
        Filled.PaletteRes,
        R.string.settings_category_look,
        R.string.settings_category_look_summary,
        SettingsCategoryGroup.PERSONALIZE,
    ),
    CONTROL(
        Outlined.ControlCameraRes,
        Filled.ControlCameraRes,
        R.string.settings_category_control,
        R.string.settings_category_control_summary,
        SettingsCategoryGroup.PERSONALIZE,
    ),
    CAST(
        // 没有线性版投屏图标，已选与未选同一个
        Filled.CastRes,
        Filled.CastRes,
        R.string.settings_category_cast,
        R.string.settings_category_cast_summary,
        SettingsCategoryGroup.CONNECT,
    ),
    NETWORK(
        Outlined.WifiRes,
        Filled.WifiRes,
        R.string.settings_category_network,
        R.string.settings_category_network_summary,
        SettingsCategoryGroup.CONNECT,
    ),
    SYNC(
        Outlined.CloudSyncRes,
        Filled.CloudSyncRes,
        R.string.settings_category_sync,
        R.string.settings_category_sync_summary,
        SettingsCategoryGroup.CONNECT,
    ),
    APP(
        Outlined.DevicesRes,
        Filled.DevicesRes,
        R.string.settings_category_app,
        R.string.settings_category_app_summary,
        SettingsCategoryGroup.SYSTEM,
    ),
    DEBUG(
        Outlined.BugReportRes,
        Filled.BugReportRes,
        R.string.settings_category_debug,
        R.string.settings_category_debug_summary,
        SettingsCategoryGroup.SYSTEM,
    ),
}

/** 按组排好的分类；竖屏首页、电视导航共用。大屏分栏时右栏默认显示第一项（见 SettingsScreen） */
internal val PortraitSettingsGroups: List<Pair<Int, List<SettingsCategories>>> =
    SettingsCategoryGroup.entries.map { group ->
        group.title to SettingsCategories.entries.filter { it.group == group }
    }

enum class SettingsSubCategories {
    IPTV_SOURCE,
    CHANNEL_GROUP_VISIBILITY,
    CHANNEL_HIDDEN_LIST,
    EPG_SOURCE,
    UI_VIDEO_PLAYER_SUBTITLE,
    VIDEO_PLAYER_ENHANCEMENT,
    VIDEO_PLAYER_FILTER,
    VIDEO_PLAYER_ASR,
    VIDEO_PLAYER_TRANSLATION,
    VIDEO_PLAYER_TRANSLATION_STYLE,
    UI_SETTINGS_DECODER_INFO,
    VIDEO_PLAYER_DECODER_REGEX,
    VIDEO_PLAYER_PROXY_RULES,
    CAST_PANEL,
    MCP,
    APP_BACKUP,
    CACHE_MANAGEMENT,

    // 原先是一级分类的页面，改版后从分类页里进入
    WEBVIEW_PLAYER,
    PYTHON_SERVICE,
    PERMISSIONS,
    LOG,
    COMPONENTS,
    THEME,
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun SettingsCategoriesScreenPreview() {
    MyTvTheme {
        SettingsCategoriesScreen()
    }
}
