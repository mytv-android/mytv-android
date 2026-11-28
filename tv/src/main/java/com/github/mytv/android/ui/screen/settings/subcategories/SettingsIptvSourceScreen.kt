package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.utils.TagName
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.core.util.utils.humanizeBytes
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsIptvSourceScreen(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    iptvSourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    onSetCurrent: (IptvSource) -> Unit = {},
    onDelete: (IptvSource) -> Unit = {},
    onClearCache: (IptvSource) -> Unit = {},
    onAddIptvSource: (IptvSource) -> Unit = {},
    onUpdateIptvSource: (IptvSource, IptvSource) -> Unit = { _, _ -> },
    onMoveIptvSource: (IptvSource, Int) -> Unit = { _, _ -> },
    refresh: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val iptvSourceList = IptvSourceList(iptvSourceListProvider())
    val settingsViewModel = settingsVM
    val refreshViewModel: SettingsIptvSourceRefreshViewModel =
        SettingsIptvSourceRefreshViewModel.instance ?: viewModel<SettingsIptvSourceRefreshViewModel>().also {
            SettingsIptvSourceRefreshViewModel.instance = it
        }

    refreshViewModel.loadCachedDetails(iptvSourceList, settingsViewModel)

    AppScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.settings_category_source)} / ${stringResource(R.string.ui_custom_subscription_source)}") },
        headerExtra = {
            AppScaffoldHeaderBtn(
                title = stringResource(R.string.ui_refresh_all),
                imageVector = Filled.Refresh,
                onSelect = {
                    refreshViewModel.refreshAll(iptvSourceList, settingsViewModel) {
                        refresh()
                    }
                },
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        SettingsIptvSourceContent(
            currentIptvSourceProvider = currentIptvSourceProvider,
            iptvSourceListProvider = { iptvSourceList },
            iptvSourceDetailsProvider = { refreshViewModel.iptvSourceDetails },
            onSetCurrent = onSetCurrent,
            onDelete = onDelete,
            onClearCache = onClearCache,
            onAddIptvSource = onAddIptvSource,
            onUpdateIptvSource = onUpdateIptvSource,
            onMoveIptvSource = onMoveIptvSource,
        )
    }
}

@Composable
private fun SettingsIptvSourceContent(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    iptvSourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    iptvSourceDetailsProvider: () -> Map<Int, IptvSourceDetail> = { emptyMap() },
    onSetCurrent: (IptvSource) -> Unit = {},
    onDelete: (IptvSource) -> Unit = {},
    onClearCache: (IptvSource) -> Unit = {},
    onAddIptvSource: (IptvSource) -> Unit = {},
    onUpdateIptvSource: (IptvSource, IptvSource) -> Unit = { _, _ -> },
    onMoveIptvSource: (IptvSource, Int) -> Unit = { _, _ -> },
) {
    val iptvSourceList = iptvSourceListProvider()

    // 聚合配置只能引用普通订阅源，按身份去重避免同名同址项重复出现
    val aggregateCandidateSources = iptvSourceList
        .filter { !it.isAggregate }
        .distinctBy { it.name to it.url }

    // 成员解析依赖全局源列表，按列表整体缓存，避免条目重组时反复解码配置
    val aggregateMemberNames = remember(iptvSourceList) {
        iptvSourceList.filter { it.isAggregate }.associate { source ->
            source to IptvSourceLoader.resolveAggregateSubSources(source).joinToString("、") { it.name }
        }
    }

    var isCreateAggregateVisible by remember { mutableStateOf(false) }
    var editingAggregateSource by remember { mutableStateOf<IptvSource?>(null) }
    var isCreateSourceVisible by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<IptvSource?>(null) }

    val childPadding = rememberChildPadding()
    val listLen = iptvSourceList.size
    LazyColumn(
        modifier = modifier.padding(top = 10.dp),
        contentPadding = childPadding.copy(top = 10.dp).paddingValues,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        itemsIndexed(iptvSourceList, contentType = { _, _ -> "iptv-source" }) { index, iptvSource ->
            IptvSourceItem(
                index = when (index) {
                    0 -> 1
                    listLen - 1 -> -1
                    else -> 0
                },
                iptvSourceProvider = { iptvSource },
                iptvSourceDetailProvider = {
                    iptvSourceDetailsProvider()[iptvSource.hashCode()] ?: IptvSourceDetail.None
                },
                isSelectedProvider = { currentIptvSourceProvider() == iptvSource },
                aggregateMemberNamesProvider = { aggregateMemberNames[iptvSource].orEmpty() },
                onSetCurrent = { onSetCurrent(iptvSource) },
                onDelete = { onDelete(iptvSource) },
                onClearCache = { onClearCache(iptvSource) },
                onEditAggregate = { editingAggregateSource = iptvSource },
                onEdit = { editingSource = iptvSource },
                onMoveUp = if (index > 0) ({ onMoveIptvSource(iptvSource, -1) }) else null,
                onMoveDown = if (index < listLen - 1) ({ onMoveIptvSource(iptvSource, 1) }) else null,
            )
        }

        item {
            ListItem(
                modifier = Modifier.handleKeyEvents(onSelect = { isCreateSourceVisible = true }),
                headlineContent = { Text(stringResource(R.string.ui_add_other_iptv_sources)) },
                selected = false,
            )
        }

        item {
            ListItem(
                modifier = Modifier.handleKeyEvents(onSelect = { isCreateAggregateVisible = true }),
                headlineContent = { Text(stringResource(R.string.ui_add_iptv_aggregate_source)) },
                selected = false,
            )
        }
    }

    if (isCreateAggregateVisible) {
        val aggregateBaseName = stringResource(R.string.iptv_source_aggregate)

        AggregateIptvSourceDialog(
            candidateSourcesProvider = { aggregateCandidateSources },
            defaultNameProvider = {
                var name = aggregateBaseName
                var suffix = 1
                while (iptvSourceList.any { it.name == name }) {
                    suffix++
                    name = "$aggregateBaseName$suffix"
                }
                name
            },
            onConfirm = {
                isCreateAggregateVisible = false
                onAddIptvSource(it)
            },
            onDismissRequest = { isCreateAggregateVisible = false },
        )
    }

    editingAggregateSource?.let { source ->
        AggregateIptvSourceDialog(
            candidateSourcesProvider = { aggregateCandidateSources },
            editSource = source,
            onConfirm = {
                editingAggregateSource = null
                onUpdateIptvSource(source, it)
            },
            onDismissRequest = { editingAggregateSource = null },
        )
    }

    if (isCreateSourceVisible) {
        IptvSourceEditDialog(
            existingSourcesProvider = { iptvSourceList },
            onConfirm = {
                isCreateSourceVisible = false
                onAddIptvSource(it)
            },
            onDismissRequest = { isCreateSourceVisible = false },
        )
    }

    editingSource?.let { source ->
        IptvSourceEditDialog(
            editSource = source,
            existingSourcesProvider = { iptvSourceList },
            onConfirm = {
                editingSource = null
                onUpdateIptvSource(source, it)
            },
            onDismissRequest = { editingSource = null },
        )
    }
}

@Composable
private fun IptvSourceItem(
    modifier: Modifier = Modifier,
    index : Int? = null,
    iptvSourceProvider: () -> IptvSource = { IptvSource() },
    iptvSourceDetailProvider: () -> IptvSourceDetail = { IptvSourceDetail.Loading },
    isSelectedProvider: () -> Boolean = { false },
    aggregateMemberNamesProvider: () -> String = { "" },
    onSetCurrent: () -> Unit = {},
    onDelete: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onEditAggregate: () -> Unit = {},
    onEdit: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val iptvSource = iptvSourceProvider()
    val iptvSourceDetail = iptvSourceDetailProvider()
    val isSelected = isSelectedProvider()
    val locale = java.util.Locale.getDefault()
    val timeFormat = remember(locale) { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale) }

    val popupManager = LocalPopupManager.current
    val focusRequester = remember { FocusRequester() }

    var actionsVisible by remember { mutableStateOf(false) }
    // 删除订阅源的二次确认：自定义源靠手输地址，删掉要重新配
    var deleteConfirmVisible by remember { mutableStateOf(false) }

    ListItem(
        index = index,
        modifier = modifier
            .focusRequester(focusRequester)
            .handleKeyEvents(
                onSelect = {
                    popupManager.push(focusRequester, true)
                    actionsVisible = true
                },
                onLongSelect = {
                    popupManager.push(focusRequester, true)
                    actionsVisible = true
                },
            ),
        headlineContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(iptvSource.name)

                if (!iptvSource.name.isNullOrEmpty()) {
                    Tag(
                        iptvSource.TagName(),
                        colors = TagDefaults.colors(
                            containerColor = LocalContentColor.current.copy(0.1f)
                        ),
                    )
                }

                if (!iptvSource.transformJs.isNullOrEmpty()) {
                    Tag(
                        stringResource(R.string.ui_convert_js),
                        colors = TagDefaults.colors(
                            containerColor = LocalContentColor.current.copy(0.1f)
                        ),
                    )
                }
            }
        },
        supportingContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (iptvSource.isAggregate) {
                    Text(stringResource(R.string.ui_iptv_aggregate_sources, aggregateMemberNamesProvider()))
                } else {
                    Text(iptvSource.url)
                }

                if (!iptvSource.httpUserAgent.isNullOrBlank()) {
                    Text("UA: ${iptvSource.httpUserAgent}")
                }

                if (!iptvSource.httpHeaders.isNullOrBlank()) {
                    Text("${stringResource(R.string.ui_iptv_source_custom_headers)}: ${iptvSource.httpHeaders}")
                }

                if (iptvSourceDetail is IptvSourceDetail.Ready) {
                    val info = StringBuilder().apply {
                        if (iptvSourceDetail.lastUpdate > 0) {
                            val time = timeFormat.format(java.util.Date(iptvSourceDetail.lastUpdate))
                            val size = iptvSourceDetail.cacheSize.humanizeBytes()
                            append("\n")
                            append(stringResource(R.string.ui_settings_iptv_source_item_info, iptvSourceDetail.channelGroupCount, iptvSourceDetail.channelCount, size, time))
                        }
                    }.toString()
                    Text(info)
                }
            }
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isSelected) {
                    Icon(Filled.CheckCircle, contentDescription = null)
                }

                when (iptvSourceDetail) {
                    is IptvSourceDetail.Loading -> ProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = LocalContentColor.current,
                    )
                    is IptvSourceDetail.Error -> Icon(
                        Filled.Error,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )

                    else -> Unit
                }
            }
        },
        selected = isSelected,
    )

    SimplePopup(
        visibleProvider = { actionsVisible },
        onDismissRequest = { actionsVisible = false },
    ) {
        SettingsIptvSourceActions(
            iptvSourceProvider = { iptvSource },
            onDismissRequest = { actionsVisible = false },
            onSetCurrent = {
                onSetCurrent()
                actionsVisible = false
            },
            onDelete = {
                deleteConfirmVisible = true
                actionsVisible = false
            },
            onClearCache = {
                onClearCache()
                actionsVisible = false
            },
            onEditAggregate = {
                onEditAggregate()
                actionsVisible = false
            },
            onEdit = {
                onEdit()
                actionsVisible = false
            },
            onMoveUp = onMoveUp?.let {
                {
                    it()
                    actionsVisible = false
                }
            },
            onMoveDown = onMoveDown?.let {
                {
                    it()
                    actionsVisible = false
                }
            },
        )
    }

    if (deleteConfirmVisible) {
        ConfirmDialog(
            title = "删除订阅源",
            text = "确定删除订阅源「${iptvSource.name.orEmpty()}」？删除后需重新添加。",
            confirmText = stringResource(R.string.ui_channel_view_delete),
            onConfirm = onDelete,
            onDismissRequest = { deleteConfirmVisible = false },
        )
    }
}

@Composable
private fun SettingsIptvSourceActions(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    iptvSourceProvider: () -> IptvSource = { IptvSource() },
    onDismissRequest: () -> Unit = {},
    onSetCurrent: () -> Unit = {},
    onDelete: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onEditAggregate: () -> Unit = {},
    onEdit: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val currentIptvSource = currentIptvSourceProvider()
    val iptvSource = iptvSourceProvider()

    Drawer(
        modifier = modifier.width(5.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            Text(
                iptvSource.name,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SettingsIptvSourceActionItem(
                    title = stringResource(R.string.ui_channel_view_set_current),
                    imageVector = Outlined.Add,
                    onSelected = onSetCurrent,
                    disabled = currentIptvSource == iptvSource,
                    modifier = Modifier.focusOnLaunched(),
                )
            }

            item {
                SettingsIptvSourceActionItem(
                    title = stringResource(R.string.ui_channel_view_delete),
                    imageVector = Outlined.Delete,
                    onSelected = onDelete,
                )
            }

            if (iptvSource.isAggregate) {
                item {
                    SettingsIptvSourceActionItem(
                        title = stringResource(R.string.ui_edit_iptv_aggregate_source),
                        imageVector = Outlined.FormatListBulleted,
                        onSelected = onEditAggregate,
                    )
                }
            } else {
                item {
                    SettingsIptvSourceActionItem(
                        title = stringResource(R.string.ui_iptv_source_edit),
                        imageVector = Outlined.Settings,
                        onSelected = onEdit,
                    )
                }
            }

            item {
                SettingsIptvSourceActionItem(
                    title = stringResource(R.string.ui_settings_move_up),
                    imageVector = Outlined.KeyboardArrowUp,
                    onSelected = { onMoveUp?.invoke() },
                    disabled = onMoveUp == null,
                )
            }

            item {
                SettingsIptvSourceActionItem(
                    title = stringResource(R.string.ui_settings_move_down),
                    imageVector = Outlined.KeyboardArrowDown,
                    onSelected = { onMoveDown?.invoke() },
                    disabled = onMoveDown == null,
                )
            }

            item {
                SettingsIptvSourceActionItem(
                    title = stringResource(R.string.ui_channel_view_clear_cache),
                    imageVector = Outlined.ClearAll,
                    onSelected = onClearCache,
                )
            }

            item {
                SettingsIptvSourceActionItem(
                    title = stringResource(R.string.ui_return),
                    imageVector = Outlined.ArrowBackIosNew,
                    onSelected = onDismissRequest,
                )
            }
        }
    }
}

@Composable
private fun SettingsIptvSourceActionItem(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector,
    onSelected: () -> Unit = {},
    disabled: Boolean = false,
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .ifElse(
                !disabled,
                Modifier.handleKeyEvents(onSelect = onSelected),
            ),
        selected = false,
        leadingContent = { Icon(imageVector, contentDescription = null) },
        headlineContent = { Text(title) },
        enabled = !disabled,
    )
}

public sealed interface IptvSourceDetail {
    data object None : IptvSourceDetail
    data object Loading : IptvSourceDetail
    data object Error : IptvSourceDetail
    data class Ready(
        val channelGroupCount: Int,
        val channelCount: Int,
        val lineCount: Int,
        val cacheSize: Long = 0,
        val lastUpdate: Long = 0,
    ) : IptvSourceDetail
}

@Preview
@Composable
private fun SettingsIptvSourceItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            IptvSourceItem(
                iptvSourceProvider = { IptvSource.EXAMPLE },
            )

            IptvSourceItem(
                iptvSourceProvider = { IptvSource.EXAMPLE },
                iptvSourceDetailProvider = { IptvSourceDetail.Ready(10, 100, lineCount = 1000) },
            )

            IptvSourceItem(
                iptvSourceProvider = { IptvSource.EXAMPLE },
                iptvSourceDetailProvider = { IptvSourceDetail.Error },
            )

            IptvSourceItem(
                iptvSourceProvider = { IptvSource.EXAMPLE },
                isSelectedProvider = { true },
            )

            IptvSourceItem(
                modifier = Modifier.focusOnLaunched(),
                iptvSourceProvider = { IptvSource.EXAMPLE },
                iptvSourceDetailProvider = { IptvSourceDetail.Error },
                isSelectedProvider = { true },
            )
        }
    }
}

@Preview
@Composable
private fun SettingsIptvSourceActionsPreview() {
    MyTvTheme {
        SettingsIptvSourceActions()
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsIptvSourceScreenPreview() {
    MyTvTheme {
        SettingsIptvSourceScreen(
            currentIptvSourceProvider = { IptvSourceList.EXAMPLE.first() },
            iptvSourceListProvider = { IptvSourceList.EXAMPLE },
            onSetCurrent = {},
        )
    }
}
