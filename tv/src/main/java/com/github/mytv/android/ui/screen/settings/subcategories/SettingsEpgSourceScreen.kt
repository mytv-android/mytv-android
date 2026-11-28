package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.ProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import com.github.mytv.core.util.utils.humanizeBytes
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Outlined
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

val LocalEpgSourceDetails = mutableStateMapOf<Int, EpgSourceDetail>()

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsEpgSourceScreen(
    modifier: Modifier = Modifier,
    currentEpgSourceProvider: () -> EpgSource = { EpgSource() },
    epgSourceListProvider: () -> EpgSourceList = { EpgSourceList() },
    onSetCurrent: (EpgSource) -> Unit = {},
    onDelete: (EpgSource) -> Unit = {},
    onClearCache: (EpgSource) -> Unit = {},
    onAddEpgSource: (EpgSource) -> Unit = {},
    onUpdateEpgSource: (EpgSource, EpgSource) -> Unit = { _, _ -> },
    onMoveEpgSource: (EpgSource, Int) -> Unit = { _, _ -> },
    onBackPressed: () -> Unit = {},
) {
    val epgSourceList = epgSourceListProvider()
    var isCreateSourceVisible by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<EpgSource?>(null) }

    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val firstItemFocusRequester = remember { FocusRequester() }
    var isFirstItemFocused by remember { mutableStateOf(false) }

    val settingsViewModel = settingsVM
    val coroutineScope = rememberCoroutineScope()
    val epgSourceDetails = LocalEpgSourceDetails
    val listLen = epgSourceList.size

    LaunchedEffect(epgSourceList) {
        withContext(Dispatchers.IO) {
            epgSourceList.forEach { epgSource ->
                // url blank logic is later below, but skip cache if blank
                if (epgSource.url.isBlank()) return@forEach
                if (epgSourceDetails[epgSource.hashCode()] == null) {
                    val (cacheSize, lastModified) = settingsViewModel.getEpgFileCacheInfo(epgSource)
                    if (cacheSize > 0) {
                        try {
                            val jsonFile = epgSource.cacheFile("json")
                            val binaryFile = epgSource.cacheFile("epgb")
                            val counts = when {
                                binaryFile.exists() ->
                                    com.github.mytv.core.data.repositories.epg.EpgBinary.readCounts(binaryFile)
                                jsonFile.exists() -> {
                                    val epgList = com.github.mytv.core.data.utils.Globals.json.decodeFromString<com.github.mytv.core.data.entities.epg.EpgList>(jsonFile.readText())
                                    epgList.size to epgList.sumOf { it.programmeList.size }
                                }
                                else -> null
                            }
                            if (counts != null) {
                                epgSourceDetails[epgSource.hashCode()] = EpgSourceDetail.Ready(
                                    channelCount = counts.first,
                                    programCount = counts.second,
                                    cacheSize = cacheSize,
                                    lastUpdate = lastModified,
                                )
                            }
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
                }
            }
        }
    }

    suspend fun refreshAll() {
        if (epgSourceDetails.values.any { it == EpgSourceDetail.Loading }) return
        epgSourceDetails.clear()
        epgSourceList.forEach { source ->
            if (source.url.isNotBlank()) {
                epgSourceDetails[source.hashCode()] = EpgSourceDetail.Loading
            }
        }

        epgSourceList.forEach { epgSource ->
            if (epgSource.url.isNotBlank()) {
                try {
                    val epgList = EpgRepository(epgSource).getEpgList(false)
                    val (cacheSize, lastModified) = settingsViewModel.getEpgFileCacheInfo(epgSource)
                    
                    epgSourceDetails[epgSource.hashCode()] = EpgSourceDetail.Ready(
                        channelCount = epgList.size,
                        programCount = epgList.sumOf { it.programmeList.size },
                        cacheSize = cacheSize,
                        lastUpdate = lastModified,
                    )
                } catch (_: Exception) {
                    epgSourceDetails[epgSource.hashCode()] = EpgSourceDetail.Error
                }
            }
        }
    }

    AppScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.settings_category_source)} / ${stringResource(R.string.ui_epg_source_custom)}") },
        headerExtra = {
            AppScaffoldHeaderBtn(
                title = stringResource(R.string.ui_refresh_all),
                imageVector = Filled.Refresh,
                onSelect = {
                    coroutineScope.launch {
                        refreshAll()
                    }
                },
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            modifier = Modifier
                .ifElse(
                    Configs.uiFocusOptimize && epgSourceList.isNotEmpty(),
                    Modifier.saveFocusRestorer { firstItemFocusRequester }
                )
                .padding(top = 10.dp),
            state = listState,
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(epgSourceList, key = { index, epgSource -> epgSource.hashCode() * 31 + index }, contentType = { _, _ -> "epg_source" }) { index, epgSource ->
                // epgSource.url 为空字符则跳过
                if (epgSource.url.isBlank()) return@itemsIndexed
                EpgSourceItem(
                    modifier = Modifier
                        .ifElse(
                            index == 0,
                            Modifier
                                .focusRequester(firstItemFocusRequester)
                                .onFocusChanged { isFirstItemFocused = it.isFocused },
                        ),
                    index = when (index) {
                        0 -> 1
                        listLen - 1 -> -1
                        else -> 0
                    },
                    epgSourceProvider = { epgSource },
                    epgSourceDetailProvider = {
                        epgSourceDetails[epgSource.hashCode()] ?: EpgSourceDetail.None
                    },
                    isSelectedProvider = { currentEpgSourceProvider() == epgSource },
                    onSetCurrent = { onSetCurrent(epgSource) },
                    onDelete = { onDelete(epgSource) },
                    onClearCache = { onClearCache(epgSource) },
                    onEdit = { editingSource = epgSource },
                    onMoveUp = if (index > 0) ({ onMoveEpgSource(epgSource, -1) }) else null,
                    onMoveDown = if (index < listLen - 1) ({ onMoveEpgSource(epgSource, 1) }) else null,
                )
            }

            item {
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { isCreateSourceVisible = true }),
                    headlineContent = { Text(stringResource(R.string.ui_add_other_playlists)) },
                    selected = false,
                )
            }
        }
    }

    if (isCreateSourceVisible) {
        EpgSourceEditDialog(
            existingSourcesProvider = { epgSourceList },
            onConfirm = {
                isCreateSourceVisible = false
                onAddEpgSource(it)
            },
            onDismissRequest = { isCreateSourceVisible = false },
        )
    }

    editingSource?.let { source ->
        EpgSourceEditDialog(
            editSource = source,
            existingSourcesProvider = { epgSourceList },
            onConfirm = {
                editingSource = null
                onUpdateEpgSource(source, it)
            },
            onDismissRequest = { editingSource = null },
        )
    }
}

@Composable
private fun EpgSourceItem(
    modifier: Modifier = Modifier,
    index: Int? = null,
    epgSourceProvider: () -> EpgSource = { EpgSource() },
    epgSourceDetailProvider: () -> EpgSourceDetail = { EpgSourceDetail.Loading },
    isSelectedProvider: () -> Boolean = { false },
    onSetCurrent: () -> Unit = {},
    onDelete: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onEdit: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val epgSource = epgSourceProvider()
    val epgSourceDetail = epgSourceDetailProvider()
    val isSelected = isSelectedProvider()
    val locale = java.util.Locale.getDefault()
    val timeFormat = remember(locale) { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale) }

    val popupManager = LocalPopupManager.current
    val focusRequester = remember { FocusRequester() }

    var actionsVisible by remember { mutableStateOf(false) }
    // 删除节目单源的二次确认：地址常带 token，删掉要重新配
    var deleteConfirmVisible by remember { mutableStateOf(false) }

    ListItem(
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
        index = index,
        headlineContent = { Text(epgSource.name) },
        supportingContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(epgSource.url)

                if (epgSourceDetail is EpgSourceDetail.Ready) {
                    if (epgSourceDetail.lastUpdate > 0) {
                        val time = timeFormat.format(java.util.Date(epgSourceDetail.lastUpdate))
                        val size = epgSourceDetail.cacheSize.humanizeBytes()
                        val info = stringResource(R.string.ui_settings_epg_source_item_info, epgSourceDetail.channelCount, epgSourceDetail.programCount, size, time)
                        Text(info)
                    }
                }
            }
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isSelected) {
                    Icon(Filled.CheckCircle, contentDescription = null)
                }

                when (epgSourceDetail) {
                    is EpgSourceDetail.Loading -> ProgressIndicator(
                        modifier = Modifier.width(24.dp),
                        color = LocalContentColor.current,
                    )
                    is EpgSourceDetail.Error -> Icon(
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
        SettingsEpgSourceActions(
            epgSourceProvider = { epgSource },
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
                LocalEpgSourceDetails.remove(epgSource.hashCode())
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
            title = "删除节目单源",
            text = "确定删除节目单源「${epgSource.name.orEmpty()}」？删除后需重新添加。",
            confirmText = stringResource(R.string.ui_channel_view_delete),
            onConfirm = onDelete,
            onDismissRequest = { deleteConfirmVisible = false },
        )
    }
}

@Composable
private fun SettingsEpgSourceActions(
    modifier: Modifier = Modifier,
    currentEpgSourceProvider: () -> EpgSource = { EpgSource() },
    epgSourceProvider: () -> EpgSource = { EpgSource() },
    onDismissRequest: () -> Unit = {},
    onSetCurrent: () -> Unit = {},
    onDelete: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onEdit: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val currentEpgSource = currentEpgSourceProvider()
    val epgSource = epgSourceProvider()

    Drawer(
        modifier = modifier.width(5.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            Text(
                epgSource.name,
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
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_channel_view_set_current),
                    imageVector = Outlined.Add,
                    onSelected = onSetCurrent,
                    disabled = currentEpgSource == epgSource,
                    modifier = Modifier.focusOnLaunched(),
                )
            }

            item {
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_channel_view_delete),
                    imageVector = Outlined.Delete,
                    onSelected = onDelete,
                )
            }

            item {
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_epg_source_edit),
                    imageVector = Outlined.Settings,
                    onSelected = onEdit,
                )
            }

            item {
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_settings_move_up),
                    imageVector = Outlined.KeyboardArrowUp,
                    onSelected = { onMoveUp?.invoke() },
                    disabled = onMoveUp == null,
                )
            }

            item {
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_settings_move_down),
                    imageVector = Outlined.KeyboardArrowDown,
                    onSelected = { onMoveDown?.invoke() },
                    disabled = onMoveDown == null,
                )
            }

            item {
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_channel_view_clear_cache),
                    imageVector = Outlined.ClearAll,
                    onSelected = onClearCache,
                )
            }

            item {
                SettingsEpgSourceActionItem(
                    title = stringResource(R.string.ui_return),
                    imageVector = Outlined.ArrowBackIosNew,
                    onSelected = onDismissRequest,
                )
            }
        }
    }
}

@Composable
private fun SettingsEpgSourceActionItem(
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

public sealed interface EpgSourceDetail {
    data object None : EpgSourceDetail
    data object Loading : EpgSourceDetail
    data object Error : EpgSourceDetail
    data class Ready(
        val channelCount: Int,
        val programCount: Int,
        val cacheSize: Long = 0,
        val lastUpdate: Long = 0,
    ) : EpgSourceDetail
}

@Preview
@Composable
private fun EpgSourceItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            EpgSourceItem(
                epgSourceProvider = { EpgSource.EXAMPLE },
            )


            EpgSourceItem(
                epgSourceProvider = { EpgSource.EXAMPLE },
                isSelectedProvider = { true },
            )

            EpgSourceItem(
                modifier = Modifier.focusOnLaunched(),
                epgSourceProvider = { EpgSourceList.EXAMPLE.first() },
                isSelectedProvider = { true },
            )
        }
    }
}

@Preview
@Composable
private fun SettingsEpgSourceActionsPreview() {
    MyTvTheme {
        SettingsEpgSourceActions()
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsEpgSourceScreenPreview() {
    MyTvTheme {
        SettingsEpgSourceScreen(
            currentEpgSourceProvider = { EpgSourceList.EXAMPLE.first() },
            epgSourceListProvider = { EpgSourceList.EXAMPLE },
        )
    }
}
