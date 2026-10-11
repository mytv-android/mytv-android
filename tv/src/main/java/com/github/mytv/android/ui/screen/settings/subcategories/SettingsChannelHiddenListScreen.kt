package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.LocalPopupManager
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsTextEditDialog
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsChannelHiddenListScreen(
    modifier: Modifier = Modifier,
    channelHiddenListProvider: () -> List<String> = { listOf() },
    onChannelHiddenListChange: (List<String>) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val channelHiddenList = channelHiddenListProvider()
    var showAddDialog by remember { mutableStateOf(false) }
    var editingRegex by remember { mutableStateOf<String?>(null) }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_source)} / ${stringResource(R.string.ui_channel_hidden_list)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        Column(
            modifier = Modifier.padding(childPadding.copy(top = 10.dp).paddingValues)
        ) {
            ListItem(
                modifier = Modifier
                    .handleKeyEvents(onSelect = { showAddDialog = true }),
                leadingContent = { Icon(Filled.Add, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.ui_channel_hidden_list_add)) },
                supportingContent = { Text(stringResource(R.string.ui_channel_hidden_list_add_desc)) },
                selected = false,
            )

            Spacer(modifier = Modifier.padding(top = 10.dp))

            if (channelHiddenList.isEmpty()) {
                Text(
                    text = stringResource(R.string.ui_channel_hidden_list_empty),
                    modifier = Modifier.padding(top = 20.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(adaptiveColumns(landscape = 4, portrait = 2)),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(channelHiddenList) { regexStr ->
                        ChannelHiddenListItem(
                            regexStr = regexStr,
                            onDelete = {
                                onChannelHiddenListChange(channelHiddenList - regexStr)
                            },
                            onEdit = { editingRegex = regexStr },
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var inputRegex by remember { mutableStateOf("") }
        val focusRequester = remember { FocusRequester() }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.ui_channel_hidden_list_add),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(vertical = 10.dp)
                ) {
                    OutlinedTextField(
                        value = inputRegex,
                        onValueChange = { inputRegex = it },
                        singleLine = true,
                        placeholder = { Text(".*测试.*") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        )
                    )
                }
            },
            confirmButton = {
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        if (inputRegex.isNotBlank() && !channelHiddenList.contains(inputRegex)) {
                            onChannelHiddenListChange(channelHiddenList + inputRegex)
                        }
                        showAddDialog = false
                    }),
                    headlineContent = { Text(stringResource(R.string.ui_password_dialog_confirm), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                    selected = false,
                )
            },
            dismissButton = {
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        showAddDialog = false
                    }),
                    headlineContent = { Text(stringResource(R.string.ui_password_dialog_clear), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                    selected = false,
                )
            }
        )

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
    }

    editingRegex?.let { original ->
        SettingsTextEditDialog(
            title = stringResource(R.string.ui_channel_hidden_list_edit),
            initialValue = original,
            label = stringResource(R.string.ui_channel_hidden_list),
            placeholder = ".*测试.*",
            onConfirm = { updated ->
                if (updated.isNotBlank() && (updated == original || updated !in channelHiddenList)) {
                    onChannelHiddenListChange(channelHiddenList.map { if (it == original) updated else it })
                }
                editingRegex = null
            },
            onDismissRequest = { editingRegex = null },
        )
    }
}

@Composable
private fun ChannelHiddenListItem(
    modifier: Modifier = Modifier,
    regexStr: String,
    onDelete: () -> Unit = {},
    onEdit: () -> Unit = {},
) {
    val popupManager = LocalPopupManager.current
    val focusRequester = remember { FocusRequester() }

    var isFocused by remember { mutableStateOf(false) }
    var actionsVisible by remember { mutableStateOf(false) }

    ListItem(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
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
            Text(
                regexStr,
                maxLines = 1,
                modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
            )
        },
        trailingContent = {
            Icon(
                Filled.VisibilityOff,
                contentDescription = null,
            )
        },
        selected = false,
    )

    SimplePopup(
        visibleProvider = { actionsVisible },
        onDismissRequest = { actionsVisible = false },
    ) {
        Drawer(
            modifier = Modifier.width(3.gridColumns()),
            onDismissRequest = { actionsVisible = false },
            position = DrawerPosition.Center,
            header = {
                Text(
                    regexStr,
                    modifier = Modifier.fillMaxWidth().basicMarquee(),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            },
        ) {
            Column(
                modifier = Modifier.padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusOnLaunched()
                        .handleKeyEvents(onSelect = {
                            onEdit()
                            actionsVisible = false
                        }),
                    selected = false,
                    leadingContent = { Icon(Outlined.Settings, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.ui_channel_hidden_list_edit)) },
                )
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .handleKeyEvents(onSelect = {
                            onDelete()
                            actionsVisible = false
                        }),
                    selected = false,
                    leadingContent = { Icon(Outlined.Delete, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.ui_channel_hidden_list_delete)) },
                )
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .handleKeyEvents(onSelect = { actionsVisible = false }),
                    selected = false,
                    leadingContent = { Icon(Outlined.ArrowBackIosNew, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.ui_return)) },
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsChannelHiddenListScreenPreview() {
    MyTvTheme {
        SettingsChannelHiddenListScreen(
            channelHiddenListProvider = { listOf(".*测试.*", "购物频道") },
        )
    }
}
