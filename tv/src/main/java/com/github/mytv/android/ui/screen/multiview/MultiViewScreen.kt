package com.github.mytv.android.ui.screen.multiview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelFirstOrNull
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.multiview.components.MultiViewItem
import com.github.mytv.android.ui.screen.multiview.components.MultiViewLayout
import com.github.mytv.android.ui.screen.search.components.SearchKeyboard
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.ForceLandscapeEffect
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.R
import androidx.compose.ui.platform.LocalContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import androidx.compose.ui.unit.dp

private enum class MultiViewNameMode {
    Save,
    Rename,
}

private data class MultiViewNameDialogState(
    val mode: MultiViewNameMode,
    val schemeId: String? = null,
    val initialName: String = "",
)

@Composable
fun MultiViewScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    onBackPressed: () -> Unit = {},
) {
    ForceLandscapeEffect()
    TrackScreen("multiview")
    val context = LocalContext.current
    val firstChannel = channelGroupListProvider().channelFirstOrNull() ?: Channel.EMPTY
    val channelList = remember { mutableStateListOf(firstChannel) }
    val schemeList = remember {
        mutableStateListOf<Configs.MultiViewScheme>().apply { addAll(Configs.uiMultiViewSchemeList) }
    }

    var activeSchemeId by remember { mutableStateOf<String?>(null) }
    var zoomInIndex by remember { mutableStateOf<Int?>(null) }
    var schemeSelectorVisible by remember { mutableStateOf(false) }
    var schemeActionsVisible by remember { mutableStateOf(false) }
    var selectedScheme by remember { mutableStateOf<Configs.MultiViewScheme?>(null) }
    // 方案删除的二次确认：删的是用户调好的分屏组合，不可撤销
    var schemeDeleteConfirmVisible by remember { mutableStateOf(false) }
    var nameDialogState by remember { mutableStateOf<MultiViewNameDialogState?>(null) }

    fun setChannels(channels: List<Channel>) {
        val normalized = channels.distinct().take(MULTI_VIEW_MAX_COUNT)
        channelList.clear()
        channelList.addAll(if (normalized.isEmpty()) listOf(firstChannel) else normalized)
        zoomInIndex = null
    }

    fun updateSchemes(list: List<Configs.MultiViewScheme>) {
        val normalized = list
            .sortedByDescending { it.updatedAt }
            .take(MULTI_VIEW_SCHEME_MAX_SIZE)

        schemeList.clear()
        schemeList.addAll(normalized)
        Configs.uiMultiViewSchemeList = Configs.MultiViewSchemeList(normalized)
    }

    fun touchScheme(scheme: Configs.MultiViewScheme) {
        updateSchemes(
            schemeList
                .filterNot { it.id == scheme.id }
                .toMutableList()
                .apply { add(0, scheme.copy(updatedAt = System.currentTimeMillis())) },
        )
    }

    fun createNewSchemeName(): String {
        return context.getString(R.string.ui_multiview_scheme_default_name) +
            SimpleDateFormat("yyyyMMddHHmm", Locale.getDefault()).format(Date())
    }

    fun saveCurrentScheme(name: String) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            Snackbar.show(context.getString(R.string.ui_multiview_scheme_name_empty))
            return
        }

        val existing = activeSchemeId?.let { activeId -> schemeList.firstOrNull { it.id == activeId } }
        val savingId = existing?.id ?: UUID.randomUUID().toString()
        val savingScheme = Configs.MultiViewScheme(
            id = savingId,
            name = trimmedName,
            channelList = channelList.toList(),
            updatedAt = System.currentTimeMillis(),
        )

        updateSchemes(
            schemeList
                .filterNot { it.id == savingId }
                .toMutableList()
                .apply { add(0, savingScheme) },
        )
        activeSchemeId = savingId
        Snackbar.show(context.getString(R.string.ui_multiview_scheme_save_success))
    }

    fun saveCurrentSchemeQuick() {
        val name = activeSchemeId
            ?.let { activeId -> schemeList.firstOrNull { it.id == activeId }?.name }
            ?: createNewSchemeName()
        saveCurrentScheme(name)
    }

    val settings = settingsVM

    fun applyRecentFourChannels() {
        // 融合频道一期不进多屏同看（要两个播放器才出得来）
        val recent = settings.iptvChannelHistoryList
            .filter { FusionListOps.fusionIdOf(it) == null }
            .take(4)
        if (recent.isEmpty()) {
            Snackbar.show(context.getString(R.string.ui_multiview_recent_four_empty))
            return
        }
        activeSchemeId = null
        setChannels(recent)
        Snackbar.show(context.getString(R.string.ui_multiview_recent_four_applied, recent.size))
    }

    AppScreen(
        modifier = modifier,
        onBackPressed = onBackPressed,
    ) {
        MultiViewLayout(
            count = channelList.size,
            keyList = channelList.map { it.hashCode() },
            zoomInIndex = zoomInIndex,
        ) { index ->
            MultiViewItem(
                channelGroupListProvider = channelGroupListProvider,
                epgListProvider = epgListProvider,
                channelProvider = { channelList[index] },
                viewIndexProvider = { index },
                viewCountProvider = { channelList.size },
                zoomInIndexProvider = { zoomInIndex },
                onAddChannel = {
                    if (channelList.size >= MULTI_VIEW_MAX_COUNT) {
                        Snackbar.show("${context.getString(R.string.ui_multi_view_max_count_exceeded)}${MULTI_VIEW_MAX_COUNT}")
                        return@MultiViewItem
                    }

                    if (channelList.contains(it)) {
                        Snackbar.show(context.getString(R.string.ui_multi_view_channel_exists))
                        return@MultiViewItem
                    }

                    channelList.add(it)
                },
                onRemoveChannel = {
                    if (channelList.size == 1) {
                        Snackbar.show(context.getString(R.string.ui_multi_view_channel_minimum))
                        return@MultiViewItem
                    }

                    if (channelList.indexOf(it) == zoomInIndex) zoomInIndex = null
                    channelList.remove(it)

                    if (channelList.size <= 1) zoomInIndex = null
                },
                onChangeChannel = {
                    if (channelList.contains(it)) {
                        Snackbar.show(context.getString(R.string.ui_multi_view_channel_exists))
                        return@MultiViewItem
                    }

                    channelList[index] = it
                },
                onZoomIn = { zoomInIndex = index },
                onZoomOut = { zoomInIndex = null },
                onMoveTo = { newIndex ->
                    if (newIndex == index) return@MultiViewItem

                    val temp = channelList[index]
                    channelList[index] = channelList[newIndex]
                    channelList[newIndex] = temp
                },
                onSaveScheme = {
                    saveCurrentSchemeQuick()
                },
                onSaveSchemeWithName = {
                    val initialName =
                        activeSchemeId
                            ?.let { activeId -> schemeList.firstOrNull { it.id == activeId }?.name }
                            ?: createNewSchemeName()
                    nameDialogState = MultiViewNameDialogState(
                        mode = MultiViewNameMode.Save,
                        initialName = initialName,
                    )
                },
                onOpenSchemeList = {
                    schemeSelectorVisible = true
                },
                onApplyRecentFourChannels = { applyRecentFourChannels() },
            )
        }
    }

    SimplePopup(
        visibleProvider = { schemeSelectorVisible },
        onDismissRequest = { schemeSelectorVisible = false },
    ) {
        MultiViewSchemeSelector(
            schemeListProvider = { schemeList },
            onDismissRequest = { schemeSelectorVisible = false },
            onCreateNew = {
                activeSchemeId = null
                setChannels(listOf(firstChannel))
                schemeSelectorVisible = false
            },
            onSelectScheme = { scheme ->
                activeSchemeId = scheme.id
                setChannels(scheme.channelList)
                touchScheme(scheme)
                schemeSelectorVisible = false
            },
            onLongSelectScheme = { scheme ->
                selectedScheme = scheme
                schemeActionsVisible = true
            },
        )
    }

    SimplePopup(
        visibleProvider = { schemeActionsVisible && selectedScheme != null },
        onDismissRequest = {
            schemeActionsVisible = false
            selectedScheme = null
        },
    ) {
        val target = selectedScheme ?: return@SimplePopup
        MultiViewSchemeActions(
            schemeProvider = { target },
            onDismissRequest = {
                schemeActionsVisible = false
                selectedScheme = null
            },
            onCopyAsNew = {
                activeSchemeId = null
                setChannels(target.channelList)
                schemeActionsVisible = false
                selectedScheme = null
                schemeSelectorVisible = false
                Snackbar.show(context.getString(R.string.ui_multiview_scheme_copy_as_new_success))
            },
            onRename = {
                nameDialogState = MultiViewNameDialogState(
                    mode = MultiViewNameMode.Rename,
                    schemeId = target.id,
                    initialName = target.name,
                )
                schemeActionsVisible = false
            },
            onDelete = {
                schemeActionsVisible = false
                schemeDeleteConfirmVisible = true
            },
        )
    }

    if (schemeDeleteConfirmVisible) {
        selectedScheme?.let { target ->
            ConfirmDialog(
                title = "删除方案",
                text = "确定删除多画面方案「${target.name}」？",
                confirmText = stringResource(R.string.ui_multiview_action_delete),
                onConfirm = {
                    updateSchemes(schemeList.filterNot { it.id == target.id })
                    if (activeSchemeId == target.id) activeSchemeId = null
                },
                onDismissRequest = {
                    schemeDeleteConfirmVisible = false
                    selectedScheme = null
                },
            )
        }
    }

    SimplePopup(
        visibleProvider = { nameDialogState != null },
        onDismissRequest = { nameDialogState = null },
    ) {
        val state = nameDialogState ?: return@SimplePopup
        MultiViewSchemeNameDialog(
            title = if (state.mode == MultiViewNameMode.Save) {
                stringResource(R.string.ui_multiview_action_save_scheme)
            } else {
                stringResource(R.string.ui_multiview_scheme_rename)
            },
            initialName = state.initialName,
            onDismissRequest = { nameDialogState = null },
            onConfirm = { inputName ->
                when (state.mode) {
                    MultiViewNameMode.Save -> saveCurrentScheme(inputName)
                    MultiViewNameMode.Rename -> {
                        val trimmedName = inputName.trim()
                        if (trimmedName.isEmpty()) {
                            Snackbar.show(context.getString(R.string.ui_multiview_scheme_name_empty))
                            return@MultiViewSchemeNameDialog
                        }

                        val targetId = state.schemeId ?: return@MultiViewSchemeNameDialog
                        updateSchemes(
                            schemeList.map {
                                if (it.id == targetId) it.copy(name = trimmedName, updatedAt = System.currentTimeMillis()) else it
                            }
                        )
                    }
                }
                nameDialogState = null
                selectedScheme = null
            },
        )
    }
}

@Composable
private fun MultiViewSchemeSelector(
    modifier: Modifier = Modifier,
    schemeListProvider: () -> List<Configs.MultiViewScheme> = { emptyList() },
    onDismissRequest: () -> Unit = {},
    onCreateNew: () -> Unit = {},
    onSelectScheme: (Configs.MultiViewScheme) -> Unit = {},
    onLongSelectScheme: (Configs.MultiViewScheme) -> Unit = {},
) {
    val schemeList = schemeListProvider()

    Drawer(
        modifier = modifier.width(7.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            Text(
                stringResource(R.string.ui_multiview_scheme_recent),
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ListItem(
                    modifier = Modifier
                        .focusOnLaunched()
                        .handleKeyEvents(onSelect = onCreateNew),
                    selected = false,
                    leadingContent = { Icon(Outlined.Add, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.ui_multiview_scheme_create_new)) },
                )
            }

            items(schemeList, key = { it.id }) { scheme ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onSelectScheme(scheme) },
                        onLongSelect = { onLongSelectScheme(scheme) },
                    ),
                    selected = false,
                    leadingContent = { Icon(Outlined.LibraryBooks, contentDescription = null) },
                    headlineContent = { Text(scheme.name) },
                    supportingContent = {
                        Text(
                            stringResource(
                                R.string.ui_multiview_scheme_screen_count,
                                scheme.channelList.size,
                            )
                        )
                    },
                )
            }

            if (schemeList.isEmpty()) {
                item {
                    ListItem(
                        selected = false,
                        enabled = false,
                        headlineContent = { Text(stringResource(R.string.ui_multiview_scheme_empty)) },
                    )
                }
            }

            item {
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = onDismissRequest),
                    selected = false,
                    leadingContent = { Icon(Outlined.ArrowBackIosNew, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.ui_return)) },
                )
            }
        }
    }
}

@Composable
private fun MultiViewSchemeActions(
    modifier: Modifier = Modifier,
    schemeProvider: () -> Configs.MultiViewScheme = { Configs.MultiViewScheme() },
    onDismissRequest: () -> Unit = {},
    onCopyAsNew: () -> Unit = {},
    onRename: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val scheme = schemeProvider()

    Drawer(
        modifier = modifier.width(5.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            Text(
                scheme.name,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                MultiViewSchemeActionItem(
                    modifier = Modifier.focusOnLaunched(),
                    title = stringResource(R.string.ui_multiview_scheme_copy_as_new),
                    imageVector = Outlined.ContentCopy,
                    onSelected = onCopyAsNew,
                )
            }

            item {
                MultiViewSchemeActionItem(
                    title = stringResource(R.string.ui_multiview_scheme_rename),
                    imageVector = Outlined.Topic,
                    onSelected = onRename,
                )
            }

            item {
                MultiViewSchemeActionItem(
                    title = stringResource(R.string.ui_multiview_action_delete),
                    imageVector = Outlined.Delete,
                    onSelected = onDelete,
                )
            }

            item(span = { GridItemSpan(2) }) {
                MultiViewSchemeActionItem(
                    title = stringResource(R.string.ui_return),
                    imageVector = Outlined.ArrowBackIosNew,
                    onSelected = onDismissRequest,
                )
            }
        }
    }
}

@Composable
private fun MultiViewSchemeActionItem(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector,
    onSelected: () -> Unit = {},
    disabled: Boolean = false,
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .ifElse(!disabled, Modifier.handleKeyEvents(onSelect = onSelected)),
        selected = false,
        leadingContent = { Icon(imageVector, contentDescription = null) },
        headlineContent = { Text(title) },
        enabled = !disabled,
    )
}

@Composable
private fun MultiViewSchemeNameDialog(
    modifier: Modifier = Modifier,
    title: String,
    initialName: String = "",
    onDismissRequest: () -> Unit = {},
    onConfirm: (String) -> Unit = {},
) {
    var inputName by remember(initialName) { mutableStateOf(initialName) }

    Drawer(
        modifier = modifier.width(7.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            Text(
                title,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = inputName,
                onValueChange = { inputName = it },
                singleLine = true,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MultiViewSchemeActionItem(
                    modifier = Modifier.weight(1f),
                    title = stringResource(R.string.ui_password_dialog_confirm),
                    imageVector = Outlined.Check,
                    onSelected = { onConfirm(inputName) },
                )
                MultiViewSchemeActionItem(
                    modifier = Modifier.weight(1f),
                    title = stringResource(R.string.ui_password_dialog_cancel),
                    imageVector = Outlined.Close,
                    onSelected = onDismissRequest,
                )
            }

            SearchKeyboard(
                modifier = Modifier.width(4.gridColumns()),
                onInput = { inputName += it },
                onDelete = { if (inputName.isNotEmpty()) inputName = inputName.dropLast(1) },
                onClear = { inputName = "" },
            )
        }
    }
}

private const val MULTI_VIEW_SCHEME_MAX_SIZE = 20
const val MULTI_VIEW_MAX_COUNT = 9